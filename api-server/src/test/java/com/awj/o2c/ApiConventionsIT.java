package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** すべてのリソースに共通の規則 (AIP) を検証する: リソース名、ページ分割、filter、部分更新。 */
class ApiConventionsIT extends IntegrationTestBase {

  final String sfx = UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);

  Res product(String id) {
    return post(
        ADMIN,
        "/products?productId=" + id,
        map(
            "displayName",
            "共通規則の検証",
            "displayNameEn",
            "Conventions",
            "subcategoryCode",
            "HELMETS",
            "unitMeasureCode",
            "EA",
            "taxCategoryCode",
            "STANDARD",
            "listPrice",
            yen("2000"),
            "standardCost",
            yen("800"),
            "firstSellDate",
            "2026-01-01"));
  }

  Res customer(String id) {
    return post(
        SALES,
        "/customers?customerId=" + id,
        map(
            "title",
            id,
            "customerSegment",
            "SPECIALTY_DEALER",
            "salesTerritory",
            "salesTerritories/JP-EAST",
            "salesEmployee",
            "employees/E0101",
            "priceList",
            "priceLists/PL-JP-DEALER",
            "paymentTermCode",
            "EOM_NEXT_EOM",
            "currencyCode",
            "JPY",
            "addresses",
            addresses(id, "13")));
  }

  static String filter(String expression) {
    return "filter=" + URLEncoder.encode(expression, StandardCharsets.UTF_8);
  }

  @Test
  void name_isThePathOfTheResource() {
    product("AC-N-" + sfx);
    customer("AC-N-" + sfx);
    post(
        SALES,
        "/specialOffers?specialOfferId=AC-N-" + sfx,
        map(
            "description",
            "リソース名の検証",
            "discountRate",
            decimal("0.05"),
            "offerType",
            "Volume Discount",
            "category",
            "Reseller",
            "firstDate",
            "2026-01-01",
            "lastDate",
            "2026-01-31",
            "products",
            List.of()));
    for (String collection :
        List.of(
            "customers",
            "employees",
            "fiscalPeriods",
            "locations",
            "priceLists",
            "products",
            "salesTerritories",
            "shipMethods",
            "specialOffers",
            "stateProvinces")) {
      Res page = get(ADMIN, "/" + collection + "?pageSize=1");
      assertThat(page.body().get(collection)).as(collection).hasSize(1);
      String name = page.body().get(collection).get(0).get("name").asString();
      assertThat(get(ADMIN, "/" + name).text("name")).isEqualTo(name).startsWith(collection + "/");
    }
  }

  @Test
  void pages_coverEveryItemOnce_andRejectChangedArguments() {
    List<String> names = new ArrayList<>();
    String token = "";
    do {
      Res page = get(ADMIN, "/stateProvinces?pageSize=20&pageToken=" + token);
      page.body().get("stateProvinces").forEach(s -> names.add(s.get("name").asString()));
      token = page.body().has("nextPageToken") ? page.text("nextPageToken") : null;
    } while (token != null);
    assertThat(names).hasSizeGreaterThan(40).doesNotHaveDuplicates();

    String next = get(ADMIN, "/employees?pageSize=1").text("nextPageToken");
    assertThat(get(ADMIN, "/employees?pageSize=2&pageToken=" + next).status()).isEqualTo(200);
    String changed = "&" + filter("updateTime >= \"2020-01-01T00:00:00Z\"");
    for (String path :
        List.of(
            "/employees?pageToken=" + next + changed,
            "/locations?pageToken=" + next,
            "/employees?pageToken=x",
            "/employees?pageSize=-1",
            "/employees?pageSize=ten")) {
      assertThat(get(ADMIN, path).status()).as(path).isEqualTo(400);
    }
  }

  @Test
  void filter_selectsByUpdateTime_andRejectsUnsupportedExpressions() {
    Res created = product("AC-F-" + sfx);
    String since = "updateTime >= \"" + created.text("updateTime") + "\"";
    assertThat(get(ADMIN, "/products?" + filter(since)).body().get("products").toString())
        .contains(created.text("name"));
    String future = since + " AND updateTime > \"2999-01-01T00:00:00+09:00\"";
    assertThat(get(ADMIN, "/products?" + filter(future)).body().get("products")).isEmpty();
    for (String expression :
        List.of(
            "updateTime",
            "updateTime = \"yesterday\"",
            "color = \"red\"",
            since + " OR " + since,
            since + " AND")) {
      assertThat(get(ADMIN, "/products?" + filter(expression)).status())
          .as(expression)
          .isEqualTo(400);
    }
  }

  @Test
  void filter_supportsTheFieldsOfEachResource() {
    for (String[] accepted :
        new String[][] {
          {"customers", "salesTerritory = \"salesTerritories/JP-EAST\""},
          {"salesOrders", "customer = \"customers/C1\" AND state = \"DRAFT\""},
          {"salesOrders", "orderDate >= \"2026-10-01\" AND orderDate < \"2026-11-01\""},
          {"invoices", "customer = \"customers/C1\""},
          {"openItems", "customer = \"customers/C1\""},
          {"currencyRates", "baseCurrencyCode = \"USD\" AND currencyRateDate = \"2026-10-01\""}
        }) {
      Res page = get(ADMIN, "/" + accepted[0] + "?" + filter(accepted[1]));
      assertThat(page.status()).as(accepted[1]).isEqualTo(200);
    }
    Res periods = get(ADMIN, "/fiscalPeriods?" + filter("fiscalYear = 2026"));
    assertThat(periods.body().get("fiscalPeriods")).hasSize(12);
    for (String[] rejected :
        new String[][] {
          {"salesOrders", "state = \"UNKNOWN\""},
          {"salesOrders", "orderDate = \"2026-13-01\""},
          {"salesOrders", "customer = \"C1\""},
          {"fiscalPeriods", "fiscalYear = \"2026\""}
        }) {
      Res page = get(ADMIN, "/" + rejected[0] + "?" + filter(rejected[1]));
      assertThat(page.status()).as(rejected[1]).isEqualTo(400);
    }
  }

  @Test
  void patch_followsRfc7396_andRejectsImmutableFields() {
    Res created = customer("AC-P-" + sfx);
    String path = "/" + created.text("name");
    Map<String, Object> patch =
        map(
            "salesEmployee",
            null,
            "currencyCode",
            "JPY",
            "creditState",
            "BLOCKED",
            "unknown",
            null);
    Res patched = patch(SALES, path, created.etag(), patch);
    assertThat(patched.status()).as(patched.body().toString()).isEqualTo(200);
    assertThat(patched.body().has("salesEmployee")).as("null removes the field").isFalse();
    assertThat(patched.text("creditState")).as("read-only fields are ignored").isEqualTo("ACTIVE");
    assertThat(patched.text("salesTerritory")).isEqualTo("salesTerritories/JP-EAST");

    for (Map<String, Object> invalid :
        List.of(
            map("currencyCode", "USD"),
            map("title", null),
            map("creditLimit", money("USD", "1")))) {
      assertThat(patch(ADMIN, path, patched.etag(), invalid).status())
          .as(invalid.toString())
          .isIn(400, 422);
    }
    assertThat(get(SALES, path).etag()).as("nothing was saved").isEqualTo(patched.etag());
  }

  @Test
  void create_requiresAValidUnusedId() {
    assertThat(post(ADMIN, "/products", map()).status()).isEqualTo(400);
    assertThat(product("lower-case").status()).isEqualTo(400);
    Res created = product("AC-I-" + sfx);
    assertThat(created.header("Location")).isEqualTo("/api/v1/products/AC-I-" + sfx);
    assertThat(product("AC-I-" + sfx).status()).isEqualTo(409);
  }

  @Test
  void addProduct_rejectsAProductThatIsAlreadyIncluded() {
    product("AC-O-" + sfx);
    String offer = "/specialOffers/AC-O-" + sfx;
    post(
        SALES,
        "/specialOffers?specialOfferId=AC-O-" + sfx,
        map(
            "description",
            "商品の追加",
            "discountRate",
            decimal("0.05"),
            "offerType",
            "Volume Discount",
            "category",
            "Reseller",
            "firstDate",
            "2026-01-01",
            "lastDate",
            "2026-01-31",
            "products",
            List.of()));
    Map<String, Object> body = map("product", "products/AC-O-" + sfx);
    Res added = post(SALES, offer + ":addProduct", body);
    assertThat(added.status()).as(added.body().toString()).isEqualTo(200);
    assertThat(post(SALES, offer + ":addProduct", body).status()).isEqualTo(409);
  }

  @Test
  void creditState_changesByCustomMethods_forCreditControllersOnly() {
    Res created = customer("AC-S-" + sfx);
    String path = "/" + created.text("name");
    assertThat(action(SALES, path + ":holdCredit", created.etag(), null).status()).isEqualTo(403);
    Res held = action(CREDIT, path + ":holdCredit", created.etag(), null);
    assertThat(held.text("creditState")).isEqualTo("ON_HOLD");
    assertThat(action(CREDIT, path + ":holdCredit", held.etag(), null).status()).isEqualTo(409);
    Res blocked = action(CREDIT, path + ":blockCredit", held.etag(), null);
    assertThat(blocked.text("creditState")).isEqualTo("BLOCKED");
    Res restored = action(CREDIT, path + ":restoreCredit", blocked.etag(), null);
    assertThat(restored.text("creditState")).isEqualTo("ACTIVE");
  }

  @Test
  void openItem_isNotFound_whenNothingIsOpen() {
    assertThat(get(AR, "/openItems/INV-DOES-NOT-EXIST").status()).isEqualTo(404);
  }
}
