package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
                    "/products",
                    map(
                        "productNumber",
                        product,
                        "name",
                        "特売品",
                        "nameEn",
                        "Offer item",
                        "subcategoryCode",
                        "HELMETS",
                        "unitMeasureCode",
                        "EA",
                        "taxCategoryCode",
                        "STANDARD",
                        "listPrice",
                        "2000",
                        "standardCost",
                        "800",
                        "sellStartDate",
                        "2026-01-01"))
                .status())
        .isEqualTo(201);
    price("2026-01-01", "1000");
    Res c =
        post(
            SALES,
            "/customers",
            map(
                "accountNumber",
                customer,
                "name",
                "旧社名",
                "customerSegment",
                "SPECIALTY_DEALER",
                "territoryCode",
                "JP-EAST",
                "salesPersonNumber",
                "E0101",
                "priceListCode",
                "PL-JP-DEALER",
                "paymentTermCode",
                "EOM_NEXT_EOM",
                "currencyCode",
                "JPY",
                "addresses",
                addresses(customer, "13")));
    assertThat(c.status()).as(c.body().toString()).isEqualTo(201);
  }

  void price(String startDate, String unitPrice) {
    assertThat(
            post(
                    SALES,
                    "/price-lists/PL-JP-DEALER/prices",
                    map(
                        "startDate",
                        startDate,
                        "items",
                        List.of(map("productNumber", product, "unitPrice", unitPrice))))
                .status())
        .isEqualTo(201);
  }

  void offer(String code, String pct, String start, String end, Integer min, Integer max) {
    Res r =
        post(
            SALES,
            "/special-offers",
            map(
                "specialOfferCode",
                code + sfx,
                "description",
                code,
                "discountPct",
                pct,
                "type",
                "Volume Discount",
                "category",
                "Reseller",
                "startDate",
                start,
                "endDate",
                end,
                "minQty",
                min,
                "maxQty",
                max,
                "productNumbers",
                List.of(product)));
    assertThat(r.status()).as(r.body().toString()).isEqualTo(201);
  }

  /** 明細が 1 行の受注の「特売コード/割引率/単価」。 */
  String terms(String orderDate, String qty, Object... override) {
    List<Object> line = new ArrayList<>(List.of("productNumber", product, "quantity", qty));
    line.addAll(List.of(override));
    Res r =
        post(
            SALES,
            "/sales-orders",
            map(
                "accountNumber",
                customer,
                "orderChannel",
                "WEB",
                "orderDate",
                orderDate,
                "lines",
                List.of(map(line.toArray()))));
    assertThat(r.status()).as(r.body().toString()).isEqualTo(201);
    JsonNode l = r.body().get("lines").get(0);
    return l.get("specialOfferCode").asString().replace(sfx, "")
        + " "
        + l.get("unitPriceDiscount").asString()
        + " "
        + l.get("unitPrice").asString();
  }

  @Test
  void bestOffer_byDateAndQuantity_unlessNegotiated() {
    setUp();
    offer("VOL-", "0.05", "2026-01-01", "2026-12-31", 20, 39);
    offer("CAMP-", "0.10", "2026-06-01", "2026-06-30", null, null);
    assertThat(terms("2026-05-31", "19")).isEqualTo("NO_DISCOUNT 0.0000 1000.0000");
    assertThat(terms("2026-05-31", "20")).isEqualTo("VOL- 0.0500 1000.0000");
    assertThat(terms("2026-05-31", "39")).isEqualTo("VOL- 0.0500 1000.0000");
    assertThat(terms("2026-05-31", "40")).isEqualTo("NO_DISCOUNT 0.0000 1000.0000");
    assertThat(terms("2026-06-01", "20"))
        .as("the larger discount wins")
        .isEqualTo("CAMP- 0.1000 1000.0000");
    assertThat(terms("2026-06-30", "1"))
        .as("end date included")
        .isEqualTo("CAMP- 0.1000 1000.0000");
    assertThat(terms("2026-07-01", "1")).isEqualTo("NO_DISCOUNT 0.0000 1000.0000");
    assertThat(terms("2026-06-01", "20", "unitPriceDiscount", "0.03"))
        .isEqualTo("NO_DISCOUNT 0.0300 1000.0000");
    assertThat(terms("2026-06-01", "20", "unitPrice", "900"))
        .isEqualTo("NO_DISCOUNT 0.0000 900.0000");
  }

  @Test
  void historyPeriods_includeTheirEndDate_andDoNotOverlap() throws Exception {
    setUp();
    price("2026-04-01", "1100");
    assertThat(terms("2026-03-31", "1")).isEqualTo("NO_DISCOUNT 0.0000 1000.0000");
    assertThat(terms("2026-04-01", "1")).isEqualTo("NO_DISCOUNT 0.0000 1100.0000");

    String path = "/products/" + product;
    assertThat(patch(ADMIN, path, get(ADMIN, path).etag(), map("listPrice", "2100")).status())
        .as("no effectiveDate")
        .isEqualTo(400);
    Res p =
        patch(
            ADMIN,
            path,
            get(ADMIN, path).etag(),
            map("listPrice", "2100", "standardCost", "850", "effectiveDate", "2026-04-01"));
    assertThat(p.status()).as(p.body().toString()).isEqualTo(200);
    assertThat(
            patch(ADMIN, path, p.etag(), map("standardCost", "1", "effectiveDate", "2026-02-01"))
                .status())
        .isEqualTo(422);
    assertThat(patch(ADMIN, path, p.etag(), map("sellEndDate", "2026-08-31")).status())
        .isEqualTo(200);
    assertThat(terms("2026-08-31", "1")).as("last day on sale").startsWith("NO_DISCOUNT");
    assertThat(
            post(
                    SALES,
                    "/sales-orders",
                    map(
                        "accountNumber",
                        customer,
                        "orderChannel",
                        "WEB",
                        "orderDate",
                        "2026-09-01",
                        "lines",
                        List.of(map("productNumber", product, "quantity", "1"))))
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
    Res after = patch(SALES, path, before.etag(), map("name", "新社名"));
    assertThat(after.text("name")).isEqualTo("新社名");
    assertThat(after.etag()).isNotEqualTo(before.etag());
    assertThat(after.text("updatedAt")).isGreaterThan(before.text("updatedAt"));
    assertThat(patch(SALES, path, before.etag(), map("name", "競合")).status()).isEqualTo(412);
  }

  /** 監査列はデータベースに保存した値と一致する。応答と ETag は、更新後のデータベースの値と一致する。 */
  @Test
  void everyPatch_advancesTheVersionByOne_andReturnsTheStoredAuditColumns() throws Exception {
    setUp();
    for (String[] t :
        List.of(
            new String[] {"/customers/" + customer, "sales.customer", "account_number", customer},
            new String[] {
              "/products/" + product, "production.product", "product_number", product
            })) {
      Res before = get(ADMIN, t[0]);
      Res after = patch(ADMIN, t[0], before.etag(), map("name", before.text("name")));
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
        assertThat(after.text("createdBy")).isEqualTo(rs.getString(2));
        assertThat(after.text("updatedBy")).isEqualTo(rs.getString(3)).isEqualTo("it-admin");
      }
    }
  }

  @Test
  void stateProvince_movesToAnotherTerritory() {
    String path = "/state-provinces/JP-15";
    Res before = get(SALES, path);
    assertThat(before.text("territoryCode")).isEqualTo("JP-CENTRAL");
    Res after = patch(SALES, path, before.etag(), map("territoryCode", "JP-EAST"));
    assertThat(after.text("territoryCode")).isEqualTo("JP-EAST");
    assertThat(patch(SALES, path, before.etag(), map("territoryCode", "JP-WEST")).status())
        .isEqualTo(412);
  }

  @Test
  void foreignCurrencyOrder_keepsItsRate() {
    Res put =
        call(
            FINANCE,
            "PUT",
            "/currency-rates",
            map(
                "items",
                List.of(
                    map(
                        "currencyRateDate",
                        "2026-02-02",
                        "fromCurrencyCode",
                        "USD",
                        "toCurrencyCode",
                        "JPY",
                        "averageRate",
                        "150.25",
                        "endOfDayRate",
                        "150.5"))),
            java.util.Map.of());
    assertThat(put.status()).as(put.body().toString()).isEqualTo(204);
    setUp();
    assertThat(
            post(
                    SALES,
                    "/price-lists/PL-US-DIST/prices",
                    map(
                        "startDate",
                        "2026-01-01",
                        "items",
                        List.of(map("productNumber", product, "unitPrice", "9.5"))))
                .status())
        .isEqualTo(201);
    String code = customer + "US";
    assertThat(
            post(
                    SALES,
                    "/customers",
                    map(
                        "accountNumber",
                        code,
                        "name",
                        "Overseas",
                        "customerSegment",
                        "OVERSEAS_DISTRIBUTOR",
                        "territoryCode",
                        "APAC",
                        "priceListCode",
                        "PL-US-DIST",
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
            "/sales-orders",
            map(
                "accountNumber",
                code,
                "orderChannel",
                "EMAIL_FAX",
                "orderDate",
                "2026-02-03",
                "lines",
                List.of(map("productNumber", product, "quantity", "3"))));
    assertThat(o.status()).as(o.body().toString()).isEqualTo(201);
    assertThat(o.text("exchangeRateToJpy")).isEqualTo("150.250000");
    assertThat(o.text("totalDue")).isEqualTo("28.50");
  }
}
