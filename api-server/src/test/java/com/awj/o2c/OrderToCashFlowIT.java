package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** 1 社の得意先について、O2C の全工程を API だけで実行する。 */
class OrderToCashFlowIT extends IntegrationTestBase {

  static String suffix() {
    return UUID.randomUUID().toString().substring(0, 6).toUpperCase(Locale.ROOT);
  }

  /** 商品 2 件 (標準税率と軽減税率) と仕切価格を作成し、SKU を返す。 */
  List<String> products(String sfx) {
    String bike = "IT-BK-" + sfx, gel = "IT-GEL-" + sfx;
    assertThat(
            post(
                    ADMIN,
                    "/products?productId=" + bike,
                    map(
                        "displayName",
                        "ロード 150",
                        "displayNameEn",
                        "Road-150",
                        "subcategoryCode",
                        "ROAD_BIKES",
                        "productLine",
                        "R",
                        "productClass",
                        "H",
                        "productModel",
                        map(
                            "productModelCode",
                            "IT-M-" + sfx,
                            "displayName",
                            "ロード 150",
                            "displayNameEn",
                            "Road-150"),
                        "unitMeasureCode",
                        "EA",
                        "taxCategoryCode",
                        "STANDARD",
                        "listPrice",
                        yen("398000"),
                        "standardCost",
                        yen("215000"),
                        "firstSellDate",
                        "2024-04-01"))
                .status())
        .isEqualTo(201);
    assertThat(
            post(
                    ADMIN,
                    "/products?productId=" + gel,
                    map(
                        "displayName",
                        "エナジージェル",
                        "displayNameEn",
                        "Energy Gel",
                        "subcategoryCode",
                        "ENERGY_GELS",
                        "unitMeasureCode",
                        "BOX",
                        "taxCategoryCode",
                        "REDUCED",
                        "listPrice",
                        yen("4320"),
                        "standardCost",
                        yen("2100"),
                        "firstSellDate",
                        "2024-04-01"))
                .status())
        .isEqualTo(201);
    Res prices =
        post(
            SALES,
            "/priceLists/PL-JP-DEALER/prices:revise",
            map(
                "firstDate",
                "2026-04-01",
                "prices",
                List.of(
                    map("product", "products/" + bike, "unitPrice", yen("258700")),
                    map("product", "products/" + gel, "unitPrice", yen("2808")))));
    assertThat(prices.status()).isEqualTo(200);
    return List.of(bike, gel);
  }

  String customer(String sfx, String term, String creditLimit) {
    String code = "IT-C-" + sfx;
    Res c =
        post(
            SALES,
            "/customers?customerId=" + code,
            map(
                "title",
                "株式会社テスト輪業" + sfx,
                "customerSegment",
                "SPECIALTY_DEALER",
                "salesTerritory",
                "salesTerritories/JP-EAST",
                "salesEmployee",
                "employees/E0101",
                "priceList",
                "priceLists/PL-JP-DEALER",
                "paymentTermCode",
                term,
                "currencyCode",
                "JPY",
                "payerAliases",
                List.of("ｶ)ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx),
                "contacts",
                List.of(
                    map(
                        "contactType",
                        "PURCHASING_MANAGER",
                        "familyName",
                        "架空",
                        "givenName",
                        "花子",
                        "emailAddress",
                        "buyer@example.com",
                        "phoneNumber",
                        "03-0000-0000")),
                "addresses",
                addresses(code, "13")));
    assertThat(c.status()).as(c.body().toString()).isEqualTo(201);
    assertThat(c.text("creditLimit")).isEqualTo("0");
    Res limit = patch(CREDIT, "/customers/" + code, c.etag(), map("creditLimit", yen(creditLimit)));
    assertThat(limit.status()).as(limit.body().toString()).isEqualTo(200);
    return code;
  }

  @Test
  void orderToCash_periodicBilling_withPartialShipment_bankFee_andReversal() throws Exception {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "EOM_NEXT_EOM", "50000000");

    // ---- 受注 (冪等な作成)
    Map<String, Object> order =
        map(
            "customer",
            "customers/" + cust,
            "orderChannel",
            "WEB",
            "purchaseOrderNumber",
            "PO-" + sfx,
            "orderDate",
            "2026-10-01",
            "dueDate",
            "2026-10-10",
            "lines",
            List.of(
                map("product", "products/" + skus.get(0), "quantity", decimal("2")),
                map("product", "products/" + skus.get(1), "quantity", decimal("10"))));
    String key = UUID.randomUUID().toString();
    Res created = call(SALES, "POST", "/salesOrders", order, Map.of("Idempotency-Key", key));
    assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
    String so = created.id();
    assertThat(created.text("state")).isEqualTo("DRAFT");
    assertThat(created.text("subtotal")).isEqualTo("545480");
    assertThat(created.text("taxAmount")).isEqualTo("53986"); // 51740 + floor(2246.4)

    Res replay = call(SALES, "POST", "/salesOrders", order, Map.of("Idempotency-Key", key));
    assertThat(replay.status()).isEqualTo(201);
    assertThat(replay.header("Idempotent-Replayed")).isEqualTo("true");
    assertThat(replay.id()).isEqualTo(so);

    Res reused =
        call(
            SALES,
            "POST",
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-01",
                "lines",
                List.of(map("product", "products/" + skus.get(0), "quantity", decimal("1")))),
            Map.of("Idempotency-Key", key));
    assertThat(reused.status()).isEqualTo(422);

