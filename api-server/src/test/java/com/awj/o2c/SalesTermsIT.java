package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 価格、特売、履歴について、どの日にどの値が適用されるかを検証する。 */
class SalesTermsIT extends IntegrationTestBase {

  final String sfx = UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
  final String product = "ST-P-" + sfx;
  final String customer = "ST-C-" + sfx;

  void setUp() {
    assertThat(
            post(
                    ADMIN,
                    "/products?productId=" + product,
                    map(
                        "displayName",
                        "特売品",
                        "displayNameEn",
                        "Offer item",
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
                        "2026-01-01"))
                .status())
        .isEqualTo(201);
    price("2026-01-01", "1000");
    Res c =
        post(
            SALES,
            "/customers?customerId=" + customer,
            map(
                "title",
                "旧社名",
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
                addresses(customer, "13")));
    assertThat(c.status()).as(c.body().toString()).isEqualTo(201);
  }

  void price(String firstDate, String unitPrice) {
    assertThat(
            post(
                    SALES,
                    "/priceLists/PL-JP-DEALER/prices:revise",
                    map(
                        "firstDate",
                        firstDate,
                        "prices",
                        List.of(
                            map("product", "products/" + product, "unitPrice", yen(unitPrice)))))
                .status())
        .isEqualTo(200);
  }

  void offer(String code, String pct, String start, String end, Integer min, Integer max) {
    Res r =
        post(
            SALES,
            "/specialOffers?specialOfferId=" + code + sfx,
            map(
                "description",
                code,
                "discountRate",
                decimal(pct),
                "offerType",
                "Volume Discount",
                "category",
                "Reseller",
                "firstDate",
                start,
                "lastDate",
                end,
                "minQuantity",
                min,
                "maxQuantity",
                max,
                "products",
                List.of("products/" + product)));
    assertThat(r.status()).as(r.body().toString()).isEqualTo(201);
  }

