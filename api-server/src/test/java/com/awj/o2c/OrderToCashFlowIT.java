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
                    "/products",
                    map(
                        "productNumber",
                        bike,
                        "name",
                        "ロード 150",
                        "nameEn",
                        "Road-150",
                        "subcategoryCode",
                        "ROAD_BIKES",
                        "productLine",
                        "R",
                        "class",
                        "H",
                        "productModel",
                        map(
                            "productModelCode",
                            "IT-M-" + sfx,
                            "name",
                            "ロード 150",
                            "nameEn",
                            "Road-150"),
                        "unitMeasureCode",
                        "EA",
                        "taxCategoryCode",
                        "STANDARD",
                        "listPrice",
                        "398000",
                        "standardCost",
                        "215000",
                        "sellStartDate",
                        "2024-04-01"))
                .status())
        .isEqualTo(201);
    assertThat(
            post(
                    ADMIN,
                    "/products",
                    map(
                        "productNumber",
                        gel,
                        "name",
                        "エナジージェル",
                        "nameEn",
                        "Energy Gel",
                        "subcategoryCode",
                        "ENERGY_GELS",
                        "unitMeasureCode",
                        "BOX",
                        "taxCategoryCode",
                        "REDUCED",
                        "listPrice",
                        "4320",
                        "standardCost",
                        "2100",
                        "sellStartDate",
                        "2024-04-01"))
                .status())
        .isEqualTo(201);
    Res prices =
        post(
            SALES,
            "/price-lists/PL-JP-DEALER/prices",
            map(
                "startDate",
                "2026-04-01",
                "items",
                List.of(
                    map("productNumber", bike, "unitPrice", "258700"),
                    map("productNumber", gel, "unitPrice", "2808"))));
    assertThat(prices.status()).isEqualTo(201);
    return List.of(bike, gel);
  }

  String customer(String sfx, String term, String creditLimit) {
    String code = "IT-C-" + sfx;
    Res c =
        post(
            SALES,
            "/customers",
            map(
                "accountNumber",
                code,
                "name",
                "株式会社テスト輪業" + sfx,
                "customerSegment",
                "SPECIALTY_DEALER",
                "territoryCode",
                "JP-EAST",
                "salesPersonNumber",
                "E0101",
                "priceListCode",
                "PL-JP-DEALER",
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
                        "Purchasing Manager",
                        "lastName",
                        "架空",
                        "firstName",
                        "花子",
                        "emailAddress",
                        "buyer@example.com",
                        "phoneNumber",
                        "03-0000-0000")),
                "addresses",
                addresses(code, "13")));
    assertThat(c.status()).as(c.body().toString()).isEqualTo(201);
    assertThat(c.text("creditLimitJpy")).isEqualTo("0");
    Res limit = patch(CREDIT, "/customers/" + code, c.etag(), map("creditLimitJpy", creditLimit));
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
            "accountNumber",
            cust,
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
                map("productNumber", skus.get(0), "quantity", "2"),
                map("productNumber", skus.get(1), "quantity", "10")));
    String key = UUID.randomUUID().toString();
    Res created = call(SALES, "POST", "/sales-orders", order, Map.of("Idempotency-Key", key));
    assertThat(created.status()).as(created.body().toString()).isEqualTo(201);
    String so = created.text("salesOrderNumber");
    assertThat(created.text("status")).isEqualTo("DRAFT");
    assertThat(created.text("subTotal")).isEqualTo("545480.00");
    assertThat(created.text("taxAmt")).isEqualTo("53986.00"); // 51740 + floor(2246.4)

    Res replay = call(SALES, "POST", "/sales-orders", order, Map.of("Idempotency-Key", key));
    assertThat(replay.status()).isEqualTo(201);
    assertThat(replay.header("Idempotent-Replayed")).isEqualTo("true");
    assertThat(replay.text("salesOrderNumber")).isEqualTo(so);

    Res reused =
        call(
            SALES,
            "POST",
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-01",
                "lines",
                List.of(map("productNumber", skus.get(0), "quantity", "1"))),
            Map.of("Idempotency-Key", key));
    assertThat(reused.status()).isEqualTo(422);

    Res duplicatePo = post(SALES, "/sales-orders", order);
    assertThat(duplicatePo.status()).as("same customer PO twice").isEqualTo(409);

    // ---- 楽観ロック
    assertThat(call(SALES, "POST", "/sales-orders/" + so + ":confirm", null, Map.of()).status())
        .isEqualTo(428);
    assertThat(action(SALES, "/sales-orders/" + so + ":confirm", "\"99\"", null).status())
        .isEqualTo(412);
    Res confirmed = action(SALES, "/sales-orders/" + so + ":confirm", created.etag(), null);
    assertThat(confirmed.text("status")).isEqualTo("CONFIRMED");

    // ---- 分納と、受注数量を超える出荷の拒否
    Res over =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                so,
                "locationCode",
                "WH-KANTO",
                "plannedShipDate",
                "2026-10-03",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", "3"))));
    assertThat(over.status()).isEqualTo(422);
    Res sh1 =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                so,
                "locationCode",
                "WH-KANTO",
                "plannedShipDate",
                "2026-10-03",
                "lines",
                List.of(
                    map("orderLineNumber", 1, "quantity", "1"),
                    map("orderLineNumber", 2, "quantity", "10"))));
    assertThat(sh1.status()).as(sh1.body().toString()).isEqualTo(201);
    Res shipped1 =
        action(
            WAREHOUSE,
            "/shipments/" + sh1.text("shipmentNumber") + ":ship",
            sh1.etag(),
            map(
                "shipDate",
                "2026-10-03",
                "shippedAt",
                "2026-10-03T06:30:00Z",
                "shipMethodCode",
                "CARRIER_A"));
    assertThat(shipped1.status()).as(shipped1.body().toString()).isEqualTo(200);
    assertThat(get(SALES, "/sales-orders/" + so).text("status")).isEqualTo("PARTIALLY_SHIPPED");

    Res sh2 =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                so,
                "locationCode",
                "WH-KANTO",
                "plannedShipDate",
                "2026-10-08",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", "1"))));
    Res shipped2 =
        action(
            WAREHOUSE,
            "/shipments/" + sh2.text("shipmentNumber") + ":ship",
            sh2.etag(),
            map("shipDate", "2026-10-08"));
    assertThat(shipped2.status()).isEqualTo(200);
    Res delivered =
        action(
            WAREHOUSE,
            "/shipments/" + sh2.text("shipmentNumber") + ":deliver",
            shipped2.etag(),
            map());
    assertThat(delivered.text("status")).isEqualTo("DELIVERED");
    assertThat(get(SALES, "/sales-orders/" + so).text("status")).isEqualTo("SHIPPED");

    // ---- 締め請求 (月末)
    Res run = post(BILLING, "/billing-runs", map("closingDate", "2026-10-31"));
    assertThat(run.status()).as(run.body().toString()).isEqualTo(202);
    assertThat(run.text("status")).isEqualTo("COMPLETED");
    JsonNode invoices = get(BILLING, "/invoices?accountNumber=" + cust).body().get("items");
    assertThat(invoices).hasSize(1);
    JsonNode inv = invoices.get(0);
    assertThat(inv.get("invoiceType").asString()).isEqualTo("INVOICE");
    assertThat(inv.get("billingPeriodEnd").asString()).isEqualTo("2026-10-31");
    assertThat(inv.get("dueDate").asString()).isEqualTo("2026-11-30");
    assertThat(inv.get("totalDue").asString()).isEqualTo("599466.00");
    assertThat(inv.get("taxSummary")).hasSize(2);
    assertThat(inv.get("lines")).hasSize(3);
    assertThat(inv.get("issuerRegistrationNumber").asString()).startsWith("T");
    assertThat(get(SALES, "/sales-orders/" + so).text("status")).isEqualTo("CLOSED");
    String invoiceNumber = inv.get("invoiceNumber").asString();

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
                "payerName",
                "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                "currencyCode",
                "JPY",
                "amount",
                "598806"));
    assertThat(rc.status()).as(rc.body().toString()).isEqualTo(201);
    assertThat(rc.text("status")).isEqualTo("UNAPPLIED");
    assertThat(rc.text("accountNumber")).isEqualTo(cust);
    String rcNo = rc.text("receiptNumber");

    Res overApply =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "invoiceNumber",
                        invoiceNumber,
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        "700000",
                        "appliedDate",
                        "2026-11-30"))));
    assertThat(overApply.status()).isEqualTo(422);

    Res applied =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "invoiceNumber",
                        invoiceNumber,
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        "598806",
                        "appliedDate",
                        "2026-11-30"),
                    map(
                        "invoiceNumber",
                        invoiceNumber,
                        "applicationType",
                        "BANK_FEE",
                        "appliedAmount",
                        "660",
                        "appliedDate",
                        "2026-11-30"))));
    assertThat(applied.status()).as(applied.body().toString()).isEqualTo(201);
    assertThat(applied.text("status")).isEqualTo("APPLIED");
    assertThat(get(AR, "/receivables/open-items?accountNumber=" + cust).body().get("items"))
        .isEmpty();

    // ---- 追加だけによる訂正: 振込手数料の消込を取り消す
    long feeId = applied.body().get("applications").get(1).get("applicationId").asLong();
    Res reversed =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "applicationType",
                        "BANK_FEE",
                        "appliedDate",
                        "2026-12-01",
                        "reversesApplicationId",
                        feeId))));
    assertThat(reversed.status()).as(reversed.body().toString()).isEqualTo(201);
    JsonNode open =
        get(AR, "/receivables/open-items?accountNumber=" + cust + "&asOf=2026-12-31")
            .body()
            .get("items");
    assertThat(open).hasSize(1);
    assertThat(open.get(0).get("openAmount").asString()).isEqualTo("660.00");
    assertThat(open.get(0).get("daysPastDue").asInt()).isEqualTo(31);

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
              "/sales-orders",
              map(
                  "accountNumber",
                  cust,
                  "orderChannel",
                  "WEB",
                  "orderDate",
                  month + "-10",
                  "lines",
                  List.of(map("productNumber", sku, "quantity", "5"))));
      assertThat(o.status()).as(o.body().toString()).isEqualTo(201);
      String number = o.text("salesOrderNumber");
      action(SALES, "/sales-orders/" + number + ":confirm", o.etag(), null);
      Res sh =
          post(
              WAREHOUSE,
              "/shipments",
              map(
                  "salesOrderNumber",
                  number,
                  "locationCode",
                  "WH-KANTO",
                  "plannedShipDate",
                  month + "-11",
                  "lines",
                  List.of(map("orderLineNumber", 1, "quantity", "5"))));
      Res shipped =
          action(
              WAREHOUSE,
              "/shipments/" + sh.text("shipmentNumber") + ":ship",
              sh.etag(),
              map("shipDate", month + "-11"));
      assertThat(shipped.status()).as(shipped.body().toString()).isEqualTo(200);
      String closingDate = java.time.YearMonth.parse(month).atEndOfMonth().toString();
      Res run = post(BILLING, "/billing-runs", map("closingDate", closingDate));
      assertThat(run.status()).as(run.body().toString()).isEqualTo(202);
    }
    JsonNode invoices = get(BILLING, "/invoices?accountNumber=" + cust).body().get("items");
    assertThat(invoices).hasSize(2);
    JsonNode second = invoices.get(1);
    assertThat(second.get("billingPeriodStart").asString()).isEqualTo("2027-02-01");
    assertThat(second.get("previousBilledAmount").asString()).isEqualTo("15163.00");
    assertThat(second.get("receivedAmount").asString()).isEqualTo("0.00");
    assertThat(second.get("carriedForwardAmount").asString()).isEqualTo("15163.00");
  }

  @Test
  void perShipmentCustomer_isInvoicedAtShipment_andReturnCreatesCreditMemo() {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "NET30", "10000000");
    Res o =
        post(
            SALES,
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "SALES_REP",
                "orderDate",
                "2026-09-10",
                "lines",
                List.of(map("productNumber", skus.get(1), "quantity", "5"))));
    action(SALES, "/sales-orders/" + o.text("salesOrderNumber") + ":confirm", o.etag(), null);
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                o.text("salesOrderNumber"),
                "locationCode",
                "WH-KANSAI",
                "plannedShipDate",
                "2026-09-11",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", "5"))));
    Res shipped =
        action(
            WAREHOUSE,
            "/shipments/" + sh.text("shipmentNumber") + ":ship",
            sh.etag(),
            map("shipDate", "2026-09-11"));
    assertThat(shipped.text("invoiceNumber")).startsWith("INV-202609-");
    assertThat(get(SALES, "/sales-orders/" + o.text("salesOrderNumber")).text("status"))
        .isEqualTo("CLOSED");
    JsonNode inv = get(BILLING, "/invoices/" + shipped.text("invoiceNumber")).body();
    assertThat(inv.get("dueDate").asString()).isEqualTo("2026-10-11");
    assertThat(inv.get("totalDue").asString()).isEqualTo("15163.00"); // 14040 + floor(1123.2)

    Res overReturn =
        post(
            SALES,
            "/sales-returns",
            map(
                "shipmentNumber",
                sh.text("shipmentNumber"),
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                "2026-09-15",
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", "6"))));
    assertThat(overReturn.status()).isEqualTo(422);
    Res ret =
        post(
            SALES,
            "/sales-returns",
            map(
                "shipmentNumber",
                sh.text("shipmentNumber"),
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                "2026-09-15",
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", "2"))));
    assertThat(ret.status()).as(ret.body().toString()).isEqualTo(201);
    Res received =
        action(
            WAREHOUSE,
            "/sales-returns/" + ret.text("returnNumber") + ":receive",
            ret.etag(),
            map("receivedDate", "2026-09-18", "disposition", "SCRAP"));
    assertThat(received.status()).as(received.body().toString()).isEqualTo(200);
    assertThat(received.text("status")).isEqualTo("CLOSED");
    JsonNode cm = get(BILLING, "/invoices/" + received.text("creditMemoNumber")).body();
    assertThat(cm.get("invoiceType").asString()).isEqualTo("CREDIT_MEMO");
    assertThat(cm.get("totalDue").asString()).isEqualTo("-6065.00"); // -5616 + trunc(-449.28)
    assertThat(cm.get("originalInvoiceNumber").asString()).isEqualTo(shipped.text("invoiceNumber"));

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
                "payerName",
                "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                "currencyCode",
                "JPY",
                "amount",
                "9098"));
    String rcNo = rc.text("receiptNumber");
    Res tooMuchCredit =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "invoiceNumber",
                        cm.get("invoiceNumber").asString(),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        "6066",
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(tooMuchCredit.status()).isEqualTo(422);
    Res wrongDoc =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "invoiceNumber",
                        shipped.text("invoiceNumber"),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        "100",
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(wrongDoc.status()).isEqualTo(422);
    Res netted =
        post(
            AR,
            "/receipts/" + rcNo + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "invoiceNumber",
                        shipped.text("invoiceNumber"),
                        "applicationType",
                        "INVOICE",
                        "appliedAmount",
                        "15163",
                        "appliedDate",
                        "2026-10-09"),
                    map(
                        "invoiceNumber",
                        cm.get("invoiceNumber").asString(),
                        "applicationType",
                        "CREDIT_MEMO",
                        "appliedAmount",
                        "6065",
                        "appliedDate",
                        "2026-10-09"))));
    assertThat(netted.status()).as(netted.body().toString()).isEqualTo(201);
    assertThat(netted.text("status")).isEqualTo("APPLIED");
    assertThat(netted.body().get("applications").get(1).get("appliedAmount").asString())
        .isEqualTo("-6065.00");
    assertThat(netted.text("unappliedAmount")).isEqualTo("0.00");
    assertThat(get(AR, "/receivables/open-items?accountNumber=" + cust).body().get("items"))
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
                    "payerName",
                    "ｶ) ﾃｽﾄﾘﾝｷﾞﾖｳ" + sfx,
                    "currencyCode",
                    "JPY",
                    "amount",
                    "5000"))
            .text("receiptNumber");
    Map<String, Object> suspense =
        map("applicationType", "SUSPENSE", "appliedAmount", "5000", "appliedDate", "2026-10-20");
    Res held =
        post(AR, "/receipts/" + unknown + "/applications", map("applications", List.of(suspense)));
    assertThat(held.status()).as(held.body().toString()).isEqualTo(201);
    assertThat(held.text("status")).isEqualTo("APPLIED");
    assertThat(held.text("unappliedAmount")).isEqualTo("0.00");
    long suspenseId = held.body().get("applications").get(0).get("applicationId").asLong();
    Res moved =
        post(
            AR,
            "/receipts/" + unknown + "/applications",
            map(
                "applications",
                List.of(
                    map(
                        "applicationType",
                        "SUSPENSE",
                        "appliedDate",
                        "2026-10-25",
                        "reversesApplicationId",
                        suspenseId),
                    map(
                        "applicationType",
                        "ON_ACCOUNT",
                        "appliedAmount",
                        "5000",
                        "appliedDate",
                        "2026-10-25"))));
    assertThat(moved.status()).as(moved.body().toString()).isEqualTo(201);
    assertThat(moved.text("status")).isEqualTo("APPLIED");
    assertThat(moved.text("unappliedAmount")).isEqualTo("0.00");
  }

  @Test
  void closedPeriod_movesPostingDate_toNextOpenPeriod() {
    String sfx = suffix();
    List<String> skus = products(sfx);
    String cust = customer(sfx, "EOM_NEXT_EOM", "10000000");
    Res o =
        post(
            SALES,
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "EDI",
                "orderDate",
                "2026-05-28",
                "lines",
                List.of(map("productNumber", skus.get(1), "quantity", "1"))));
    action(SALES, "/sales-orders/" + o.text("salesOrderNumber") + ":confirm", o.etag(), null);
    // 2026年度の第2期 = 2026年5月
    assertThat(action(FINANCE, "/fiscal-periods/2026/2:close", "\"0\"", null).status())
        .isIn(204, 409);
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                o.text("salesOrderNumber"),
                "locationCode",
                "WH-KANTO",
                "plannedShipDate",
                "2026-05-29",
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", "1"))));
    Res shipped =
        action(
            WAREHOUSE,
            "/shipments/" + sh.text("shipmentNumber") + ":ship",
            sh.etag(),
            map("shipDate", "2026-05-31"));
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
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-05",
                "lines",
                List.of(map("productNumber", skus.get(0), "quantity", "1"))));
    Res held =
        action(SALES, "/sales-orders/" + o.text("salesOrderNumber") + ":confirm", o.etag(), null);
    assertThat(held.text("status")).isEqualTo("CREDIT_HOLD");
    assertThat(
            post(
                    WAREHOUSE,
                    "/shipments",
                    map(
                        "salesOrderNumber",
                        o.text("salesOrderNumber"),
                        "locationCode",
                        "WH-KANTO",
                        "plannedShipDate",
                        "2026-10-06",
                        "lines",
                        List.of(map("orderLineNumber", 1, "quantity", "1"))))
                .status())
        .isEqualTo(409);
    assertThat(
            action(
                    SALES,
                    "/sales-orders/" + o.text("salesOrderNumber") + ":release-credit-hold",
                    held.etag(),
                    null)
                .status())
        .as("sales lacks credit.approve")
        .isEqualTo(403);
    // 受注を作成した本人は、管理者であっても与信保留を解除できない (職務分掌)
    Res own =
        post(
            ADMIN,
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "WEB",
                "orderDate",
                "2026-10-05",
                "lines",
                List.of(map("productNumber", skus.get(0), "quantity", "1"))));
    Res ownHeld =
        action(
            ADMIN, "/sales-orders/" + own.text("salesOrderNumber") + ":confirm", own.etag(), null);
    assertThat(
            action(
                    ADMIN,
                    "/sales-orders/" + own.text("salesOrderNumber") + ":release-credit-hold",
                    ownHeld.etag(),
                    null)
                .status())
        .isEqualTo(403);
    Res released =
        action(
            CREDIT,
            "/sales-orders/" + o.text("salesOrderNumber") + ":release-credit-hold",
            held.etag(),
            null);
    assertThat(released.status()).isEqualTo(200);
    assertThat(released.text("status")).isEqualTo("CONFIRMED");
    Res cancelled =
        action(
            CREDIT,
            "/sales-orders/" + own.text("salesOrderNumber") + ":cancel",
            ownHeld.etag(),
            map("reasonCode", "CREDIT_REJECTED"));
    assertThat(cancelled.text("status")).isEqualTo("CANCELLED");
  }

  private Res confirmedGelOrder(String cust, String gel, String orderDate) {
    Res o =
        post(
            SALES,
            "/sales-orders",
            map(
                "accountNumber",
                cust,
                "orderChannel",
                "WEB",
                "orderDate",
                orderDate,
                "lines",
                List.of(map("productNumber", gel, "quantity", "10"))));
    return action(
        SALES, "/sales-orders/" + o.text("salesOrderNumber") + ":confirm", o.etag(), null);
  }

  private String ship(String salesOrderNumber, String shipDate, String quantity) {
    Res sh =
        post(
            WAREHOUSE,
            "/shipments",
            map(
                "salesOrderNumber",
                salesOrderNumber,
                "locationCode",
                "WH-KANTO",
                "plannedShipDate",
                shipDate,
                "lines",
                List.of(map("orderLineNumber", 1, "quantity", quantity))));
    String number = sh.text("shipmentNumber");
    Res shipped =
        action(WAREHOUSE, "/shipments/" + number + ":ship", sh.etag(), map("shipDate", shipDate));
    assertThat(shipped.status()).as(shipped.body().toString()).isEqualTo(200);
    return number;
  }

  private void receiveReturn(String shipmentNumber, String date, String quantity) {
    Res ret =
        post(
            SALES,
            "/sales-returns",
            map(
                "shipmentNumber",
                shipmentNumber,
                "reasonCode",
                "DEFECTIVE",
                "requestedDate",
                date,
                "lines",
                List.of(map("shipmentLineNumber", 1, "quantity", quantity))));
    Res received =
        action(
            WAREHOUSE,
            "/sales-returns/" + ret.text("returnNumber") + ":receive",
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
    assertThat(order.text("status")).isEqualTo("CONFIRMED");
    assertThat(order.text("taxAmt")).as("estimate at the order date").isEqualTo("2246.00");
    String march = ship(order.text("salesOrderNumber"), "2027-03-31", "5");
    String april = ship(order.text("salesOrderNumber"), "2027-04-01", "5");

    // 出荷済みで未請求の 29,343.6 円 (14,040 × 1.08 + 14,040 × 1.01) と今回の 28,360 円は、限度額に収まる。
    // 4月の出荷も 8% で計算すると、限度額の 58,000 円を超える
    assertThat(confirmedGelOrder(cust, gel, "2027-04-02").text("status")).isEqualTo("CONFIRMED");

    receiveReturn(march, "2027-04-10", "2");
    receiveReturn(april, "2027-04-10", "1");

    Res run = post(BILLING, "/billing-runs", map("closingDate", "2027-04-20"));
    assertThat(run.status()).as(run.body().toString()).isEqualTo(202);
    JsonNode docs = get(BILLING, "/invoices?accountNumber=" + cust).body().get("items");
    assertThat(docs).hasSize(2);
    for (JsonNode doc : docs) {
      boolean invoice = doc.get("invoiceType").asString().equals("INVOICE");
      assertThat(doc.get("taxSummary").toString())
          .isEqualTo(
              invoice
                  ? taxSummary("14040.00", "140.00", "14040.00", "1123.00")
                  : taxSummary("-2808.00", "-28.00", "-5616.00", "-449.00"));
      assertThat(doc.get("totalDue").asString()).isEqualTo(invoice ? "29343.00" : "-8901.00");
    }
  }

  private static String taxSummary(
      String taxableAt1, String taxAt1, String taxableAt8, String taxAt8) {
    String row =
        "{\"taxCategoryCode\":\"REDUCED\",\"taxRate\":\"%s\",\"taxableAmount\":\"%s\",\"taxAmt\":\"%s\"}";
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
    String order = confirmedGelOrder(cust, gel, "2026-10-01").text("salesOrderNumber");
    receiveReturn(ship(order, "2026-10-03", "10"), "2026-10-06", "1");

    Res run = post(BILLING, "/billing-runs", map("closingDate", "2026-10-31"));

    assertThat(run.status()).as(run.body().toString()).isEqualTo(202);
    assertThat(get(BILLING, "/invoices?accountNumber=" + cust).body().get("items")).hasSize(2);
    assertThat(get(SALES, "/sales-orders/" + order).text("status")).isEqualTo("CLOSED");
    assertThat(eventTypes(run.text("runNumber"))).containsExactly("BillingRunCompleted");
  }
}
