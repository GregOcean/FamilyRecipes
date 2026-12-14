package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.model.Message;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 标准 Web Push（RFC 8291 aes128gcm + RFC 8292 VAPID ES256）纯 Java 17 实现：
 * 零第三方密码学库依赖，直接支持 iOS 16.4+ 主屏幕 PWA（Apple web.push.apple.com）、Chrome/Edge（FCM）与 Firefox 离线锁屏推送。
 */
@Service
public class WebPushService {
  private static final Logger log = LoggerFactory.getLogger(WebPushService.class);
  private static final Base64.Encoder B64U = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder B64U_DEC = Base64.getUrlDecoder();
  private static final String VAPID_SUBJECT = "mailto:privacy@familyrecipes.live";

  @Autowired private JdbcTemplate db;
  @Autowired private ObjectMapper json;

  private final SecureRandom random = new SecureRandom();
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
  private final ExecutorService pushPool =
      new ThreadPoolExecutor(
          1,
          2,
          60L,
          TimeUnit.SECONDS,
          new ArrayBlockingQueue<>(128),
          r -> {
            Thread t = new Thread(r, "web-push-sender");
            t.setDaemon(true);
            return t;
          },
          new ThreadPoolExecutor.DiscardOldestPolicy());

  private volatile VapidKeys cachedKeys;

  public record VapidKeys(String publicKeyB64Url, byte[] publicKey65, PrivateKey privateKey) {}

  public record SubscriptionInput(String endpoint, String p256dh, String auth, String userAgent) {}

  @PreDestroy
  public void shutdown() {
    pushPool.shutdownNow();
  }

