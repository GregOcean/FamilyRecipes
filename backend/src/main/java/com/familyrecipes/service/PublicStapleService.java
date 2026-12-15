package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 厨房常用品的免登录只读分享页。 */
@Service
public class PublicStapleService {
  private static final SecureRandom RANDOM = new SecureRandom();

  @Autowired JdbcTemplate db;
  @Autowired ObjectMapper json;
  @Autowired StapleService staples;
  @Autowired MediaService media;

  public static class PublicShare {
    public String token;
    public String path;

    public PublicShare(String token) {
      this.token = token;
      this.path = "/s/" + token;
    }
  }

  public static class PublicStaple {
    public String name, brand, notes, kitchenName;
    public List<String> images;
    public List<StapleService.PurchaseLink> purchaseLinks;
  }

  @Transactional
  public PublicShare share(Long stapleId, Long userId) {
    var staple = staples.get(stapleId, userId);
    if (!staple.editable()) throw new ApiException(403, "只有家庭成员可以分享常用品");
    var existing =
        db.query(
            "SELECT public_token FROM kitchen_staple WHERE id=? AND deleted=FALSE AND public_token IS NOT NULL",
            (rs, n) -> rs.getString(1),
            stapleId);
    if (!existing.isEmpty()) return new PublicShare(existing.get(0));
    for (int attempt = 0; attempt < 5; attempt++) {
      var token = randomToken();
      try {
        if (db.update(
                "UPDATE kitchen_staple SET public_token=? WHERE id=? AND public_token IS NULL",
                token,
                stapleId)
            == 1) return new PublicShare(token);
      } catch (org.springframework.dao.DuplicateKeyException ignored) {
        // Token collision, retry.
      }
      var current =
          db.query(
              "SELECT public_token FROM kitchen_staple WHERE id=?",
              (rs, n) -> rs.getString(1),
              stapleId);
      if (!current.isEmpty() && current.get(0) != null) return new PublicShare(current.get(0));
    }
    throw new ApiException(500, "分享链接生成失败，请稍后重试");
  }

  public PublicStaple view(String token) {
    var rows =
        db.query(
            "SELECT s.*,k.name AS kitchen_name FROM kitchen_staple s LEFT JOIN kitchen k ON k.id=s.kitchen_id WHERE s.public_token=? AND s.deleted=FALSE",
            (rs, n) -> {
              var view = new PublicStaple();
              view.name = rs.getString("name");
              view.brand = rs.getString("brand");
              view.notes = rs.getString("notes");
              view.kitchenName = rs.getString("kitchen_name");
              view.images = publicImages(token, readImages(rs.getString("images")));
              String rawLinks = null;
              var meta = rs.getMetaData();
              for (int i = 1; i <= meta.getColumnCount(); i++) {
                if ("purchase_links".equalsIgnoreCase(meta.getColumnLabel(i))) {
                  rawLinks = rs.getString(i);
                  break;
                }
              }
              view.purchaseLinks = StapleService.parsePurchaseLinksJson(json, rawLinks);
              return view;
            },
            token);
    if (rows.isEmpty()) throw new ApiException(404, "分享链接不存在或已失效");
    return rows.get(0);
  }


  public Path image(String token, int index) {
    var raw =
        db.query(
            "SELECT images FROM kitchen_staple WHERE public_token=? AND deleted=FALSE",
            (rs, n) -> rs.getString(1),
            token);
    if (raw.isEmpty()) throw new ApiException(404, "分享链接不存在或已失效");
    var images = readImages(raw.get(0));
    if (index < 0 || index >= images.size()) throw new ApiException(404, "图片不存在");
    return media.readPublicUrl(images.get(index));
  }

  private List<String> publicImages(String token, List<String> raw) {
    return java.util.stream.IntStream.range(0, raw.size())
        .mapToObj(
            i -> {
              var url = raw.get(i);
              if (url != null && url.contains("/api/upload/files/")) {
                return "/api/public/staples/" + token + "/images/" + i;
              }
              return url;
            })
        .toList();
  }

  private List<String> readImages(String raw) {
    try {
      if (raw == null) return List.of();
      return Arrays.stream(json.readValue(raw, String[].class))
          .filter(value -> value != null && !value.isBlank())
          .limit(6)
          .toList();
    } catch (Exception e) {
      return List.of();
    }
  }

  private String randomToken() {
    var bytes = new byte[16];
    RANDOM.nextBytes(bytes);
    return HexFormat.of().formatHex(bytes);
  }
}
