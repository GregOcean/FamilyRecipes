package com.familyrecipes.service;

import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** 服务端渲染免登录菜谱页，保证微信等抓取器能直接读到 OG 标签。 */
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
      h1{font-size:clamp(30px,8vw,44px);line-height:1.12;letter-spacing:-1px;margin:9px 0 10px}
      .meta{display:flex;flex-wrap:wrap;gap:8px;margin:14px 0 0}
      .meta span{background:var(--soft);color:#7A4B32;border-radius:999px;padding:5px 11px;font-size:13px;font-weight:700}
      .cover{margin:20px 0 0;border-radius:20px;overflow:hidden;border:1px solid var(--line);background:var(--soft)}
      .cover img{width:100%;display:block;max-height:520px;object-fit:cover}
      .card{background:var(--card);border:1px solid var(--line);border-radius:24px;padding:20px 22px;margin:16px 0}
      .card h2{font-size:16px;letter-spacing:.04em;margin:0 0 13px;color:var(--accent-dark);display:flex;align-items:center;gap:8px}
      .dot{width:9px;height:9px;border-radius:50%;background:var(--green);display:inline-block;flex:none}
      .ingredients{list-style:none;margin:0;padding:0;display:grid;grid-template-columns:1fr 1fr;gap:8px 22px}
      .ingredients li{display:flex;justify-content:space-between;gap:12px;border-bottom:1px dashed #E7D4BC;padding:8px 0}
      .ing-name{font-weight:700}.ing-amount{color:var(--muted);text-align:right;flex:none}
      .steps{list-style:none;margin:0;padding:0;counter-reset:step}
      .steps li{display:flex;gap:13px;padding:5px 0 16px}
      .step-no{width:29px;height:29px;border-radius:50%;background:var(--accent);color:#fff;
      display:grid;place-items:center;font-size:13px;font-weight:800;flex:none;margin-top:2px}
      .step-body{flex:1;min-width:0}
      .step-text{white-space:pre-wrap}
      .step-photo{margin-top:10px;border-radius:16px;overflow:hidden;border:1px solid var(--line);background:var(--soft)}
      .step-photo img{display:block;width:100%;max-height:420px;object-fit:cover}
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
      .ingredients{grid-template-columns:1fr}header{padding-bottom:14px}}
      """;

  public String render(RecipeShareService.PublicView view, String token, String lang, String baseUrl) {
    boolean en = "en".equals(lang);
    String name = blank(view.name) ? (en ? "Family recipe" : "家常菜") : view.name;
    String description = metaDescription(view, en);
    String canonical = baseUrl + "/r/" + token;
    String cover = absolute(view.coverUrl, baseUrl);
    String ogImage = cover == null ? baseUrl + "/app-logo.png" : cover;
    String switchHref = "/r/" + token + (en ? "?lang=zh" : "?lang=en");

    StringBuilder b = new StringBuilder(12000);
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
        .append(en ? "FAMILY RECIPE" : "家常菜谱").append("</div><h1>").append(text(name)).append("</h1>");
    appendMeta(b, view, en);
    if (cover != null) {
      b.append("<figure class=\"cover\"><img src=\"").append(attr(cover))
          .append("\" alt=\"").append(attr(name)).append("\" loading=\"eager\" fetchpriority=\"high\"></figure>");
    }
    b.append("</article>");

    if ((view.ingredients == null || view.ingredients.isEmpty())
        && (view.steps == null || view.steps.isEmpty())
        && !blank(view.description)) {
      b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
          .append(en ? "About this dish" : "这道菜")
          .append("</h2><p class=\"intro\">").append(multiline(view.description)).append("</p></section>");
    }

    b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
        .append(en ? "Ingredients" : "所需食材").append("</h2>");
    if (view.ingredients == null || view.ingredients.isEmpty()) {
      b.append("<p class=\"empty\">").append(en ? "No ingredients listed." : "还没有记录食材。").append("</p>");
    } else {
      b.append("<ul class=\"ingredients\">");
      for (RecipeShareService.IngredientLine item : view.ingredients) {
        b.append("<li><span class=\"ing-name\">").append(text(item.name)).append("</span><span class=\"ing-amount\">")
            .append(text(item.amount == null ? "" : item.amount)).append("</span></li>");
      }
      b.append("</ul>");
    }
    b.append("</section>");

    b.append("<section class=\"card\"><h2><span class=\"dot\"></span>")
        .append(en ? "Method" : "做法").append("</h2>");
    if (view.steps == null || view.steps.isEmpty()) {
      b.append("<p class=\"empty\">").append(en ? "No steps recorded yet." : "还没有记录步骤。").append("</p>");
    } else {
      b.append("<ol class=\"steps\">");
      int fallback = 1;
      for (RecipeShareService.StepLine step : view.steps) {
        int number = step.number == null ? fallback : step.number;
        b.append("<li><span class=\"step-no\">").append(number).append("</span><div class=\"step-body\"><div class=\"step-text\">")
            .append(multiline(step.description)).append("</div>");
        String stepImage = absolute(step.image, baseUrl);
        if (stepImage != null) {
          b.append("<div class=\"step-photo\"><img src=\"").append(attr(stepImage))
              .append("\" alt=\"").append(attr((en ? "Step " : "步骤 ") + number))
              .append("\" loading=\"lazy\" decoding=\"async\"></div>");
        }
        b.append("</div></li>");
        fallback++;
      }
      b.append("</ol>");
    }
    b.append("</section>");

    b.append("<div class=\"hint\">")
        .append(en
            ? "A snapshot shared by family. Later edits to the original recipe won’t change this page."
            : "这是家人分享的菜谱快照，原菜谱后续修改不会改变这一页。")
        .append("</div></main>");

    b.append("<footer>").append(en ? "From " : "来自 ")
        .append("<a href=\"/\">家肴 Family Recipes</a>")
        .append(en ? " · No account needed" : " · 不用注册也能查看").append("</footer>");
    b.append("</div></body></html>");
    return b.toString();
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
        + "<a class=\"button\" href=\"/\">" + (en ? "Open Family Recipes" : "打开家肴") + "</a></div></main>"
        + "<footer>" + (en ? "From " : "来自 ") + "<a href=\"/\">家肴 Family Recipes</a></footer>"
        + "</div></body></html>";
  }

  private void appendMeta(StringBuilder b, RecipeShareService.PublicView view, boolean en) {
    List<String> meta = new ArrayList<>();
    if (view.cookingTime != null) meta.add(en ? view.cookingTime + " min" : view.cookingTime + " 分钟");
    if (view.difficulty != null) meta.add(difficulty(view.difficulty, en));
    if (view.servings != null) meta.add(en ? "Serves " + view.servings : view.servings + " 人份");
    if (meta.isEmpty()) return;
    b.append("<div class=\"meta\">");
    for (String item : meta) b.append("<span>").append(text(item)).append("</span>");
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
      value = en ? "A family recipe snapshot, ready to cook." : "一份家人分享的菜谱快照，打开就能做。";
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
    return HtmlUtils.htmlEscape(value == null ? "" : value);
  }

  private String attr(String value) {
    return HtmlUtils.htmlEscape(value == null ? "" : value);
  }

  private String multiline(String value) {
    return text(value).replace("\r\n", "\n").replace("\n", "<br>");
  }
}
