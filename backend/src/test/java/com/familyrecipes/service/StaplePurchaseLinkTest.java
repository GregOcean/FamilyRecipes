package com.familyrecipes.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.familyrecipes.common.ApiException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class StaplePurchaseLinkTest {

  @Test
  void normalizePurchaseLinksExtractsCleanUrlPlatformAndDefaultTitleFromShareText() {
    List<StapleService.PurchaseLink> input =
        List.of(
            new StapleService.PurchaseLink(
                "",
                "【天猫超市】千禾御藏本酿180天特级生抽500ml https://m.tb.cn/h.5xyz123",
                null,
                "买玻璃瓶装"),
            new StapleService.PurchaseLink(
                "山姆会员商店极速达",
                "https://www.samsclub.cn/p/12345",
                "",
                "常备两瓶"));

    List<StapleService.PurchaseLink> clean =
        StapleService.normalizePurchaseLinks(input, "头道生抽");

    assertEquals(2, clean.size());
    assertEquals("https://m.tb.cn/h.5xyz123", clean.get(0).url());
    assertEquals("淘宝", clean.get(0).source());
    assertEquals("买玻璃瓶装", clean.get(0).notes());

    assertEquals("山姆会员商店极速达", clean.get(1).title());
    assertEquals("山姆", clean.get(1).source());
    assertEquals("常备两瓶", clean.get(1).notes());
  }

  @Test
  void normalizePurchaseLinksRejectsNonHttpSchemes() {
    List<StapleService.PurchaseLink> bad =
        List.of(new StapleService.PurchaseLink("bad", "javascript:alert(1)", null, null));
    assertThrows(ApiException.class, () -> StapleService.normalizePurchaseLinks(bad, "生抽"));
  }

  @Test
  void parsePurchaseLinksJsonHandlesNullEmptyAndValidJson() throws Exception {
    ObjectMapper mapper = new ObjectMapper();
    assertEquals(List.of(), StapleService.parsePurchaseLinksJson(mapper, null));
    assertEquals(List.of(), StapleService.parsePurchaseLinksJson(mapper, ""));

    String json =
        "[{\"title\":\"京东自营五常大米\",\"url\":\"https://item.jd.com/100012.html\",\"notes\":\"10kg袋装\"}]";
    List<StapleService.PurchaseLink> parsed = StapleService.parsePurchaseLinksJson(mapper, json);
    assertEquals(1, parsed.size());
    assertEquals("京东", parsed.get(0).source());
    assertEquals("10kg袋装", parsed.get(0).notes());
  }
}
