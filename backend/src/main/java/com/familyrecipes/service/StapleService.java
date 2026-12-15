package com.familyrecipes.service;

import com.familyrecipes.common.ApiException;
import com.familyrecipes.entity.FridgeItem;
import com.familyrecipes.mapper.GroupChatMapper;
import com.familyrecipes.model.Message;
import com.familyrecipes.util.ExternalLinkParser;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StapleService {
  @Autowired JdbcTemplate db;
  @Autowired KitchenService kitchens;
  @Autowired MediaService media;
  @Autowired FridgeService fridge;
  @Autowired MessageService messages;
  @Autowired GroupChatMapper groups;
  @Autowired ObjectMapper json;

  /** 常备用品关联的外卖 / 店铺 / 网购回购链接。 */
  public record PurchaseLink(String title, String url, String source, String notes) {}

  public record Staple(
      Long id,
      Long kitchenId,
      String name,
      String brand,
      String notes,
      Long ingredientId,
      List<String> images,
      boolean editable,
      @JsonAlias({"purchaseLinks", "purchase_links"}) List<PurchaseLink> purchaseLinks) {
    public static Staple of(
        Long id,
        Long kitchenId,
        String name,
        String brand,
        String notes,
        Long ingredientId,
        List<String> images,
        boolean editable) {
      return new Staple(id, kitchenId, name, brand, notes, ingredientId, images, editable, null);
    }
  }

  public record StapleMatch(Long id, Long ingredientId, String name, String brand, String image) {}

  private Staple row(ResultSet r, int n) throws SQLException {
    try {
      String rawLinks = null;
      ResultSetMetaData meta = r.getMetaData();
      for (int i = 1; i <= meta.getColumnCount(); i++) {
        if ("purchase_links".equalsIgnoreCase(meta.getColumnLabel(i))) {
          rawLinks = r.getString(i);
          break;
        }
      }
      return new Staple(
          r.getLong("id"),
          r.getLong("kitchen_id"),
          r.getString("name"),
          r.getString("brand"),
          r.getString("notes"),
          (Long) r.getObject("ingredient_id"),
          Arrays.asList(json.readValue(r.getString("images"), String[].class)),
          false,
          parsePurchaseLinksJson(json, rawLinks));
    } catch (Exception e) {
      throw new SQLException(e);
    }
  }

  public static List<PurchaseLink> parsePurchaseLinksJson(ObjectMapper mapper, String raw) {
    if (raw == null || raw.isBlank()) return List.of();
    try {
      PurchaseLink[] arr = mapper.readValue(raw, PurchaseLink[].class);
      if (arr == null || arr.length == 0) return List.of();
      List<PurchaseLink> out = new ArrayList<>();
      for (PurchaseLink item : arr) {
        if (item == null || item.url() == null || item.url().isBlank()) continue;
        String src =
            item.source() == null || item.source().isBlank()
                ? ExternalLinkParser.sourceForUrl(item.url())
                : item.source();
        out.add(
            new PurchaseLink(
                item.title() == null || item.title().isBlank() ? item.url() : item.title(),
                item.url(),
                src,
                item.notes() == null ? "" : item.notes()));
      }
      return List.copyOf(out);
    } catch (Exception ignored) {
      return List.of();
    }
  }

  public static List<PurchaseLink> normalizePurchaseLinks(
      List<PurchaseLink> input, String fallbackItemName) {
    if (input == null) return List.of();
    if (input.size() > 20) throw new ApiException(400, "最多添加 20 条购买链接");
    List<PurchaseLink> clean = new ArrayList<>();
    for (PurchaseLink item : input) {
      if (item == null) continue;
      String rawUrl = item.url() == null ? "" : item.url().trim();
      if (rawUrl.isEmpty()) continue;
      String extractedTitle = null;
      String finalUrl = tryValidHttpUrl(rawUrl);
      if (finalUrl == null) {
        ExternalLinkParser.ParseResult parsed = ExternalLinkParser.parse(rawUrl);
        if (parsed != null && parsed.getUrl() != null) {
          finalUrl = tryValidHttpUrl(parsed.getUrl());
          extractedTitle = parsed.getTitle();
        }
      }
      if (finalUrl == null || finalUrl.length() > 1000) {
        throw new ApiException(400, "请输入包含有效 http/https 网址的店铺或网购链接");
      }
      String source = ExternalLinkParser.sourceForUrl(finalUrl);
      String title = item.title() == null ? "" : item.title().trim();
      if (title.isEmpty() && extractedTitle != null && !extractedTitle.isBlank()) {
        title = extractedTitle.trim();
      }
      if (title.isEmpty()) {
        String base = fallbackItemName == null ? "" : fallbackItemName.trim();
        title =
            !"网络".equals(source) && !base.isEmpty()
                ? source + " · " + base
                : (!base.isEmpty() ? base + " 购买链接" : source + "链接");
      }
      if (title.length() > 200) title = title.substring(0, 200);
      String notes = item.notes() == null ? "" : item.notes().trim();
      if (notes.length() > 500) {
        throw new ApiException(400, "单条购买链接备注最多 500 字");
      }
      clean.add(new PurchaseLink(title, finalUrl, source, notes));
    }
    return List.copyOf(clean);
  }

  private static String tryValidHttpUrl(String candidate) {
    try {
      URI uri = URI.create(candidate.trim());
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
      if (!"http".equals(scheme) && !"https".equals(scheme)) return null;
      if (uri.getHost() == null || uri.getHost().isBlank() || uri.getUserInfo() != null) return null;
      return uri.toString();
    } catch (Exception e) {
      return null;
    }
  }

  private boolean member(Long kitchen, Long user) {
    return db.queryForObject(
            "SELECT COUNT(*) FROM kitchen k JOIN group_member g ON g.group_id=k.group_id WHERE k.id=? AND g.user_id=?",
            Integer.class,
            kitchen,
            user)
        > 0;
  }

  private String ownedCopy(String url, Long user) {
    String copy = media.copyForOwner(url, user);
    media.requireOwned(copy, user);
    return copy;
  }

  public List<Staple> list(Long kitchen, Long user) {
    kitchens.requireMember(kitchen, user);
    return db
        .query(
            "SELECT * FROM kitchen_staple WHERE kitchen_id=? AND deleted=FALSE AND deleted_at IS NULL ORDER BY updated_at DESC,id DESC",
            this::row,
            kitchen)
        .stream()
        .map(s -> editable(s, true))
        .toList();
  }

  public List<StapleMatch> matches(Long kitchen, List<Long> ingredientIds, Long user) {
    kitchens.requireMember(kitchen, user);
    if (ingredientIds == null || ingredientIds.isEmpty()) return List.of();
    List<Long> ids = ingredientIds.stream().filter(Objects::nonNull).distinct().limit(100).toList();
    if (ids.isEmpty()) return List.of();
    String marks = String.join(",", Collections.nCopies(ids.size(), "?"));
    List<Object> args = new ArrayList<>();
    args.add(kitchen);
    args.addAll(ids);
    return db.query(
        "SELECT id,ingredient_id,name,brand,JSON_UNQUOTE(JSON_EXTRACT(images,'$[0]')) AS image "
            + "FROM kitchen_staple WHERE kitchen_id=? AND deleted=FALSE AND deleted_at IS NULL "
            + "AND ingredient_id IN ("
            + marks
            + ") ORDER BY ingredient_id,updated_at DESC,id DESC",
        (rs, n) ->
            new StapleMatch(
                rs.getLong("id"),
                rs.getLong("ingredient_id"),
                rs.getString("name"),
                rs.getString("brand"),
                rs.getString("image")),
        args.toArray());
  }

  private Staple editable(Staple s, boolean v) {
    return new Staple(
        s.id,
        s.kitchenId,
        s.name,
        s.brand,
        s.notes,
        s.ingredientId,
        s.images,
        v,
        s.purchaseLinks == null ? List.of() : s.purchaseLinks);
  }

  public Staple get(Long id, Long user) {
    var rows =
        db.query("SELECT * FROM kitchen_staple WHERE id=? AND deleted=FALSE", this::row, id);
    if (rows.isEmpty()) throw new ApiException(404, "常用品不存在 / Item unavailable");
    var s = rows.get(0);
    boolean own = member(s.kitchenId, user);
    if (!own
        && db.queryForObject(
                "SELECT COUNT(*) FROM kitchen_staple_share s JOIN group_member g ON g.group_id=s.group_id WHERE s.staple_id=? AND g.user_id=?",
                Integer.class,
                id,
                user)
            == 0) throw new ApiException(404, "常用品不可访问 / Item unavailable");
    return editable(s, own);
  }

  @Transactional
  public Staple save(Staple s, Long user) {
    kitchens.requireMember(s.kitchenId, user);
    Staple old = s.id == null ? null : get(s.id, user);
    if (old != null && (!old.editable || !old.kitchenId.equals(s.kitchenId)))
      throw new ApiException(403, "无编辑权限 / Cannot edit");
    if (s.name == null
        || s.name.isBlank()
        || s.name.length() > 100
        || s.brand == null
        || s.brand.length() > 200
        || s.notes == null
        || s.notes.length() > 1000
        || s.images == null
        || s.images.isEmpty()
        || s.images.size() > 6)
      throw new ApiException(400, "填写名称并添加1至6张照片 / Name and 1–6 photos required");
    if (s.ingredientId != null
        && db.queryForObject("SELECT COUNT(*) FROM ingredient WHERE id=?", Integer.class, s.ingredientId)
            == 0) throw new ApiException(400, "食材不存在 / Unknown ingredient");
    for (String url : s.images) {
      if (url == null || url.isBlank()) throw new ApiException(400, "照片为空 / Missing photo");
    }
    // 向后兼容旧版客户端：当旧版请求未传 purchase_links（为 null）且是更新已有条目时，保留原有购买链接不丢失
    List<PurchaseLink> resolvedLinks =
        s.purchaseLinks == null
            ? (old != null && old.purchaseLinks != null ? old.purchaseLinks : List.of())
            : normalizePurchaseLinks(s.purchaseLinks, s.name);
    try {
      var urls =
          s.images.stream()
              .map(url -> old != null && old.images.contains(url) ? url : ownedCopy(url, user))
              .toList();
      String imageJson = json.writeValueAsString(urls);
      String linksJson = json.writeValueAsString(resolvedLinks);
      Long id = s.id;
      if (id == null) {
        var key = new GeneratedKeyHolder();
        db.update(
            c -> {
              var ps =
                  c.prepareStatement(
                      "INSERT INTO kitchen_staple(kitchen_id,name,brand,notes,ingredient_id,images,purchase_links,created_by) VALUES(?,?,?,?,?,?,?,?)",
                      Statement.RETURN_GENERATED_KEYS);
              ps.setLong(1, s.kitchenId);
              ps.setString(2, s.name.trim());
              ps.setString(3, s.brand);
              ps.setString(4, s.notes);
              ps.setObject(5, s.ingredientId);
              ps.setString(6, imageJson);
              ps.setString(7, linksJson);
              ps.setLong(8, user);
              return ps;
            },
            key);
        id = key.getKey().longValue();
      } else {
        db.update(
            "UPDATE kitchen_staple SET name=?,brand=?,notes=?,ingredient_id=?,images=?,purchase_links=? WHERE id=?",
            s.name.trim(),
            s.brand,
            s.notes,
            s.ingredientId,
            imageJson,
            linksJson,
            id);
      }
      return get(id, user);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new ApiException(400, "数据格式错误");
    }
  }

  @Transactional
  public void delete(Long id, Long user) {
    var s = get(id, user);
    if (!s.editable) throw new ApiException(403, "无编辑权限 / Cannot edit");
    db.update("UPDATE kitchen_staple SET deleted=TRUE,deleted_at=NOW() WHERE id=?", id);
  }

  @Transactional
  public Staple copy(Long id, Long kitchen, Long user) {
    var s = get(id, user);
    kitchens.requireMember(kitchen, user);
    return save(
        new Staple(
            null,
            kitchen,
            s.name,
            s.brand,
            s.notes,
            s.ingredientId,
            s.images,
            true,
            s.purchaseLinks),
        user);
  }

  @Transactional
  public FridgeItem stock(Long id, FridgeItem item, Long user) {
    var s = get(id, user);
    kitchens.requireMember(item.getKitchenId(), user);
    item.setUserId(user);
    db.queryForObject("SELECT id FROM user WHERE id=? FOR UPDATE", Long.class, user);
    var prior =
        db.queryForList(
            "SELECT image_url FROM fridge_item WHERE user_id=? AND client_mutation_id=?",
            String.class,
            user,
            item.getClientMutationId());
    item.setImageUrl(
        prior.isEmpty()
            ? ownedCopy(item.getImageUrl() == null ? s.images.get(0) : item.getImageUrl(), user)
            : prior.get(0));
    return fridge.addItem(item);
  }

  @Transactional
  public Message share(Long id, Long group, Long user, String clientId) {
    var s = get(id, user);
    if (group == null || groups.lockById(group) == null || !groups.isGroupMember(group, user))
      throw new ApiException(404, "群组不可访问");
    String link = "familyrecipes://staple/" + id;
    var prior = messages.findSharedMessage(user, clientId, group, link);
    if (prior != null) return prior;
    try {
      String images = json.writeValueAsString(s.images);
      db.update(
          "INSERT INTO kitchen_staple_share(staple_id,group_id,images) VALUES(?,?,?) ON DUPLICATE KEY UPDATE images=JSON_MERGE_PRESERVE(images,VALUES(images))",
          id,
          group,
          images);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new ApiException(400, "图片格式错误");
    }
    return messages.sendMessage(
        group,
        user,
        s.name + "\n" + s.brand + "\n" + s.notes + "\n" + s.images.get(0) + "\n" + link,
        Message.MessageType.text,
        clientId);
  }
}