  public synchronized VapidKeys ensureVapidKeys() {
    if (cachedKeys != null) return cachedKeys;
    List<Map<String, Object>> rows =
        db.queryForList("SELECT public_key, private_pkcs8 FROM web_push_vapid_key WHERE id = 1");
    if (!rows.isEmpty()) {
      try {
        String pub = rows.get(0).get("public_key").toString();
        String privB64 = rows.get(0).get("private_pkcs8").toString();
        byte[] pub65 = B64U_DEC.decode(pub);
        KeyFactory kf = KeyFactory.getInstance("EC");
        PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privB64)));
        cachedKeys = new VapidKeys(pub, pub65, priv);
        return cachedKeys;
      } catch (Exception e) {
        log.warn("Failed to parse stored VAPID key, regenerating: {}", e.getMessage());
      }
    }
    VapidKeys fresh = generateVapidKeys();
    db.update(
        "INSERT INTO web_push_vapid_key(id, public_key, private_pkcs8) VALUES(1, ?, ?)"
            + " ON DUPLICATE KEY UPDATE public_key = VALUES(public_key), private_pkcs8 = VALUES(private_pkcs8)",
        fresh.publicKeyB64Url(),
        Base64.getEncoder().encodeToString(fresh.privateKey().getEncoded()));
    cachedKeys = fresh;
    return fresh;
  }

  public static VapidKeys generateVapidKeys() {
    try {
      KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
      kpg.initialize(new ECGenParameterSpec("secp256r1"));
      KeyPair kp = kpg.generateKeyPair();
      byte[] pub65 = encodeUncompressedPoint((ECPublicKey) kp.getPublic());
      return new VapidKeys(B64U.encodeToString(pub65), pub65, kp.getPrivate());
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("Cannot generate P-256 VAPID keys", e);
    }
  }

  public void subscribe(Long userId, SubscriptionInput in) {
    if (userId == null) throw new ApiException(401, "请先登录");
    if (in == null || in.endpoint() == null || in.p256dh() == null || in.auth() == null) {
      throw new ApiException(400, "推送订阅参数不完整");
    }
    String ep = in.endpoint().trim();
    if (ep.length() > 700 || !ep.startsWith("https://")) {
      throw new ApiException(400, "推送服务地址必须为 HTTPS");
    }
    URI uri;
    try {
      uri = URI.create(ep);
    } catch (Exception e) {
      throw new ApiException(400, "推送服务地址不合法");
    }
    String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
    if (host.isEmpty()
        || host.equals("localhost")
        || host.startsWith("127.")
        || host.startsWith("10.")
        || host.startsWith("192.168.")) {
      throw new ApiException(400, "不支持内网推送地址");
    }
    byte[] pub = decodeB64UrlSafe(in.p256dh().trim());
    byte[] auth = decodeB64UrlSafe(in.auth().trim());
    if (pub.length != 65 || pub[0] != 0x04 || auth.length < 12) {
      throw new ApiException(400, "推送密钥格式不正确");
    }
    String hash = sha256Hex(ep);
    String ua = in.userAgent() == null ? "" : in.userAgent().trim();
    if (ua.length() > 200) ua = ua.substring(0, 200);

    db.update(
        "INSERT INTO web_push_subscription(user_id, endpoint, endpoint_hash, p256dh, auth, user_agent)"
            + " VALUES(?, ?, ?, ?, ?, ?)"
            + " ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), p256dh = VALUES(p256dh),"
            + " auth = VALUES(auth), user_agent = VALUES(user_agent), updated_at = CURRENT_TIMESTAMP",
        userId,
        ep,
        hash,
        B64U.encodeToString(pub),
        B64U.encodeToString(auth),
        ua);
  }

  public void unsubscribe(Long userId, String endpoint) {
    if (userId == null || endpoint == null || endpoint.isBlank()) return;
    db.update(
        "DELETE FROM web_push_subscription WHERE user_id = ? AND endpoint_hash = ?",
        userId,
        sha256Hex(endpoint.trim()));
  }

  public int subscriptionCount(Long userId) {
    if (userId == null) return 0;
    Integer n =
        db.queryForObject(
            "SELECT COUNT(*) FROM web_push_subscription WHERE user_id = ?", Integer.class, userId);
    return n == null ? 0 : n;
  }

  public int sendTestPush(Long userId) {
    if (userId == null) throw new ApiException(401, "请先登录");
    List<Map<String, Object>> subs =
        db.queryForList(
            "SELECT id, endpoint, p256dh, auth FROM web_push_subscription WHERE user_id = ?",
            userId);
    if (subs.isEmpty()) {
      throw new ApiException(400, "当前设备尚未开启推送订阅 / Push is not enabled on this device yet");
    }
    Map<String, Object> payload =
        Map.of(
            "title", "家肴 · 通知已就绪",
            "body", "🎉 测试成功！家人的群聊消息、点菜贴纸与冰箱公告板动态都能推送到手机啦。",
            "url", "/app/");
    int ok = 0;
    for (Map<String, Object> sub : subs) {
      if (deliverOne(sub, payload)) ok++;
    }
    return ok;
  }

  /** 群聊新消息（含点菜/备菜/开饭/公告板富卡片）提交后，异步向群内其他成员已订阅的 iOS/Web 设备推送通知。 */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void onChatMessageCommitted(Message message) {
    if (message == null || message.isRecalled() || message.getGroupId() == null) return;
    if (message.getContent() == null || message.getContent().isBlank()) return;
    pushPool.execute(() -> dispatchGroupMessagePush(message));
  }

  private void dispatchGroupMessagePush(Message message) {
    try {
      List<Map<String, Object>> groupRows =
          db.queryForList(
              "SELECT name, COALESCE(personal, 0) AS personal FROM group_chat WHERE id = ?",
              message.getGroupId());
      if (groupRows.isEmpty()) return;
      int personal = ((Number) groupRows.get(0).get("personal")).intValue();
      if (personal != 0) return;
      String groupName = Objects.toString(groupRows.get(0).get("name"), "家肴家庭群");

      List<Map<String, Object>> subs =
          db.queryForList(
              "SELECT s.id, s.endpoint, s.p256dh, s.auth"
                  + " FROM web_push_subscription s"
                  + " JOIN group_member gm ON gm.user_id = s.user_id"
                  + " WHERE gm.group_id = ? AND (? IS NULL OR s.user_id <> ?)",
              message.getGroupId(),
              message.getSenderId(),
              message.getSenderId());
      if (subs.isEmpty()) return;

      String senderName =
          message.getSender() != null && message.getSender().getUsername() != null
              ? message.getSender().getUsername()
              : "";
      String cleanText =
          message
              .getContent()
              .replaceAll("@\\[([^\\]]{1,80})\\]\\(familyrecipes://user/[0-9]+\\)", "@$1")
              .replaceAll("familyrecipes://[a-z]+/[0-9]+", "")
              .replaceAll("\\s+", " ")
              .trim();
      if (cleanText.length() > 100) cleanText = cleanText.substring(0, 100) + "…";
      String bodyText =
          (!senderName.isBlank() && message.getMessageType() != Message.MessageType.system)
              ? (senderName + "：" + cleanText)
              : cleanText;

      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("title", groupName);
      payload.put("body", bodyText);
      payload.put("groupId", message.getGroupId());
      payload.put("url", "/app/?group=" + message.getGroupId());

      for (Map<String, Object> sub : subs) {
        deliverOne(sub, payload);
      }
    } catch (Exception e) {
      log.debug("Web push dispatch skipped: {}", e.getMessage());
    }
  }

  private boolean deliverOne(Map<String, Object> subRow, Map<String, Object> payloadMap) {
    Long subId = ((Number) subRow.get("id")).longValue();
    String endpoint = subRow.get("endpoint").toString();
    String p256dh = subRow.get("p256dh").toString();
    String auth = subRow.get("auth").toString();
    try {
      VapidKeys keys = ensureVapidKeys();
      byte[] plain = json.writeValueAsBytes(payloadMap);
      byte[] body = encryptAes128Gcm(plain, B64U_DEC.decode(p256dh), B64U_DEC.decode(auth), random);
      URI uri = URI.create(endpoint);
      String audience = uri.getScheme() + "://" + uri.getAuthority();
      String vapidJwt = buildVapidJwt(audience, VAPID_SUBJECT, keys.privateKey());

      HttpRequest req =
          HttpRequest.newBuilder(uri)
              .timeout(Duration.ofSeconds(12))
              .header("Authorization", "vapid t=" + vapidJwt + ", k=" + keys.publicKeyB64Url())
              .header("Content-Encoding", "aes128gcm")
              .header("Content-Type", "application/octet-stream")
              .header("TTL", "86400")
              .header("Urgency", "normal")
              .POST(HttpRequest.BodyPublishers.ofByteArray(body))
              .build();
      HttpResponse<Void> resp = http.send(req, HttpResponse.BodyHandlers.discarding());
      int code = resp.statusCode();
      if (code == 404 || code == 410) {
        db.update("DELETE FROM web_push_subscription WHERE id = ?", subId);
        return false;
      }
      return code >= 200 && code < 300;
    } catch (Exception e) {
      log.debug("Web push delivery failed sub={}: {}", subId, e.getMessage());
      return false;
    }
  }

  /** RFC 8292 ES256 VAPID JWT（P1363 64字节 r||s 签名）。 */
  public static String buildVapidJwt(String audience, String subject, PrivateKey privateKey)
      throws GeneralSecurityException {
    String headerJson = "{\"typ\":\"JWT\",\"alg\":\"ES256\"}";
    long exp = (System.currentTimeMillis() / 1000L) + 12 * 3600L;
    String claimsJson =
        "{\"aud\":\"" + audience + "\",\"exp\":" + exp + ",\"sub\":\"" + subject + "\"}";
    String signingInput =
        B64U.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
            + "."
            + B64U.encodeToString(claimsJson.getBytes(StandardCharsets.UTF_8));
    Signature sig = Signature.getInstance("SHA256withECDSAinP1363Format");
    sig.initSign(privateKey);
    sig.update(signingInput.getBytes(StandardCharsets.UTF_8));
    return signingInput + "." + B64U.encodeToString(sig.sign());
  }

  /** RFC 8291 aes128gcm Web Push 消息体加密。 */
  public static byte[] encryptAes128Gcm(
      byte[] plaintext, byte[] uaPublic65, byte[] authSecret, SecureRandom rng)
      throws GeneralSecurityException {
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
    kpg.initialize(new ECGenParameterSpec("secp256r1"), rng);
    KeyPair asKeyPair = kpg.generateKeyPair();
    byte[] asPublic65 = encodeUncompressedPoint((ECPublicKey) asKeyPair.getPublic());
    ECPublicKey uaPubKey = decodeUncompressedPoint(uaPublic65, ((ECPublicKey) asKeyPair.getPublic()).getParams());

    KeyAgreement ka = KeyAgreement.getInstance("ECDH");
    ka.init(asKeyPair.getPrivate());
    ka.doPhase(uaPubKey, true);
    byte[] ecdhSecret = ka.generateSecret();

    byte[] salt = new byte[16];
    rng.nextBytes(salt);

    // IKM = HKDF(salt=authSecret, ikm=ecdhSecret, info="WebPush: info\0" || ua_public || as_public, L=32)
    byte[] prkKey = hmacSha256(authSecret, ecdhSecret);
    byte[] webPushPrefix = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
    ByteBuffer keyInfoBuf = ByteBuffer.allocate(webPushPrefix.length + 65 + 65 + 1);
    keyInfoBuf.put(webPushPrefix).put(uaPublic65).put(asPublic65).put((byte) 0x01);
    byte[] ikm = hmacSha256(prkKey, keyInfoBuf.array());

    // PRK = HMAC-SHA256(salt, IKM)
    byte[] prk = hmacSha256(salt, ikm);
    byte[] cekInfo = "Content-Encoding: aes128gcm\0\1".getBytes(StandardCharsets.US_ASCII);
    byte[] nonceInfo = "Content-Encoding: nonce\0\1".getBytes(StandardCharsets.US_ASCII);
    byte[] cek = Arrays.copyOf(hmacSha256(prk, cekInfo), 16);
    byte[] nonce = Arrays.copyOf(hmacSha256(prk, nonceInfo), 12);

    byte[] padded = new byte[plaintext.length + 1];
    System.arraycopy(plaintext, 0, padded, 0, plaintext.length);
    padded[plaintext.length] = 0x02; // 最后分块定界字节

    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
    byte[] ciphertext = cipher.doFinal(padded);

    // 86字节二进制头：salt(16) || rs(uint32=4096) || idlen(uint8=65) || asPublic(65)
    ByteBuffer out = ByteBuffer.allocate(16 + 4 + 1 + 65 + ciphertext.length);
    out.put(salt);
    out.putInt(4096);
    out.put((byte) 65);
    out.put(asPublic65);
    out.put(ciphertext);
    return out.array();
  }

  static byte[] hmacSha256(byte[] key, byte[] data) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key, "HmacSHA256"));
    return mac.doFinal(data);
  }

  public static byte[] encodeUncompressedPoint(ECPublicKey key) {
    byte[] x = toFixed32(key.getW().getAffineX());
    byte[] y = toFixed32(key.getW().getAffineY());
    byte[] out = new byte[65];
    out[0] = 0x04;
    System.arraycopy(x, 0, out, 1, 32);
    System.arraycopy(y, 0, out, 33, 32);
    return out;
  }

  public static ECPublicKey decodeUncompressedPoint(byte[] uncompressed65, ECParameterSpec params)
      throws GeneralSecurityException {
    if (uncompressed65.length != 65 || uncompressed65[0] != 0x04) {
      throw new InvalidKeySpecException("Invalid uncompressed P-256 point");
    }
    BigInteger x = new BigInteger(1, Arrays.copyOfRange(uncompressed65, 1, 33));
    BigInteger y = new BigInteger(1, Arrays.copyOfRange(uncompressed65, 33, 65));
    KeyFactory kf = KeyFactory.getInstance("EC");
    return (ECPublicKey) kf.generatePublic(new ECPublicKeySpec(new ECPoint(x, y), params));
  }

  private static byte[] toFixed32(BigInteger bi) {
    byte[] raw = bi.toByteArray();
    if (raw.length == 32) return raw;
    byte[] out = new byte[32];
    if (raw.length > 32) {
      System.arraycopy(raw, raw.length - 32, out, 0, 32);
    } else {
      System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
    }
    return out;
  }

  private static byte[] decodeB64UrlSafe(String s) {
    try {
      String norm = s.replace('+', '-').replace('/', '_').replaceAll("=+$", "");
      return B64U_DEC.decode(norm);
    } catch (Exception e) {
      return new byte[0];
    }
  }

  private static String sha256Hex(String s) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