    Res duplicatePo = post(SALES, "/salesOrders", order);
    assertThat(duplicatePo.status()).as("same customer PO twice").isEqualTo(409);

    // ---- 楽観ロック
    assertThat(call(SALES, "POST", "/salesOrders/" + so + ":confirm", null, Map.of()).status())
        .isEqualTo(428);
    assertThat(action(SALES, "/salesOrders/" + so + ":confirm", "\"99\"", null).status())
        .isEqualTo(412);
    Res confirmed = action(SALES, "/salesOrders/" + so + ":confirm", created.etag(), null);
    assertThat(confirmed.text("state")).isEqualTo("CONFIRMED");

    // ---- 分納と、受注数量を超える出荷の拒否
    Res over =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + so,
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                "2026-10-03",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal("3")))));
    assertThat(over.status()).isEqualTo(422);
    Res sh1 =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + so,
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                "2026-10-03",
                "lines",
                List.of(
                    map("orderLineNumber", 1, "quantity", decimal("1")),
                    map("orderLineNumber", 2, "quantity", decimal("10")))));
    assertThat(sh1.status()).as(sh1.body().toString()).isEqualTo(201);
    Res shipped1 =
        action(
            WAREHOUSE,
            "/shipments/" + sh1.id() + ":ship",
            sh1.etag(),
            map(
                "shipDate",
                "2026-10-03",
                "shipTime",
                "2026-10-03T06:30:00Z",
                "shipMethod",
                "shipMethods/CARRIER_A"));
    assertThat(shipped1.status()).as(shipped1.body().toString()).isEqualTo(200);
    assertThat(get(SALES, "/salesOrders/" + so).text("state")).isEqualTo("PARTIALLY_SHIPPED");

    Res sh2 =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + so,
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                "2026-10-08",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal("1")))));
    Res shipped2 =
        action(
            WAREHOUSE,
            "/shipments/" + sh2.id() + ":ship",
            sh2.etag(),
            map("shipDate", "2026-10-08"));
    assertThat(shipped2.status()).isEqualTo(200);
    Res delivered =
        action(WAREHOUSE, "/shipments/" + sh2.id() + ":deliver", shipped2.etag(), map());
    assertThat(delivered.text("state")).isEqualTo("DELIVERED");
    assertThat(get(SALES, "/salesOrders/" + so).text("state")).isEqualTo("SHIPPED");

    // ---- 締め請求 (月末)
    Res run = post(BILLING, "/billingRuns", map("closingDate", "2026-10-31"));
    assertThat(run.status()).as(run.body().toString()).isEqualTo(201);
    assertThat(run.text("state")).isEqualTo("COMPLETED");
    JsonNode invoices =
        get(BILLING, "/invoices?filter=customer%3D%22customers/" + cust + "%22")
            .body()
            .get("invoices");
    assertThat(invoices).hasSize(1);
    JsonNode inv = invoices.get(0);
    assertThat(inv.get("invoiceType").asString()).isEqualTo("INVOICE");
    assertThat(inv.get("billingPeriod").get("lastDate").asString()).isEqualTo("2026-10-31");
    assertThat(inv.get("dueDate").asString()).isEqualTo("2026-11-30");
    assertThat(text(inv.get("totalDue"))).isEqualTo("599466");
    assertThat(inv.get("taxSummaries")).hasSize(2);
    assertThat(inv.get("lines")).hasSize(3);
    assertThat(inv.get("issuerRegistrationNumber").asString()).startsWith("T");
    assertThat(get(SALES, "/salesOrders/" + so).text("state")).isEqualTo("CLOSED");
    String invoice = inv.get("name").asString();

    // ---- 入金: 振込名義は空白を含む半角カナで、振込手数料が差し引かれている
    Res rc =
        post(
            AR,
            "/receipts",
            map(
                "receiptDate",
                "2026-11-30",
                "paymentMethod",
                "BANK_TRANSFER",
                "bankAccountCode",
                "MAIN-001",
                "payer",
                "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                "amount",
                yen("598806")));
    assertThat(rc.status()).as(rc.body().toString()).isEqualTo(201);
    assertThat(rc.text("state")).isEqualTo("UNAPPLIED");
    assertThat(rc.text("customer")).isEqualTo("customers/" + cust);
    String rcNo = rc.id();

    Res overApply =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "invoice",
                        invoice,
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        yen("700000"),
                        "appliedDate",
                        "2026-11-30"))));
    assertThat(overApply.status()).isEqualTo(422);

    Res applied =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "invoice",
                        invoice,
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        yen("598806"),
                        "appliedDate",
                        "2026-11-30"),
                    map(
                        "invoice",
                        invoice,
                        "applicationType",
                        "BANK_FEE",
                        "appliedAmount",
                        yen("660"),
                        "appliedDate",
                        "2026-11-30"))));
    assertThat(applied.status()).as(applied.body().toString()).isEqualTo(200);
    assertThat(applied.text("state")).isEqualTo("APPLIED");
    assertThat(
            get(AR, "/openItems?filter=customer%3D%22customers/" + cust + "%22")
                .body()
                .get("openItems"))
        .isEmpty();

    // ---- 追加だけによる訂正: 振込手数料の消込を取り消す
    String feeId = applied.body().get("applications").get(1).get("applicationId").asString();
    Res reversed =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "applicationType",
                        "BANK_FEE",
                        "appliedDate",
                        "2026-12-01",
                        "reversedApplicationId",
                        feeId))));
    assertThat(reversed.status()).as(reversed.body().toString()).isEqualTo(200);
    JsonNode open =
        get(AR, "/openItems?filter=customer%3D%22customers/" + cust + "%22&asOf=2026-12-31")
            .body()
            .get("openItems");
    assertThat(open).hasSize(1);
    assertThat(text(open.get(0).get("openAmount"))).isEqualTo("660");
    assertThat(open.get(0).get("pastDueDays").asInt()).isEqualTo(31);
    String openItem = "/" + open.get(0).get("name").asString();
    assertThat(get(AR, openItem + "?asOf=2026-12-31").body()).isEqualTo(open.get(0));
    assertThat(get(AR, openItem + "?asOf=2026-11-30").status()).as("settled").isEqualTo(404);
    for (String name : List.of(run.text("name"), rc.text("name"), sh1.text("name"))) {
      assertThat(get(ADMIN, "/" + name).text("name")).isEqualTo(name);
    }

    // ---- 監査証跡: 行、履歴、outbox に操作者が記録される
    try (Connection c = DriverManager.getConnection(dbUrl())) {
      ResultSet rs =
          c.createStatement()
              .executeQuery(
                  """
                  SELECT string_agg(h.to_status || '@' || h.changed_by, ' > ' ORDER BY h.sales_order_status_history_id)
                  FROM sales.sales_order_status_history h JOIN sales.sales_order_header o USING (sales_order_id)
                  WHERE o.sales_order_number = '%s'\
                  """
                      .formatted(so));
      rs.next();
      assertThat(rs.getString(1))
          .isEqualTo(
              "DRAFT@it-sales-desk > CONFIRMED@it-sales-desk > "
                  + "PARTIALLY_SHIPPED@it-warehouse > SHIPPED@it-warehouse > CLOSED@it-billing");
    }
    assertThat(eventTypes(so)).containsExactly("SalesOrderCreated", "SalesOrderConfirmed");
  }

  private static List<String> eventTypes(String aggregateId) throws Exception {
    try (Connection c = DriverManager.getConnection(dbUrl());
        ResultSet rs =
            c.createStatement()
                .executeQuery(
                    """
                    SELECT coalesce(array_agg(event_type ORDER BY occurred_at), '{}')
                    FROM integration.outbox_event WHERE aggregate_id = '%s'\
                    """
                        .formatted(aggregateId))) {
      rs.next();
      return List.of((String[]) rs.getArray(1).getArray());
    }
  }

  @Test
  void secondPeriodicInvoice_carriesForwardTheUnpaidBalance() {
    String sfx = suffix();
    String sku = products(sfx).get(1);
    String cust = customer(sfx, "EOM_NEXT_EOM", "10000000");
    for (String month : List.of("2027-01", "2027-02")) {
      Res o =
          post(
              SALES,
              "/salesOrders",
              map(
                  "customer",
                  "customers/" + cust,
                  "orderChannel",
                  "WEB",
                  "orderDate",
                  month + "-10",
                  "lines",
                  List.of(map("product", "products/" + sku, "quantity", decimal("5")))));
      assertThat(o.status()).as(o.body().toString()).isEqualTo(201);
      String number = o.id();
      action(SALES, "/salesOrders/" + number + ":confirm", o.etag(), null);
      Res sh =
          post(
              WAREHOUSE,
              "/shipments",
              map(
                  "salesOrder",
                  "salesOrders/" + number,
                  "location",
                  "locations/WH-KANTO",
                  "plannedShipDate",
                  month + "-11",
                  "lines",
                  List.of(map("orderLineNumber", 1, "quantity", decimal("5")))));
      Res shipped =
          action(
              WAREHOUSE,
              "/shipments/" + sh.id() + ":ship",
              sh.etag(),
              map("shipDate", month + "-11"));
      assertThat(shipped.status()).as(shipped.body().toString()).isEqualTo(200);
      String closingDate = java.time.YearMonth.parse(month).atEndOfMonth().toString();
      Res run = post(BILLING, "/billingRuns", map("closingDate", closingDate));
      assertThat(run.status()).as(run.body().toString()).isEqualTo(201);
    }
    JsonNode invoices =
        get(BILLING, "/invoices?filter=customer%3D%22customers/" + cust + "%22")
            .body()
            .get("invoices");
    assertThat(invoices).hasSize(2);
    JsonNode second = invoices.get(1);
    assertThat(second.get("billingPeriod").get("firstDate").asString()).isEqualTo("2027-02-01");
    assertThat(text(second.get("previousBilledAmount"))).isEqualTo("15163");
    assertThat(text(second.get("receivedAmount"))).isEqualTo("0");
    assertThat(text(second.get("carriedForwardAmount"))).isEqualTo("15163");
  }

  @Test
  void perShipmentCustomer_isInvoicedAtShipment_andReturnCreatesCreditMemo() {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "NET30", "10000000");
    Res o =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "SALES_REP",
                "orderDate",
                "2026-09-10",
                "lines",
                List.of(map("product", "products/" + skus.get(1), "quantity", decimal("5")))));
    action(SALES, "/salesOrders/" + o.id() + ":confirm", o.etag(), null);
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + o.id(),
                "location",
                "locations/WH-KANSAI",
                "plannedShipDate",
                "2026-09-11",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal("5")))));
    Res shipped =
        action(
            WAREHOUSE, "/shipments/" + sh.id() + ":ship", sh.etag(), map("shipDate", "2026-09-11"));
    assertThat(shipped.text("invoice")).startsWith("invoices/INV-202609-");
    assertThat(get(SALES, "/salesOrders/" + o.id()).text("state")).isEqualTo("CLOSED");
    JsonNode inv = get(BILLING, "/" + shipped.text("invoice")).body();
    assertThat(inv.get("dueDate").asString()).isEqualTo("2026-10-11");
    assertThat(text(inv.get("totalDue"))).isEqualTo("15163"); // 14040 + floor(1123.2)

    Res overReturn =
        post(
            SALES,
            "/salesReturns",
            map(
                "shipment",
                "shipments/" + sh.id(),
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                "2026-09-15",
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", decimal("6")))));
    assertThat(overReturn.status()).isEqualTo(422);
    Res ret =
        post(
            SALES,
            "/salesReturns",
            map(
                "shipment",
                "shipments/" + sh.id(),
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                "2026-09-15",
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", decimal("2")))));
    assertThat(ret.status()).as(ret.body().toString()).isEqualTo(201);
    Res received =
        action(
            WAREHOUSE,
            "/salesReturns/" + ret.id() + ":receive",
            ret.etag(),
            map("receivedDate", "2026-09-18", "disposition", "SCRAP"));
    assertThat(received.status()).as(received.body().toString()).isEqualTo(200);
    assertThat(received.text("state")).isEqualTo("CLOSED");
    JsonNode cm = get(BILLING, "/" + received.text("creditMemoInvoice")).body();
    assertThat(cm.get("invoiceType").asString()).isEqualTo("CREDIT_MEMO");
    assertThat(text(cm.get("totalDue"))).isEqualTo("-6065"); // -5616 + trunc(-449.28)
    assertThat(cm.get("originalInvoice").asString()).isEqualTo(shipped.text("invoice"));

    // ---- 赤伝相殺: 得意先が請求額から赤伝の額を差し引いて支払い、1 件の入金で両方を消し込む
    Res rc =
        post(
            AR,
            "/receipts",
            map(
                "receiptDate",
                "2026-10-09",
                "paymentMethod",
                "BANK_TRANSFER",
                "bankAccountCode",
                "MAIN-001",
                "payer",
                "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                "amount",
                yen("9098")));
    String rcNo = rc.id();
    Res tooMuchCredit =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "invoice",
                        cm.get("name").asString(),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        yen("6066"),
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(tooMuchCredit.status()).isEqualTo(422);
    Res wrongDoc =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "invoice",
                        shipped.text("invoice"),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        yen("100"),
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(wrongDoc.status()).isEqualTo(422);
    Res netted =
        post(
            AR,
            "/receipts/" + rcNo + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "invoice",
                        shipped.text("invoice"),
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        yen("15163"),
                        "appliedDate",
                        "2026-10-09"),
                    map(
                        "invoice",
                        cm.get("name").asString(),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        yen("6065"),
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(netted.status()).as(netted.body().toString()).isEqualTo(200);
    assertThat(netted.text("state")).isEqualTo("APPLIED");
    assertThat(text(netted.body().get("applications").get(1).get("appliedAmount")))
        .isEqualTo("-6065");
    assertThat(netted.text("unappliedAmount")).isEqualTo("0");
    assertThat(
            get(AR, "/openItems?filter=customer%3D%22customers/" + cust + "%22")
                .body()
                .get("openItems"))
        .isEmpty();

    // ---- 仮受金: 目的が不明な入金を記録し、判明した後に 1 回の要求で前受金へ振り替える
    String unknown =
        post(
                AR,
                "/receipts",
                map(
                    "receiptDate",
                    "2026-10-20",
                    "paymentMethod",
                    "BANK_TRANSFER",
                    "bankAccountCode",
                    "MAIN-001",
                    "payer",
                    "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                    "amount",
                    yen("5000")))
            .id();
    Map<String, Object> suspense =
        map(
            "applicationType",
            "SUSPENSE",
            "appliedAmount",
            yen("5000"),
            "appliedDate",
            "2026-10-20");
    Res held = post(AR, "/receipts/" + unknown + ":apply", map("applications", List.of(suspense)));
    assertThat(held.status()).as(held.body().toString()).isEqualTo(200);
    assertThat(held.text("state")).isEqualTo("APPLIED");
    assertThat(held.text("unappliedAmount")).isEqualTo("0");
    String suspenseId = held.body().get("applications").get(0).get("applicationId").asString();
    Res moved =
        post(
            AR,
            "/receipts/" + unknown + ":apply",
            map(
                "applications",
                List.of(
                    map(
                        "applicationType",
                        "SUSPENSE",
                        "appliedDate",
                        "2026-10-25",
                        "reversedApplicationId",
                        suspenseId),
                    map(
                        "applicationType",
                        "ON_ACCOUNT",
                        "appliedAmount",
                        yen("5000"),
                        "appliedDate",
                        "2026-10-25"))));
    assertThat(moved.status()).as(moved.body().toString()).isEqualTo(200);
    assertThat(moved.text("state")).isEqualTo("APPLIED");
    assertThat(moved.text("unappliedAmount")).isEqualTo("0");
  }

  @Test
  void closedPeriod_movesPostingDate_toNextOpenPeriod() {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "EOM_NEXT_EOM", "10000000");
    Res o =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "EDI",
                "orderDate",
                "2026-05-28",
                "lines",
                List.of(map("product", "products/" + skus.get(1), "quantity", decimal("1")))));
    action(SALES, "/salesOrders/" + o.id() + ":confirm", o.etag(), null);
    // 2026年度の第2期 = 2026年5月
    assertThat(action(FINANCE, "/fiscalPeriods/fy2026-p02:close", "\"0\"", null).status())
        .isIn(200, 409);
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + o.id(),
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                "2026-05-29",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal("1")))));
    Res shipped =
        action(
            WAREHOUSE, "/shipments/" + sh.id() + ":ship", sh.etag(), map("shipDate", "2026-05-31"));
    assertThat(shipped.text("shipDate")).isEqualTo("2026-05-31");
    assertThat(shipped.text("postingDate")).isEqualTo("2026-06-01");
  }

  @Test
  void creditHold_requiresCreditController_andSegregationOfDuties() {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "EOM_NEXT_EOM", "100000"); // 自転車 1 台の価格を大きく下回る
    Res o =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-05",
                "lines",
                List.of(map("product", "products/" + skus.get(0), "quantity", decimal("1")))));
    Res held = action(SALES, "/salesOrders/" + o.id() + ":confirm", o.etag(), null);
    assertThat(held.text("state")).isEqualTo("CREDIT_HOLD");
    assertThat(
            post(
                    WAREHOUSE,
                    "/shipments",
                    map(
                        "salesOrder",
                        "salesOrders/" + o.id(),
                        "location",
                        "locations/WH-KANTO",
                        "plannedShipDate",
                        "2026-10-06",
                        "lines",
                        List.of(map("orderLineNumber", 1, "quantity", decimal("1")))))
                .status())
        .isEqualTo(409);
    assertThat(
            action(SALES, "/salesOrders/" + o.id() + ":releaseCreditHold", held.etag(), null)
                .status())
        .as("sales lacks credit.approve")
        .isEqualTo(403);
    // 受注を作成した本人は、管理者であっても与信保留を解除できない (職務分掌)
    Res own =
        post(
            ADMIN,
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-05",
                "lines",
                List.of(map("product", "products/" + skus.get(0), "quantity", decimal("1")))));
    Res ownHeld = action(ADMIN, "/salesOrders/" + own.id() + ":confirm", own.etag(), null);
    assertThat(
            action(ADMIN, "/salesOrders/" + own.id() + ":releaseCreditHold", ownHeld.etag(), null)
                .status())
        .isEqualTo(403);
    Res released =
        action(CREDIT, "/salesOrders/" + o.id() + ":releaseCreditHold", held.etag(), null);
    assertThat(released.status()).isEqualTo(200);
    assertThat(released.text("state")).isEqualTo("CONFIRMED");
    Res cancelled =
        action(
            CREDIT,
            "/salesOrders/" + own.id() + ":cancel",
            ownHeld.etag(),
            map("reasonCode", "CREDIT_REJECTED"));
    assertThat(cancelled.text("state")).isEqualTo("CANCELLED");
  }

  private Res confirmedGelOrder(String cust, String gel, String orderDate) {
    Res o =
        post(
            SALES,
            "/salesOrders",
            map(
                "customer",
                "customers/" + cust,
                "orderChannel",
                "WEB",
                "orderDate",
                orderDate,
                "lines",
                List.of(map("product", "products/" + gel, "quantity", decimal("10")))));
    return action(SALES, "/salesOrders/" + o.id() + ":confirm", o.etag(), null);
  }

  private String ship(String salesOrderNumber, String shipDate, String quantity) {
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + salesOrderNumber,
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                shipDate,
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal(quantity)))));
    String number = sh.id();
    Res shipped =
        action(WAREHOUSE, "/shipments/" + number + ":ship", sh.etag(), map("shipDate", shipDate));
    assertThat(shipped.status()).as(shipped.body().toString()).isEqualTo(200);
    return number;
  }

  private void receiveReturn(String shipmentNumber, String date, String quantity) {
    Res ret =
        post(
            SALES,
            "/salesReturns",
            map(
                "shipment",
                "shipments/" + shipmentNumber,
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                date,
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", decimal(quantity)))));
    Res received =
        action(
            WAREHOUSE,
            "/salesReturns/" + ret.id() + ":receive",
            ret.etag(),
            map("receivedDate", date));
    assertThat(received.status()).as(received.body().toString()).isEqualTo(200);
  }

  /** 軽減税率は2027年4月1日に 8% から 1% へ下がる。税率は、受注日でも返品日でもなく出荷日で決まる。 */
  @Test
  void reducedRateChange_usesTheShipDateRate_forInvoiceCreditMemoAndExposure() {
    String sfx = suffix();
    String gel = products(sfx).get(1);
    String cust = customer(sfx, "D20_NEXT_D10", "58000");

    Res order = confirmedGelOrder(cust, gel, "2027-03-25");
    assertThat(order.text("state")).isEqualTo("CONFIRMED");
    assertThat(order.text("taxAmount")).as("estimate at the order date").isEqualTo("2246");
    String march = ship(order.id(), "2027-03-31", "5");
    String april = ship(order.id(), "2027-04-01", "5");

    // 出荷済みで未請求の 29,343.6 円 (14,040 × 1.08 + 14,040 × 1.01) と今回の 28,360 円は、限度額に収まる。
    // 4月の出荷も 8% で計算すると、限度額の 58,000 円を超える
    assertThat(confirmedGelOrder(cust, gel, "2027-04-02").text("state")).isEqualTo("CONFIRMED");

    receiveReturn(march, "2027-04-10", "2");
    receiveReturn(april, "2027-04-10", "1");

    Res run = post(BILLING, "/billingRuns", map("closingDate", "2027-04-20"));
    assertThat(run.status()).as(run.body().toString()).isEqualTo(201);
    JsonNode docs =
        get(BILLING, "/invoices?filter=customer%3D%22customers/" + cust + "%22")
            .body()
            .get("invoices");
    assertThat(docs).hasSize(2);
    for (JsonNode doc : docs) {
      boolean invoice = doc.get("invoiceType").asString().equals("INVOICE");
      assertThat(doc.get("taxSummaries").toString())
          .isEqualTo(
              invoice
                  ? taxSummary("14040", "140", "14040", "1123")
                  : taxSummary("-2808", "-28", "-5616", "-449"));
      assertThat(text(doc.get("totalDue"))).isEqualTo(invoice ? "29343" : "-8901");
    }
  }

  private static String taxSummary(
      String taxableAt1, String taxAt1, String taxableAt8, String taxAt8) {
    String yen = "{\"currencyCode\":\"JPY\",\"units\":\"%s\",\"nanos\":0}";
    String row =
        "{\"taxCategoryCode\":\"REDUCED\",\"taxRate\":{\"value\":\"%s\"},\"taxableAmount\":"
            + yen
            + ",\"taxAmount\":"
            + yen
            + "}";
    return "["
        + row.formatted("0.0100", taxableAt1, taxAt1)
        + ","
        + row.formatted("0.0800", taxableAt8, taxAt8)
        + "]";
  }

  @Test
  void periodicBilling_closesTheOrder_whenTheSameRunAlsoIssuesACreditMemo() throws Exception {
    String sfx = suffix();
    String gel = products(sfx).get(1);
    String cust = customer(sfx, "EOM_NEXT_EOM", "50000000");
    String order = confirmedGelOrder(cust, gel, "2026-10-01").id();
    receiveReturn(ship(order, "2026-10-03", "10"), "2026-10-06", "1");

    Res run = post(BILLING, "/billingRuns", map("closingDate", "2026-10-31"));

    assertThat(run.status()).as(run.body().toString()).isEqualTo(201);
    assertThat(
            get(BILLING, "/invoices?filter=customer%3D%22customers/" + cust + "%22")
                .body()
                .get("invoices"))
        .hasSize(2);
    assertThat(get(SALES, "/salesOrders/" + order).text("state")).isEqualTo("CLOSED");
    assertThat(eventTypes(run.id())).containsExactly("BillingRunCompleted");
  }

  @Test
  void exceptionalPaths_cancelShipment_rejectReturn_andIdentifyPayer() {
    String sfx = suffix();
    String gel = products(sfx).get(1);
    String cust = customer(sfx, "NET30", "50000000");
    String order = confirmedGelOrder(cust, gel, "2026-10-01").id();
    Res planned =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrder",
                "salesOrders/" + order,
                "location",
                "locations/WH-KANTO",
                "plannedShipDate",
                "2026-10-02",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", decimal("10")))));
    Res cancelled = action(WAREHOUSE, "/" + planned.text("name") + ":cancel", planned.etag(), null);
    assertThat(cancelled.text("state")).isEqualTo("CANCELLED");

    String shipment = ship(order, "2026-10-03", "10");
    Res requested =
        post(
            SALES,
            "/salesReturns",
            map(
                "shipment",
                "shipments/" + shipment,
                "reasonCode",
                "OTHER",
                "requestedDate",
                "2026-10-05",
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", decimal("1")))));
    String salesReturn = "/" + requested.text("name");
    assertThat(action(WAREHOUSE, salesReturn + ":reject", requested.etag(), null).text("state"))
        .isEqualTo("REJECTED");
    assertThat(get(ADMIN, salesReturn).text("state")).isEqualTo("REJECTED");

    Res receipt =
        post(
            AR,
            "/receipts",
            map(
                "receiptDate",
                "2026-11-02",
                "paymentMethod",
                "BANK_TRANSFER",
                "bankAccountCode",
                "MAIN-001",
                "payer",
                "ﾌﾒｲ" + sfx,
                "amount",
                yen("1000")));
    assertThat(receipt.text("state")).isEqualTo("UNIDENTIFIED");
    assertThat(receipt.body().has("customer")).isFalse();
    Res identified =
        action(
            AR,
            "/" + receipt.text("name") + ":identify",
            receipt.etag(),
            map("customer", "customers/" + cust, "registerPayerAlias", true));
    assertThat(identified.text("customer")).isEqualTo("customers/" + cust);
    assertThat(get(ADMIN, "/customers/" + cust).body().get("payerAliases")).hasSize(2);
    Map<String, Object> reversal =
        map(
            "applicationType",
            "INVOICE",
            "appliedDate",
            "2026-11-02",
            "reversedApplicationId",
            "x");
    assertThat(
            post(AR, "/" + receipt.text("name") + ":apply", map("applications", List.of(reversal)))
                .status())
        .isEqualTo(422);
  }
}