  /** 明細が 1 行の受注の「特売コード/割引率/単価」。 */
  String terms(String orderDate, String qty, Object... override) {
    List<Object> line =
        new ArrayList<>(List.of("product", "products/" + product, "quantity", decimal(qty)));
    line.addAll(List.of(override));
    Res r =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + customer,
                "orderChannel",
                "WEB",
                "orderDate",
                orderDate,
                "lines",
                List.of(map(line.toArray()))));
    assertThat(r.status()).as(r.body().toString()).isEqualTo(201);
    JsonNode l = r.body().get("lines").get(0);
    return text(l.get("specialOffer")).replace("specialOffers/", "").replace(sfx, "")
        + " "
        + text(l.get("discountRate"))
        + " "
        + text(l.get("unitPrice"));
  }

  @Test
  void bestOffer_byDateAndQuantity_unlessNegotiated() {
    setUp();
    offer("VOL-", "0.05", "2026-01-01", "2026-12-31", 20, 39);
    offer("CAMP-", "0.10", "2026-06-01", "2026-06-30", null, null);
    assertThat(terms("2026-05-31", "19")).isEqualTo("NO_DISCOUNT 0 1000");
    assertThat(terms("2026-05-31", "20")).isEqualTo("VOL- 0.05 1000");
    assertThat(terms("2026-05-31", "39")).isEqualTo("VOL- 0.05 1000");
    assertThat(terms("2026-05-31", "40")).isEqualTo("NO_DISCOUNT 0 1000");
    assertThat(terms("2026-06-01", "20"))
        .as("the larger discount wins")
        .isEqualTo("CAMP- 0.1 1000");
    assertThat(terms("2026-06-30", "1")).as("end date included").isEqualTo("CAMP- 0.1 1000");
    assertThat(terms("2026-07-01", "1")).isEqualTo("NO_DISCOUNT 0 1000");
    assertThat(terms("2026-06-01", "20", "discountRate", decimal("0.03")))
        .isEqualTo("NO_DISCOUNT 0.03 1000");
    assertThat(terms("2026-06-01", "20", "unitPrice", yen("900"))).isEqualTo("NO_DISCOUNT 0 900");
  }

  @Test
  void historyPeriods_includeTheirEndDate_andDoNotOverlap() throws Exception {
    setUp();
    price("2026-04-01", "1100");
    assertThat(terms("2026-03-31", "1")).isEqualTo("NO_DISCOUNT 0 1000");
    assertThat(terms("2026-04-01", "1")).isEqualTo("NO_DISCOUNT 0 1100");

    String prices = "/priceLists/PL-JP-DEALER/prices";
    Res march = get(SALES, prices + "/" + product + "?asOf=2026-03-31");
    assertThat(march.text("lastDate")).isEqualTo("2026-03-31");
    assertThat(get(SALES, prices + "?pageSize=1000&asOf=2026-03-31").body().get("prices"))
        .contains(march.body());
    assertThat(get(SALES, prices + "/" + product + "?asOf=2025-12-31").status()).isEqualTo(404);

    String path = "/products/" + product;
    String revise = path + ":revisePrice";
    String etag = get(ADMIN, path).etag();
    assertThat(action(ADMIN, revise, etag, map("listPrice", yen("2100"))).status())
        .as("no effectiveDate")
        .isEqualTo(400);
    assertThat(action(ADMIN, revise, etag, map("effectiveDate", "2026-04-01")).status())
        .as("no price")
        .isEqualTo(400);
    assertThat(patch(ADMIN, path, etag, map("listPrice", yen("2100"))).status())
        .as("prices change by :revisePrice only")
        .isEqualTo(400);
    Res p =
        action(
            ADMIN,
            revise,
            etag,
            map(
                "listPrice",
                yen("2100"),
                "standardCost",
                yen("850"),
                "effectiveDate",
                "2026-04-01"));
    assertThat(p.status()).as(p.body().toString()).isEqualTo(200);
    assertThat(
            action(
                    ADMIN,
                    revise,
                    p.etag(),
                    map("standardCost", yen("1"), "effectiveDate", "2026-02-01"))
                .status())
        .isEqualTo(422);
    assertThat(patch(ADMIN, path, p.etag(), map("lastSellDate", "2026-08-31")).status())
        .isEqualTo(200);
    assertThat(terms("2026-08-31", "1")).as("last day on sale").startsWith("NO_DISCOUNT");
    assertThat(
            post(
                    SALES,
                    "/salesOrders",
                    map(
                        "customer",
                        "customers/" + customer,
                        "orderChannel",
                        "WEB",
                        "orderDate",
                        "2026-09-01",
                        "lines",
                        List.of(map("product", "products/" + product, "quantity", decimal("1")))))
                .status())
        .isEqualTo(422);

    try (var db = DriverManager.getConnection(dbUrl());
        var st = db.createStatement()) {
      for (String[] t :
          new String[][] {
            {"production.product_cost_history", "standard_cost"},
            {"production.product_list_price_history", "list_price"}
          }) {
        var rs =
            st.executeQuery(
                "SELECT string_agg(start_date || '..' || COALESCE(end_date::text, '') || '=' || round(h."
                    + t[1]
                    + "), ' ' ORDER BY start_date) FROM "
                    + t[0]
                    + " h JOIN production.product USING (product_id) WHERE product_number = '"
                    + product
                    + "'");
        rs.next();
        assertThat(rs.getString(1))
            .isEqualTo(
                "2026-01-01..2026-03-31="
                    + (t[1].equals("list_price") ? "2000" : "800")
                    + " 2026-04-01..="
                    + (t[1].equals("list_price") ? "2100" : "850"));
      }
    }
  }

  @Test
  void storeOnlyChange_advancesTheCustomerVersion() {
    setUp();
    String path = "/customers/" + customer;
    Res before = get(SALES, path);
    Res after = patch(SALES, path, before.etag(), map("title", "新社名"));
    assertThat(after.text("title")).isEqualTo("新社名");
    assertThat(after.etag()).isNotEqualTo(before.etag());
    assertThat(after.text("updateTime")).isGreaterThan(before.text("updateTime"));
    assertThat(patch(SALES, path, before.etag(), map("title", "競合")).status()).isEqualTo(412);
  }

  /** 監査列はデータベースに保存した値と一致する。応答と ETag は、更新後のデータベースの値と一致する。 */
  @Test
  void everyPatch_advancesTheVersionByOne_andReturnsTheStoredAuditColumns() throws Exception {
    setUp();
    for (String[] t :
        List.of(
            new String[] {
              "/customers/" + customer, "sales.customer", "account_number", customer, "title"
            },
            new String[] {
              "/products/" + product, "production.product", "product_number", product, "displayName"
            })) {
      Res before = get(ADMIN, t[0]);
      Res after = patch(ADMIN, t[0], before.etag(), map(t[4], before.text(t[4])));
      assertThat(after.status()).as(after.body().toString()).isEqualTo(200);
      int version = before.body().get("rowVersion").asInt() + 1;
      try (var c = DriverManager.getConnection(dbUrl());
          var rs =
              c.createStatement()
                  .executeQuery(
                      "SELECT row_version, created_by, updated_by FROM %s WHERE %s = '%s'"
                          .formatted(t[1], t[2], t[3]))) {
        rs.next();
        assertThat(rs.getInt(1)).isEqualTo(version);
        assertThat(after.etag()).isEqualTo("\"" + version + "\"");
        assertThat(after.body().get("rowVersion").asInt()).isEqualTo(version);
        assertThat(after.text("creator")).isEqualTo(rs.getString(2));
        assertThat(after.text("updater")).isEqualTo(rs.getString(3)).isEqualTo("it-admin");
      }
    }
  }

  @Test
  void stateProvince_movesToAnotherTerritory() {
    String path = "/stateProvinces/JP-15";
    Res before = get(SALES, path);
    assertThat(before.text("salesTerritory")).isEqualTo("salesTerritories/JP-CENTRAL");
    Res after =
        patch(SALES, path, before.etag(), map("salesTerritory", "salesTerritories/JP-EAST"));
    assertThat(after.text("salesTerritory")).isEqualTo("salesTerritories/JP-EAST");
    assertThat(
            patch(SALES, path, before.etag(), map("salesTerritory", "salesTerritories/JP-WEST"))
                .status())
        .isEqualTo(412);
  }

  @Test
  void foreignCurrencyOrder_keepsItsRate() {
    Map<String, Object> rate =
        map(
            "name",
            "currencyRates/usd-jpy-2026-02-02",
            "averageRate",
            decimal("150.25"),
            "endOfDayRate",
            decimal("150.5"));
    Map<String, Object> batch = map("requests", List.of(map("currencyRate", rate)));
    assertThat(call(FINANCE, "POST", "/currencyRates:batchUpdate", batch, Map.of()).status())
        .as("the rate does not exist")
        .isEqualTo(404);
    batch.put("allowMissing", true);
    Res updated = call(FINANCE, "POST", "/currencyRates:batchUpdate", batch, Map.of());
    assertThat(updated.status()).as(updated.body().toString()).isEqualTo(200);
    assertThat(get(FINANCE, "/currencyRates/usd-jpy-2026-02-02").text("averageRate"))
        .isEqualTo("150.25");
    setUp();
    assertThat(
            post(
                    SALES,
                    "/priceLists/PL-US-DIST/prices:revise",
                    map(
                        "firstDate",
                        "2026-01-01",
                        "prices",
                        List.of(
                            map(
                                "product",
                                "products/" + product,
                                "unitPrice",
                                money("USD", "9.5")))))
                .status())
        .isEqualTo(200);
    String code = customer + "US";
    assertThat(
            post(
                    SALES,
                    "/customers?customerId=" + code,
                    map(
                        "title",
                        "Overseas",
                        "customerSegment",
                        "OVERSEAS_DISTRIBUTOR",
                        "salesTerritory",
                        "salesTerritories/APAC",
                        "priceList",
                        "priceLists/PL-US-DIST",
                        "paymentTermCode",
                        "NET30",
                        "currencyCode",
                        "USD",
                        "taxTreatment",
                        "EXPORT",
                        "addresses",
                        addresses(code, "13")))
                .status())
        .isEqualTo(201);
    Res o =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + code,
                "orderChannel",
                "EMAIL_FAX",
                "orderDate",
                "2026-02-03",
                "lines",
                List.of(map("product", "products/" + product, "quantity", decimal("3")))));
    assertThat(o.status()).as(o.body().toString()).isEqualTo(201);
    assertThat(o.text("jpyExchangeRate")).isEqualTo("150.25");
    assertThat(o.text("totalDue")).isEqualTo("28.5");
  }
}
