package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SecurityIT extends IntegrationTestBase {

  @Test
  void unauthenticated_andForeignAudience_areRejected() {
    assertThat(get(null, "/customers").status()).isEqualTo(401);
    Caller wrongAud = new Caller("x", "sub-x", List.of("o2c.admin"), ALL_SCOPES, "some-other-api");
    assertThat(get(wrongAud, "/customers").status()).isEqualTo(401);
    Res tampered =
        call(
            null,
            "GET",
            "/customers",
            null,
            Map.of(
                "Authorization",
                "Bearer " + token(ADMIN).substring(0, token(ADMIN).length() - 4) + "AAAA"));
    assertThat(tampered.status()).isEqualTo(401);
  }

  @Test
  void scopeAndRole_areBothRequired() {
    Caller roleWithoutScope =
        new Caller("no-scope", List.of("o2c.admin"), List.of("products.read"));
    assertThat(post(roleWithoutScope, "/products", Map.of()).status()).isEqualTo(403);
    Caller scopeWithoutRole = new Caller("no-role", List.of("auditor"), ALL_SCOPES);
    Res r = post(scopeWithoutRole, "/billing-runs", map("closingDate", "2026-10-20"));
    assertThat(r.status()).isEqualTo(403);
    assertThat(r.header("Content-Type")).contains("application/problem+json");
    // auditor may read everything
    assertThat(
            get(new Caller("auditor", List.of("auditor"), List.of("orders.read")), "/sales-orders")
                .status())
        .isEqualTo(200);
  }

  @Test
  void fieldLevelAuthorization_onCustomerCredit() {
    Res c =
        post(
            SALES,
            "/customers",
            map(
                "accountNumber",
                "SEC-C-1",
                "name",
                "与信テスト",
                "customerSegment",
                "CORPORATE",
                "territoryCode",
                "JP-WEST",
                "priceListCode",
                "PL-JP-CORP",
                "paymentTermCode",
                "EOM_NEXT_EOM",
                "currencyCode",
                "JPY",
                "creditLimitJpy",
                "1000000",
                "addresses",
                addresses("SEC-C-1", "27")));
    assertThat(c.status()).as("sales may not set a credit limit").isEqualTo(403);
  }

  @Test
  void salesRep_onlySeesOwnTerritory() throws Exception {
    // employee E0102 (JP-EAST) is linked to this IdP subject
    Caller rep =
        new Caller(
            "rep-e0102",
            "subject-e0102",
            List.of("sales.rep"),
            List.of("customers.read", "orders.read", "orders.write"),
            "o2c-api");
    try (Connection db = DriverManager.getConnection(dbUrl())) {
      db.createStatement()
          .execute(
              "UPDATE human_resources.employee SET login_id = 'subject-e0102' WHERE employee_number = 'E0102'");
    }
    for (String[] c :
        new String[][] {{"SEC-EAST", "JP-EAST", "13"}, {"SEC-WEST", "JP-WEST", "27"}}) {
      Res r =
          post(
              SALES,
              "/customers",
              map(
                  "accountNumber",
                  c[0],
                  "name",
                  c[0],
                  "customerSegment",
                  "SPECIALTY_DEALER",
                  "territoryCode",
                  c[1],
                  "priceListCode",
                  "PL-JP-DEALER",
                  "paymentTermCode",
                  "EOM_NEXT_EOM",
                  "currencyCode",
                  "JPY",
                  "addresses",
                  addresses(c[0], c[2])));
      assertThat(r.status()).isEqualTo(201);
    }
    assertThat(get(rep, "/customers/SEC-EAST").status()).isEqualTo(200);
    assertThat(get(rep, "/customers/SEC-WEST").status()).as("hidden, not forbidden").isEqualTo(404);
    var codes =
        get(rep, "/customers?limit=1000")
            .body()
            .get("items")
            .valueStream()
            .map(n -> n.get("territoryCode").asString())
            .distinct()
            .toList();
    assertThat(codes).containsOnly("JP-EAST");
    Res order =
        post(
            rep,
            "/sales-orders",
            map(
                "accountNumber",
                "SEC-WEST",
                "orderChannel",
                "SALES_REP",
                "orderDate",
                "2026-10-01",
                "lines",
                List.of(map("productNumber", "X", "quantity", "1"))));
    assertThat(order.status()).isEqualTo(404);
  }

  @Test
  void api_connectsAsLeastPrivilegeRole(
      @org.springframework.beans.factory.annotation.Autowired javax.sql.DataSource ds)
      throws Exception {
    try (Connection db = ds.getConnection()) {
      assertThat(db.getMetaData().getUserName()).isEqualTo("o2c_app");
    }
  }

  @Test
  void appRole_cannotRewriteHistory() throws Exception {
    try (Connection db = DriverManager.getConnection(appUrl())) {
      var ex =
          org.junit.jupiter.api.Assertions.assertThrows(
              java.sql.SQLException.class,
              () -> db.createStatement().execute("DELETE FROM sales.sales_order_status_history"));
      assertThat(ex.getSQLState()).isEqualTo("42501"); // insufficient_privilege
      ex =
          org.junit.jupiter.api.Assertions.assertThrows(
              java.sql.SQLException.class,
              () -> db.createStatement().execute("DROP TABLE billing.invoice_header CASCADE"));
      assertThat(ex.getSQLState()).isEqualTo("42501");
    }
  }
}
