package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class WebPushServiceTest {

  @Test
  void encryptsRfc8291Aes128GcmPayloadAndSignsRfc8292VapidEs256Jwt() throws Exception {
    // 1. 验证 VAPID ES256 JWT P1363 64字节签名
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
    kpg.initialize(new ECGenParameterSpec("secp256r1"));
    KeyPair serverVapid = kpg.generateKeyPair();

    String jwt =
        WebPushService.buildVapidJwt(
            "https://web.push.apple.com", "mailto:privacy@familyrecipes.live", serverVapid.getPrivate());
    String[] parts = jwt.split("\\.");
    assertEquals(3, parts.length);
    byte[] sigBytes = Base64.getUrlDecoder().decode(parts[2]);
    assertEquals(64, sigBytes.length);

    Signature verifier = Signature.getInstance("SHA256withECDSAinP1363Format");
    verifier.initVerify(serverVapid.getPublic());
    verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
    assertTrue(verifier.verify(sigBytes));

    // 2. 模拟 iOS Safari 客户端订阅密钥对，完整解密验证 RFC 8291 aes128gcm 二进制帧
    KeyPair uaKeyPair = kpg.generateKeyPair();
    byte[] uaPub65 = WebPushService.encodeUncompressedPoint((ECPublicKey) uaKeyPair.getPublic());
    byte[] authSecret = new byte[16];
    new SecureRandom().nextBytes(authSecret);

    String originalJson = "{\"title\":\"幸福一家人\",\"body\":\"妈妈：开饭啦！\",\"url\":\"/app/\"}";
    byte[] packet =
        WebPushService.encryptAes128Gcm(
            originalJson.getBytes(StandardCharsets.UTF_8), uaPub65, authSecret, new SecureRandom());

    // 解析 86 字节头：salt(16) + rs(4) + idlen(1=65) + asPub(65)
    ByteBuffer buf = ByteBuffer.wrap(packet);
    byte[] salt = new byte[16];
    buf.get(salt);
    assertEquals(4096, buf.getInt());
    assertEquals(65, Byte.toUnsignedInt(buf.get()));
    byte[] asPub65 = new byte[65];
    buf.get(asPub65);
    byte[] ciphertext = new byte[buf.remaining()];
    buf.get(ciphertext);

    // 客户端 ECDH + HKDF 还原明文
    ECPublicKey asPubKey =
        WebPushService.decodeUncompressedPoint(asPub65, ((ECPublicKey) uaKeyPair.getPublic()).getParams());
    KeyAgreement ka = KeyAgreement.getInstance("ECDH");
    ka.init(uaKeyPair.getPrivate());
    ka.doPhase(asPubKey, true);
    byte[] sharedSecret = ka.generateSecret();

    byte[] prkKey = WebPushService.hmacSha256(authSecret, sharedSecret);
    byte[] prefix = "WebPush: info\0".getBytes(StandardCharsets.US_ASCII);
    ByteBuffer info = ByteBuffer.allocate(prefix.length + 65 + 65 + 1);
    info.put(prefix).put(uaPub65).put(asPub65).put((byte) 0x01);
    byte[] ikm = WebPushService.hmacSha256(prkKey, info.array());
    byte[] prk = WebPushService.hmacSha256(salt, ikm);
    byte[] cek =
        Arrays.copyOf(
            WebPushService.hmacSha256(prk, "Content-Encoding: aes128gcm\0\1".getBytes(StandardCharsets.US_ASCII)),
            16);
    byte[] nonce =
        Arrays.copyOf(
            WebPushService.hmacSha256(prk, "Content-Encoding: nonce\0\1".getBytes(StandardCharsets.US_ASCII)),
            12);

    Cipher dec = Cipher.getInstance("AES/GCM/NoPadding");
    dec.init(Cipher.DECRYPT_MODE, new SecretKeySpec(cek, "AES"), new GCMParameterSpec(128, nonce));
    byte[] decryptedPadded = dec.doFinal(ciphertext);
    assertEquals(0x02, decryptedPadded[decryptedPadded.length - 1]);
    String decryptedJson =
        new String(decryptedPadded, 0, decryptedPadded.length - 1, StandardCharsets.UTF_8);
    assertEquals(originalJson, decryptedJson);
  }
}
