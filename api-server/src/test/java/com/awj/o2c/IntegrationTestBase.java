package com.awj.o2c;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 実際の PostgreSQL、HTTP 通信、RS256 で署名した JWT を使用するテストの基底クラス。データベースは新しく作成し、本番用の Flyway
 * スクリプトを適用して、最小権限のロール o2c_app で接続する。JWT は本番用のセキュリティ設定で検証する (Keycloak と異なるのは、鍵の取得元だけである)。
 *
 * <p>O2C_TEST_PG が必要である (既定値は jdbc:postgresql://localhost:54329/postgres?user=postgres)。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(IntegrationTestBase.TestJwt.class)
public abstract class IntegrationTestBase {

  static final String ISSUER = "https://idp.test/realms/awj";
  static final KeyPair KEYS;
  static final String DB = "o2c_it";
  static final String ADMIN_URL =
      Optional.ofNullable(System.getenv("O2C_TEST_PG"))
          .orElse("jdbc:postgresql://localhost:54329/postgres?user=postgres");
  static final Path REPO = Path.of("..").toAbsolutePath().normalize();

  static {
    try {
      KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
      g.initialize(2048);
      KEYS = g.generateKeyPair();
      prepareDatabase();
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  static String dbUrl() {
    return ADMIN_URL.replace("/postgres?", "/" + DB + "?");
  }

  /** URL のユーザーは spring.datasource.username より優先されるため、ここで上書きする (最後の値が使用される)。 */
  static String appUrl() {
    return dbUrl() + "&user=o2c_app&password=test";
  }

  private static void prepareDatabase() throws Exception {
    try (Connection c = DriverManager.getConnection(ADMIN_URL);
        Statement s = c.createStatement()) {
      s.execute("DROP DATABASE IF EXISTS " + DB + " WITH (FORCE)");
      s.execute("CREATE DATABASE " + DB);
    }
    Flyway.configure()
        .dataSource(dbUrl(), null, null)
        .locations("filesystem:" + REPO.resolve("db/migration"))
        .load()
        .migrate();
    try (Connection c = DriverManager.getConnection(dbUrl());
        Statement s = c.createStatement()) {
      s.execute(Files.readString(REPO.resolve("db/seed/bootstrap_org.sql")));
      s.execute(
          Files.readString(REPO.resolve("db/roles/01_app_roles.sql"))
              .replace(":'app_password'", "'test'")
              .replace(":'readonly_password'", "'test'"));
    }
  }

  @DynamicPropertySource
  static void props(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", IntegrationTestBase::appUrl);
    r.add("spring.datasource.username", () -> "o2c_app");
    r.add("spring.datasource.password", () -> "test");
    r.add("spring.flyway.enabled", () -> "false");
    r.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
    r.add("management.server.port", () -> "0");
  }

  @TestConfiguration
  static class TestJwt {
    @Bean
    JwtDecoder jwtDecoder() {
      NimbusJwtDecoder d = NimbusJwtDecoder.withPublicKey((RSAPublicKey) KEYS.getPublic()).build();
      OAuth2TokenValidator<Jwt> v =
          new DelegatingOAuth2TokenValidator<>(
              JwtValidators.createDefaultWithIssuer(ISSUER),
              new JwtClaimValidator<List<String>>(
                  "aud", aud -> aud != null && aud.contains("o2c-api")));
      d.setJwtValidator(v);
      return d;
    }
  }

  // ---------------------------------------------------------- トークン

  public record Caller(
      String username, String subject, List<String> roles, List<String> scopes, String audience) {
    public Caller(String username, List<String> roles, List<String> scopes) {
      this(
          username,
          UUID.nameUUIDFromBytes(username.getBytes(StandardCharsets.UTF_8)).toString(),
          roles,
          scopes,
          "o2c-api");
    }
  }

  static final List<String> ALL_SCOPES =
      List.of(
          "customers.read",
          "customers.write",
          "products.read",
          "products.write",
          "organization.read",
          "organization.write",
          "currency-rates.read",
          "currency-rates.write",
          "finance.read",
          "orders.read",
          "orders.write",
          "orders.price_override",
          "credit.approve",
          "shipments.read",
          "shipments.write",
          "billing.read",
          "billing.run",
          "receivables.read",
          "receivables.write",
          "finance.close");

  protected static final Caller ADMIN = new Caller("it-admin", List.of("o2c.admin"), ALL_SCOPES);
  protected static final Caller SALES =
      new Caller(
          "it-sales-desk",
          List.of("sales.manager"),
          List.of(
              "customers.read",
              "customers.write",
              "products.read",
              "products.write",
              "organization.read",
              "organization.write",
              "orders.read",
              "orders.write",
              "orders.price_override",
              "shipments.read"));
  protected static final Caller CREDIT =
      new Caller(
          "it-credit-desk",
          List.of("credit.controller"),
          List.of(
              "customers.read",
              "customers.write",
              "orders.read",
              "orders.write",
              "credit.approve",
              "receivables.read"));
  protected static final Caller WAREHOUSE =
      new Caller(
          "it-warehouse",
          List.of("warehouse.operator"),
          List.of("products.read", "orders.read", "shipments.read", "shipments.write"));
  protected static final Caller BILLING =
      new Caller(
          "it-billing",
          List.of("billing.clerk"),
          List.of("orders.read", "billing.read", "billing.run"));
  protected static final Caller AR =
      new Caller(
          "it-ar",
          List.of("ar.clerk"),
          List.of("customers.read", "billing.read", "receivables.read", "receivables.write"));
  protected static final Caller FINANCE =
      new Caller(
          "it-finance",
          List.of("finance.controller"),
          List.of(
              "currency-rates.read",
              "currency-rates.write",
              "finance.read",
              "finance.close",
              "receivables.read",
              "receivables.write",
              "billing.read"));

  @SuppressWarnings("JavaUtilDate") // JWT ライブラリが java.util.Date を引数に取る
  protected static String token(Caller c) {
    try {
      JWTClaimsSet claims =
          new JWTClaimsSet.Builder()
              .issuer(ISSUER)
              .subject(c.subject())
              .audience(c.audience())
              .claim("preferred_username", c.username())
              .claim("scope", String.join(" ", c.scopes()))
              .claim("realm_access", Map.of("roles", c.roles()))
              .issueTime(new Date())
              .expirationTime(Date.from(Instant.now().plusSeconds(300)))
              .build();
      SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
      jwt.sign(new RSASSASigner((RSAPrivateKey) KEYS.getPrivate()));
      return jwt.serialize();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  // -------------------------------------------------------------- HTTP

  @LocalServerPort int port;

  protected static final JsonMapper JSON = JsonMapper.builder().build();
  private static final HttpClient HTTP = HttpClient.newHttpClient();

  public record Res(int status, JsonNode body, Map<String, List<String>> headers) {
    public String header(String name) {
      return headers.entrySet().stream()
          .filter(e -> e.getKey().equalsIgnoreCase(name))
          .map(e -> e.getValue().getFirst())
          .findFirst()
          .orElse(null);
    }

    public String etag() {
      return header("ETag");
    }

    public String text(String field) {
      return IntegrationTestBase.text(body.get(field));
    }

    /** 応答のリソース名の ID。 */
    public String id() {
      return text("name").substring(text("name").lastIndexOf('/') + 1);
    }
  }

  protected Res call(
      Caller caller, String method, String path, Object body, Map<String, String> headers) {
    try {
      HttpRequest.Builder b =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
      if (caller != null) b.header("Authorization", "Bearer " + token(caller));
      String ct = method.equals("PATCH") ? "application/merge-patch+json" : "application/json";
      b.header("Content-Type", ct).header("Accept", "application/json");
      headers.forEach(b::header);
      String payload = body == null ? "" : JSON.writeValueAsString(body);
      b.method(
          method,
          body == null
              ? HttpRequest.BodyPublishers.noBody()
              : HttpRequest.BodyPublishers.ofString(payload));
      HttpResponse<String> r = HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
      JsonNode node =
          r.body() == null || r.body().isBlank() ? JSON.nullNode() : JSON.readTree(r.body());
      Res res = new Res(r.statusCode(), node, r.headers().map());
      ContractRecorder.record(method, path, res);
      return res;
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  protected Res get(Caller c, String path) {
    return call(c, "GET", path, null, Map.of());
  }

  protected Res post(Caller c, String path, Object body) {
    return call(c, "POST", path, body, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
  }

  protected Res action(Caller c, String path, String etag, Object body) {
    return call(c, "POST", path, body, Map.of("If-Match", etag));
  }

  protected Res patch(Caller c, String path, String etag, Object body) {
    return call(c, "PATCH", path, body, Map.of("If-Match", etag));
  }

  /** 請求先と出荷先を兼ねる、日本の住所 1 件。 */
  protected static List<Map<String, Object>> addresses(
      String accountNumber, String stateProvinceCode) {
    return List.of(
        map(
            "addressCode",
            accountNumber + "-HQ",
            "addressTypes",
            List.of("BILLING", "SHIPPING"),
            "addressee",
            "本店",
            "stateProvince",
            "stateProvinces/JP-" + stateProvinceCode,
            "city",
            "架空市",
            "addressLine1",
            "架空町1-1"));
  }

  protected static Map<String, Object> money(String currencyCode, String amount) {
    BigDecimal value = new BigDecimal(amount);
    return map(
        "currencyCode",
        currencyCode,
        "units",
        value.toBigInteger().toString(),
        "nanos",
        value.remainder(BigDecimal.ONE).movePointRight(9).intValueExact());
  }

  protected static Map<String, Object> yen(String amount) {
    return money("JPY", amount);
  }

  protected static Map<String, Object> decimal(String value) {
    return map("value", value);
  }

  /** 値の文字列。Money と Decimal は、末尾の 0 を除いた数値にする。 */
  protected static String text(JsonNode node) {
    if (node.has("units")) {
      return plain(
          new BigDecimal(node.get("units").asString())
              .add(BigDecimal.valueOf(node.get("nanos").asLong(), 9)));
    }
    return node.has("value")
        ? plain(new BigDecimal(node.get("value").asString()))
        : node.asString();
  }

  private static String plain(BigDecimal value) {
    return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
  }

  protected static Map<String, Object> map(Object... kv) {
    Map<String, Object> m = new LinkedHashMap<>();
    for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
    return m;
  }
}
