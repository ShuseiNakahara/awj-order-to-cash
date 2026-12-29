package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * OpenAPI 文書を契約として、次の 2 点を検証する。
 *
 * <ol>
 *   <li>api/openapi.yaml のすべての操作が実装され、それ以外の操作は公開されていない。
 *   <li>統合テストで記録したすべてのレスポンスが、契約で操作とステータスごとに宣言したスキーマに適合する。
 * </ol>
 *
 * <p>最後に実行する。クラス名の順序は保証されないため、検証の対象ができるように短い取引も自ら実行する。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.junit.jupiter.api.Order(Integer.MAX_VALUE)
class ContractIT extends IntegrationTestBase {

  static final YAMLMapper YAML = new YAMLMapper();
  static final JsonNode SPEC = YAML.readTree(REPO.resolve("api/openapi.yaml").toFile());

  @Autowired RequestMappingHandlerMapping mapping;

  static String normalize(String path) {
    return path.replaceAll("\\{[^}]+}", "{}");
  }

  @Test
  @Order(1)
  void everyOperationIsImplemented_andNothingElse() {
    Set<String> spec = new TreeSet<>();
    SPEC.get("paths")
        .properties()
        .forEach(p ->
            p.getValue()
                .properties()
                .forEach(m -> {
                  if (Set.of("get", "post", "put", "patch", "delete").contains(m.getKey())) {
                    spec.add(m.getKey().toUpperCase(Locale.ROOT) + " " + normalize(p.getKey()));
                  }
                }));
    Set<String> impl = new TreeSet<>();
    mapping
        .getHandlerMethods()
        .forEach((info, handler) -> {
          if (!handler.getBeanType().getPackageName().startsWith("com.awj.o2c")) return;
          for (String path : info.getPatternValues()) {
            for (var m : info.getMethodsCondition().getMethods())
              impl.add(m.name() + " " + normalize(path));
          }
        });
    assertThat(impl).as("implemented but not in contract").isSubsetOf(spec);
    assertThat(spec).as("in contract but not implemented").isSubsetOf(impl);
  }

  @Test
  @Order(2)
  void recordedResponses_matchTheContract() throws Exception {
    // このクラスが最初に実行される場合にも、通信の記録を用意する
    get(ADMIN, "/salesTerritories");
    get(ADMIN, "/employees");
    get(ADMIN, "/locations");
    get(ADMIN, "/fiscalPeriods?filter=fiscalYear%3D2026");
    get(ADMIN, "/currencyRates");
    get(ADMIN, "/customers");
    get(ADMIN, "/products");
    get(ADMIN, "/specialOffers");
    get(ADMIN, "/shipMethods");
    get(ADMIN, "/stateProvinces");
    get(ADMIN, "/salesOrders");
    get(ADMIN, "/shipments");
    get(ADMIN, "/salesReturns");
    get(ADMIN, "/priceLists");
    get(ADMIN, "/billingRuns");
    get(ADMIN, "/invoices");
    get(ADMIN, "/receipts");
    get(ADMIN, "/openItems");
    get(ADMIN, "/customers/DOES-NOT-EXIST");

    List<Template> templates = templates();
    SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
    List<String> failures = new ArrayList<>();
    Set<String> covered = new TreeSet<>();
    for (ContractRecorder.Exchange x : ContractRecorder.EXCHANGES) {
      String path = x.path().split("\\?", 2)[0];
      Template t =
          templates.stream()
              .filter(tp -> tp.method.equals(x.method()) && tp.regex.matcher(path).matches())
              .findFirst()
              .orElse(null);
      if (t == null) continue; // 意図的に不正にした要求など
      if (x.res().status() >= 500)
        failures.add(x.method() + " " + path + " -> " + x.res().status());
      JsonNode responses =
          SPEC.at("/paths/" + t.pointer + "/" + x.method().toLowerCase(Locale.ROOT) + "/responses");
      JsonNode response = responses.get(String.valueOf(x.res().status()));
      if (response == null) response = responses.get("default");
      if (response == null) {
        failures.add(x.method() + " " + path + " -> undeclared status " + x.res().status());
        continue;
      }
      response = resolve(response);
      JsonNode content = response.get("content");
      if (content == null) continue; // 本文が宣言されていない (204)
      JsonNode media =
          content.has("application/json")
              ? content.get("application/json")
              : content.get("application/problem+json");
      if (media == null || x.res().body() == null || x.res().body().isNull()) continue;
      ObjectNode wrapper = YAML.createObjectNode();
      wrapper.put("$schema", "https://json-schema.org/draft/2020-12/schema");
      wrapper.set("components", SPEC.get("components"));
      wrapper.set("allOf", YAML.createArrayNode().add(media.get("schema")));
      Schema schema = registry.getSchema(wrapper);
      var errors = schema.validate(x.res().body());
      covered.add(x.method() + " " + t.template + " " + x.res().status());
      if (!errors.isEmpty()) {
        failures.add(
            x.method()
                + " "
                + path
                + " "
                + x.res().status()
                + ": "
                + errors.stream()
                    .limit(5)
                    .map(e -> e.getMessage())
                    .collect(Collectors.joining("; ")));
      }
    }
    System.out.println(
        "contract-validated responses: " + covered.size() + "\n  " + String.join("\n  ", covered));
    assertThat(failures).isEmpty();
    assertThat(covered.size()).isGreaterThan(10);
  }

  record Template(String method, String template, String pointer, Pattern regex) {}

  static List<Template> templates() {
    List<Template> out = new ArrayList<>();
    SPEC.get("paths")
        .properties()
        .forEach(p -> {
          String regex = Pattern.quote(p.getKey()).replaceAll("\\{[^}]+}", "\\\\E[^/:]+\\\\Q");
          String pointer = p.getKey().replace("~", "~0").replace("/", "~1");
          p.getValue()
              .properties()
              .forEach(m -> {
                if (Set.of("get", "post", "put", "patch", "delete").contains(m.getKey())) {
                  out.add(
                      new Template(
                          m.getKey().toUpperCase(Locale.ROOT),
                          p.getKey(),
                          pointer,
                          Pattern.compile(regex)));
                }
              });
        });
    return out;
  }

  static JsonNode resolve(JsonNode node) {
    while (node.has("$ref")) node = SPEC.at(node.get("$ref").asString().substring(1));
    return node;
  }
}
