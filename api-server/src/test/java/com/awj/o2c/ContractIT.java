package com.awj.o2c;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The OpenAPI document is the contract: 1. every operation in api/openapi.yaml is implemented, and
 * nothing else is exposed; 2. every response recorded by the integration tests validates against
 * the schema the contract declares for that operation and status. Runs last (class name ordering is
 * not guaranteed, so it also drives a short flow of its own to have something to validate).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@org.junit.jupiter.api.Order(Integer.MAX_VALUE)
class ContractIT extends IntegrationTestBase {

  static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
  static final JsonNode SPEC;

  static {
    try {
      SPEC = YAML.readTree(REPO.resolve("api/openapi.yaml").toFile());
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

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
    // make sure there is traffic even if this class runs first
    get(ADMIN, "/sales-territories");
    get(ADMIN, "/employees");
    get(ADMIN, "/locations");
    get(ADMIN, "/fiscal-periods?fiscalYear=2026");
    get(ADMIN, "/currency-rates");
    get(ADMIN, "/customers");
    get(ADMIN, "/products");
    get(ADMIN, "/special-offers");
    get(ADMIN, "/ship-methods");
    get(ADMIN, "/state-provinces");
    get(ADMIN, "/sales-orders");
    get(ADMIN, "/shipments");
    get(ADMIN, "/sales-returns");
    get(ADMIN, "/invoices");
    get(ADMIN, "/receipts");
    get(ADMIN, "/receivables/open-items");
    get(ADMIN, "/customers/DOES-NOT-EXIST");

    List<Template> templates = templates();
    JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
    List<String> failures = new ArrayList<>();
    Set<String> covered = new TreeSet<>();
    for (ContractRecorder.Exchange x : ContractRecorder.EXCHANGES) {
      String path = x.path().split("\\?", 2)[0];
      Template t =
          templates.stream()
              .filter(tp -> tp.method.equals(x.method()) && tp.regex.matcher(path).matches())
              .findFirst()
              .orElse(null);
      if (t == null) continue; // e.g. deliberately invalid requests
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
      if (content == null) continue; // no body declared (204)
      JsonNode media =
          content.has("application/json")
              ? content.get("application/json")
              : content.get("application/problem+json");
      if (media == null || x.res().body() == null || x.res().body().isNull()) continue;
      ObjectNode wrapper = YAML.createObjectNode();
      wrapper.put("$schema", "https://json-schema.org/draft/2020-12/schema");
      wrapper.set("components", SPEC.get("components"));
      wrapper.set("allOf", YAML.createArrayNode().add(media.get("schema")));
      JsonSchema schema = factory.getSchema(wrapper);
      JsonNode body = YAML.readTree(x.res().body().toString());
      Set<ValidationMessage> errors = schema.validate(body);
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
                    .map(ValidationMessage::getMessage)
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
    while (node.has("$ref")) node = SPEC.at(node.get("$ref").asText().substring(1));
    return node;
  }
}
