package com.familyrecipes.service;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** 服务端渲染免登录菜谱主动分享页（/r/{token}），展示分享时的全部完整内容并支持微信 OG 卡片抓取。 */
@Component
public class PublicRecipePageRenderer {
  private static final String CSS =
      """
      :root{color-scheme:light;--ink:#2D2117;--muted:#6A5240;--accent:#C25B33;--accent-dark:#8A371F;
      --line:#D8BE9F;--paper:#F7EBD8;--card:#FFFCF3;--soft:#FBE1CE;--green:#829968;--green-dark:#4F6539}
      *{box-sizing:border-box}
      html{-webkit-text-size-adjust:100%}
      body{margin:0;background:var(--paper);color:var(--ink);
      font:17px/1.68 ui-rounded,system-ui,-apple-system,"PingFang SC","Hiragino Sans GB",sans-serif}
      a{color:inherit}
      .wrap{max-width:760px;margin:auto;padding:22px 18px 44px}
      header{display:flex;align-items:center;gap:11px;padding:2px 4px 18px}
      .logo{width:44px;height:44px;border-radius:14px;overflow:hidden;border:1px solid var(--line);background:var(--card);flex:none}
      .logo img{width:100%;height:100%;display:block;object-fit:cover}
      .brand{font-weight:800;font-size:18px;letter-spacing:-.2px}
      .sub{color:var(--muted);font-size:13px}
      .lang{margin-left:auto;flex:none;border:1px solid var(--line);background:var(--card);
      color:var(--accent-dark);border-radius:999px;padding:7px 13px;font:700 12px/1.2 inherit;text-decoration:none}
      .hero{background:var(--card);border:1px solid var(--line);border-radius:28px;padding:24px 24px 22px;
      box-shadow:0 18px 44px -34px rgba(89,58,39,.55)}
      .eyebrow{color:var(--accent);font-weight:800;font-size:12px;letter-spacing:.14em}
      h1{font-size:clamp(28px,7.5vw,42px);line-height:1.15;letter-spacing:-.8px;margin:9px 0 8px}
      .adapted{color:var(--muted);font-size:13.5px;margin:4px 0 0}
      .meta{display:flex;flex-wrap:wrap;gap:8px;margin:13px 0 0}
      .meta span{background:var(--soft);color:#7A4B32;border-radius:999px;padding:5px 11px;font-size:13px;font-weight:700}
      .meta span.tag{background:#EFE5D4;color:#5B4636;font-weight:650}
      .cover{margin:18px 0 0;border-radius:20px;overflow:hidden;border:1px solid var(--line);background:#F3E6D3}
      .cover img{width:100%;display:block;max-height:540px;object-fit:contain;margin:auto}
      .card{background:var(--card);border:1px solid var(--line);border-radius:24px;padding:20px 22px;margin:16px 0}
      .card h2{font-size:16px;letter-spacing:.04em;margin:0 0 13px;color:var(--accent-dark);display:flex;align-items:center;gap:8px}
      .dot{width:9px;height:9px;border-radius:50%;background:var(--green);display:inline-block;flex:none}
      .dot.shop{background:var(--accent)}
      .ingredients{list-style:none;margin:0;padding:0;display:grid;grid-template-columns:1fr 1fr;gap:8px 22px}
      .ingredients li{display:flex;justify-content:space-between;gap:12px;border-bottom:1px dashed #E7D4BC;padding:8px 0}
      .ing-name{font-weight:700}.ing-amount{color:var(--muted);text-align:right;flex:none}
      .steps{list-style:none;margin:0;padding:0;counter-reset:step}
      .steps li{display:flex;gap:13px;padding:5px 0 16px}
      .step-no{width:29px;height:29px;border-radius:50%;background:var(--accent);color:#fff;
      display:grid;place-items:center;font-size:13px;font-weight:800;flex:none;margin-top:2px}
      .step-body{flex:1;min-width:0}
      .step-text{white-space:pre-wrap}
      .step-timer{display:inline-block;margin-top:6px;background:var(--soft);color:var(--accent-dark);
      border-radius:999px;padding:2px 10px;font-size:12.5px;font-weight:700}
      .step-photo{margin-top:10px;border-radius:16px;overflow:hidden;border:1px solid var(--line);background:#F3E6D3}
      .step-photo img{display:block;width:100%;max-height:440px;object-fit:contain;margin:auto}
      .gallery{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:12px}
      .gallery figure{margin:0;border-radius:16px;overflow:hidden;border:1px solid var(--line);background:#F3E6D3}
      .gallery img{display:block;width:100%;max-height:360px;object-fit:contain;margin:auto}
      .gallery figcaption{padding:8px 11px;font-size:13px;color:var(--muted);background:var(--card);border-top:1px solid #EADBC6}
      .links{display:flex;flex-direction:column;gap:10px}
      .link-item{display:block;text-decoration:none;background:#FFFDF8;border:1px solid #E3CEB4;border-radius:16px;
      padding:12px 14px;transition:border-color .15s}
      .link-head{display:flex;align-items:center;gap:8px;justify-content:space-between}
      .link-title{font-weight:750;font-size:15.5px;color:var(--ink);word-break:break-word}
      .link-badge{flex:none;background:var(--soft);color:var(--accent-dark);border-radius:999px;padding:2px 9px;font-size:11.5px;font-weight:750}
      .link-notes{margin-top:5px;font-size:13.5px;color:var(--ink);white-space:pre-wrap}
      .link-url{margin-top:4px;font-size:12px;color:var(--muted);word-break:break-all}
      .intro{white-space:pre-wrap;margin:0}
      .hint{background:var(--soft);border:1px solid var(--line);border-radius:18px;padding:13px 16px;
      color:#7A4B32;font-size:13px;line-height:1.55;margin-top:16px}
      .empty{color:var(--muted);font-size:14px;margin:0}
      footer{color:var(--muted);font-size:13px;text-align:center;margin-top:28px;line-height:1.7}
      footer a{color:var(--accent-dark);font-weight:700;text-decoration:none}
      .error{background:var(--card);border:1px solid var(--line);border-radius:26px;padding:26px;margin-top:8px}
      .error h1{font-size:clamp(26px,7vw,34px)}
      .error p{color:var(--muted);margin:8px 0 18px}
      .button{display:inline-block;background:var(--accent);color:#fff;text-decoration:none;
      padding:11px 18px;border-radius:13px;font-weight:800}
      @media(max-width:560px){.wrap{padding:18px 14px 34px}.hero{padding:20px 18px}.card{padding:18px}
      .ingredients{grid-template-columns:1fr}.gallery{grid-template-columns:1fr}header{padding-bottom:14px}}
      """;

  public String render(RecipeShareService.PublicView view, String token, String lang, String baseUrl) {
    boolean en = "en".equals(lang);
    String name = blank(view.name) ? (en ? "Family recipe" : "家常菜") : view.name;
    String description = metaDescription(view, en);
    String canonical = baseUrl + "/r/" + token;
    String cover = absolute(view.coverUrl, baseUrl);
    String ogImage = cover == null ? baseUrl + "/app-logo.png" : cover;
    String switchHref = "/r/" + token + (en ? "?lang=zh" : "?lang=en");

    StringBuilder b = new StringBuilder(16000);
    b.append("<!doctype html><html lang=\"").append(en ? "en" : "zh-CN").append("\"><head>");
    b.append("<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">");
    b.append("<meta name=\"theme-color\" content=\"#C25B33\">");
    b.append("<meta name=\"robots\" content=\"noindex,nofollow\">");
    b.append("<meta name=\"description\" content=\"").append(attr(description)).append("\">");
    b.append("<meta property=\"og:type\" content=\"article\">");
    b.append("<meta property=\"og:site_name\" content=\"家肴 Family Recipes\">");
    b.append("<meta property=\"og:title\" content=\"").append(attr(name)).append("\">");
    b.append("<meta property=\"og:description\" content=\"").append(attr(description)).append("\">");
    b.append("<meta property=\"og:image\" content=\"").append(attr(ogImage)).append("\">");
    b.append("<meta property=\"og:image:alt\" content=\"").append(attr(name)).append("\">");
    b.append("<meta property=\"og:url\" content=\"").append(attr(canonical)).append("\">");
    b.append("<meta property=\"og:locale\" content=\"").append(en ? "en_US" : "zh_CN").append("\">");
    b.append("<meta name=\"twitter:card\" content=\"summary_large_image\">");
    b.append("<link rel=\"canonical\" href=\"").append(attr(canonical)).append("\">");
    b.append("<link rel=\"icon\" href=\"/app-logo.png\" type=\"image/png\">");
    b.append("<title>").append(text(name)).append(en ? " · Family Recipes" : " · 家肴 Family Recipes").append("</title>");
    b.append("<style>").append(CSS).append("</style></head><body><div class=\"wrap\">");

    b.append("<header><a class=\"logo\" href=\"/\"><img src=\"/app-logo.png\" alt=\"\"></a>")
        .append("<div><div class=\"brand\">家肴 Family Recipes</div><div class=\"sub\">")
        .append(en ? "A taste of home, wherever you are" : "家里的味道，认真记下来")
        .append("</div></div><a class=\"lang\" href=\"").append(attr(switchHref)).append("\">")
        .append(en ? "中文" : "English").append("</a></header>");

    b.append("<main><article class=\"hero\"><div class=\"eyebrow\">")
        .append(en ? "SHARED RECIPE" : "分享菜谱").append("</div><h1>").append(text(name)).append("</h1>");
    if (!blank(view.sourceRecipeName)) {
      b.append("<div class=\"adapted\">")
          .append(en ? "Adapted from: " : "改编自：")
          .append(text(view.sourceRecipeName))
          .append("</div>");
    }
    appendMeta(b, view, en);
    if (cover != null) {
      b.append("<figure class=\"cover\"><img src=\"").append(attr(cover))
          .append("\" alt=\"").append(attr(name)).append("\" loading=\"eager\" fetchpriority=\"high\"></figure>");
    }
    b.append("</article>");

    if (!blank(view.description)) {
      b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
          .append(en ? "Notes & Tips" : "简介与心得")
          .append("</h2><p class=\"intro\">").append(multiline(view.description)).append("</p></section>");
    }

    if (view.ingredients != null && !view.ingredients.isEmpty()) {
      b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
          .append(en ? "Ingredients" : "所需食材").append("</h2><ul class=\"ingredients\">");
      for (RecipeShareService.IngredientLine item : view.ingredients) {
        b.append("<li><span class=\"ing-name\">").append(text(item.name)).append("</span><span class=\"ing-amount\">")
            .append(text(item.amount == null ? "" : item.amount)).append("</span></li>");
      }
      b.append("</ul></section>");
    }

    if (view.steps != null && !view.steps.isEmpty()) {
      b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
          .append(en ? "Method" : "做法步骤").append("</h2><ol class=\"steps\">");
      int fallback = 1;
      for (RecipeShareService.StepLine step : view.steps) {
        int number = step.number == null ? fallback : step.number;
        b.append("<li><span class=\"step-no\">").append(number).append("</span><div class=\"step-body\">");
        if (!blank(step.description)) {
          b.append("<div class=\"step-text\">").append(multiline(step.description)).append("</div>");
        }
        if (step.duration != null && step.duration > 0) {
          b.append("<span class=\"step-timer\">⏱ ")
              .append(step.duration)
              .append(en ? " min" : " 分钟")
              .append("</span>");
        }
        String stepImage = absolute(step.image, baseUrl);
        if (stepImage != null) {
          b.append("<div class=\"step-photo\"><img src=\"").append(attr(stepImage))
              .append("\" alt=\"").append(attr((en ? "Step " : "步骤 ") + number))
              .append("\" loading=\"lazy\" decoding=\"async\"></div>");
        }
        b.append("</div></li>");
        fallback++;
      }
      b.append("</ol></section>");
    }

    if (view.images != null && !view.images.isEmpty()) {
      b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
          .append(en ? "More Photos" : "更多实拍图片").append("</h2><div class=\"gallery\">");
      for (RecipeShareService.GalleryImage img : view.images) {
        String imgUrl = absolute(img.image, baseUrl);
        if (imgUrl == null) continue;
        b.append("<figure><img src=\"").append(attr(imgUrl))
            .append("\" alt=\"").append(attr(blank(img.caption) ? name : img.caption))
            .append("\" loading=\"lazy\" decoding=\"async\">");
        if (!blank(img.caption)) {
          b.append("<figcaption>").append(text(img.caption)).append("</figcaption>");
        }
        b.append("</figure>");
      }
      b.append("</div></section>");
    }

    appendLinksSection(
        b,
        view.externalLinks,
        en ? "Reference & Tutorial Links" : "参考做法 / 教程链接",
        false,
        en);

    appendLinksSection(
        b,
        view.restaurantLinks,
        en ? "Shop, Restaurant & Delivery Links" : "店铺 / 饭店 / 外卖链接",
        true,
        en);

    if (blank(view.description)
        && (view.ingredients == null || view.ingredients.isEmpty())
        && (view.steps == null || view.steps.isEmpty())
        && (view.images == null || view.images.isEmpty())
        && (view.externalLinks == null || view.externalLinks.isEmpty())
        && (view.restaurantLinks == null || view.restaurantLinks.isEmpty())) {
      b.append("<section class=\"card\"><p class=\"empty\">")
          .append(en ? "No details recorded yet." : "这道菜还没有补充详细做法或链接。")
          .append("</p></section>");
    }

    b.append("<div class=\"hint\">")
        .append(en
            ? "Actively shared by family or friends — includes all recipe details and links."
            : "这是家人或好友主动分享给你的完整菜谱，包含做法与关联链接。")
        .append("</div></main>");

    b.append("<footer>").append(en ? "From " : "来自 ")
        .append("<a href=\"/\">家肴 Family Recipes</a>")
        .append(en ? " · No account needed" : " · 不用注册也能查看").append("</footer>");
    b.append("</div></body></html>");
    return b.toString();
  }

  private void appendLinksSection(
      StringBuilder b,
      List<RecipeShareService.LinkLine> links,
      String heading,
      boolean isShop,
      boolean en) {
    if (links == null || links.isEmpty()) return;
    b.append("<section class=\"card\"><h2><span class=\"dot").append(isShop ? " shop" : "").append("\"></span>")
        .append(text(heading)).append("</h2><div class=\"links\">");
    for (RecipeShareService.LinkLine lk : links) {
      if (lk == null || blank(lk.url)) continue;
      String title = blank(lk.title) ? lk.url : lk.title;
      b.append("<a class=\"link-item\" href=\"").append(attr(lk.url))
          .append("\" target=\"_blank\" rel=\"noopener noreferrer\">")
          .append("<div class=\"link-head\"><span class=\"link-title\">")
          .append(isShop ? "🏪 " : "🔗 ")
          .append(text(title))
          .append(" ↗</span>");
      if (!blank(lk.source)) {
        b.append("<span class=\"link-badge\">").append(text(lk.source)).append("</span>");
      }
      b.append("</div>");
      if (!blank(lk.notes)) {
        b.append("<div class=\"link-notes\">").append(multiline(lk.notes)).append("</div>");
      }
      b.append("<div class=\"link-url\">").append(text(lk.url)).append("</div></a>");
    }
    b.append("</div></section>");
  }

  public String renderError(String lang, String baseUrl) {
    boolean en = "en".equals(lang);
    return "<!doctype html><html lang=\"" + (en ? "en" : "zh-CN") + "\"><head>"
        + "<meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
        + "<meta name=\"robots\" content=\"noindex,nofollow\">"
        + "<meta name=\"theme-color\" content=\"#C25B33\">"
        + "<link rel=\"icon\" href=\"/app-logo.png\" type=\"image/png\">"
        + "<title>" + (en ? "This link is unavailable" : "这个链接打不开了") + " · 家肴 Family Recipes</title>"
        + "<style>" + CSS + "</style></head><body><div class=\"wrap\"><header>"
        + "<a class=\"logo\" href=\"/\"><img src=\"/app-logo.png\" alt=\"\"></a>"
        + "<div><div class=\"brand\">家肴 Family Recipes</div><div class=\"sub\">"
        + (en ? "A taste of home, wherever you are" : "家里的味道，认真记下来") + "</div></div>"
        + "<a class=\"lang\" href=\"" + baseUrl + "/\">" + (en ? "Home" : "首页") + "</a></header>"
        + "<main><div class=\"error\"><div class=\"eyebrow\">" + (en ? "LINK UNAVAILABLE" : "链接已失效")
        + "</div><h1>" + (en ? "This recipe link can’t open" : "这个菜谱链接打不开了") + "</h1>"
        + "<p>" + (en ? "It may have been revoked, or the link is incomplete. Ask the family to send it again."
            : "链接可能已被撤销，或者复制不完整。可以让家人重新分享一次。") + "</p>"
        + "<a class=\"button\" href=\"" + baseUrl + "/\">" + (en ? "Open Family Recipes" : "打开家肴") + "</a></div></main>"
        + "<footer>" + (en ? "From " : "来自 ") + "<a href=\"/\">家肴 Family Recipes</a></footer>"
        + "</div></body></html>";
  }

  private void appendMeta(StringBuilder b, RecipeShareService.PublicView view, boolean en) {
    List<String> meta = new ArrayList<>();
    if (view.cookingTime != null) meta.add(en ? view.cookingTime + " min" : view.cookingTime + " 分钟");
    if (view.difficulty != null) meta.add(difficulty(view.difficulty, en));
    if (view.servings != null) meta.add(en ? "Serves " + view.servings : view.servings + " 人份");
    List<String> tags = view.tags == null ? List.of() : view.tags;
    if (meta.isEmpty() && tags.isEmpty()) return;
    b.append("<div class=\"meta\">");
    for (String item : meta) b.append("<span>").append(text(item)).append("</span>");
    for (String tag : tags) {
      if (!blank(tag)) b.append("<span class=\"tag\">#").append(text(tag)).append("</span>");
    }
    b.append("</div>");
  }

  private String difficulty(Integer value, boolean en) {
    return switch (value) {
      case 1 -> en ? "Easy" : "简单";
      case 2 -> en ? "Fairly easy" : "较易";
      case 3 -> en ? "Moderate" : "适中";
      case 4 -> en ? "Hard" : "较难";
      case 5 -> en ? "Very hard" : "困难";
      default -> en ? "Moderate" : "适中";
    };
  }

  private String metaDescription(RecipeShareService.PublicView view, boolean en) {
    String value = view.description == null ? "" : view.description.replaceAll("\\s+", " ").trim();
    if (value.isBlank()) {
      value = en ? "A complete family recipe shared with you." : "一份家人主动分享的完整菜谱，打开就能查看。";
    }
    return value.length() <= 140 ? value : value.substring(0, 140) + "…";
  }

  private String absolute(String url, String baseUrl) {
    if (url == null || url.isBlank()) return null;
    if (url.startsWith("http://") || url.startsWith("https://")) return url;
    if (url.startsWith("/")) return baseUrl + url;
    return null;
  }

  private boolean blank(String value) {
    return value == null || value.isBlank();
  }

  private String text(String value) {
    return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8");
  }

  private String attr(String value) {
    return HtmlUtils.htmlEscape(value == null ? "" : value, "UTF-8");
  }

  private String multiline(String value) {
    return text(value).replace("\r\n", "\n").replace("\n", "<br>");
  }
}
