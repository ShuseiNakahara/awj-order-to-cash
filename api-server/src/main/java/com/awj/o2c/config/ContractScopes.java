package com.awj.o2c.config;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Reads the OAuth scope each operation requires from the OpenAPI contract bundled in the jar
 * (classpath:contract/openapi.yaml). The security filter chain enforces these before any request
 * body is parsed, so the contract is the single source of truth for scopes. Roles are checked on
 * the handlers.
 */
public final class ContractScopes {

  public record Rule(HttpMethod method, String path, String scope) {}

  private ContractScopes() {}

  @SuppressWarnings("unchecked")
  public static List<Rule> load() {
    try (InputStream in = ContractScopes.class.getResourceAsStream("/contract/openapi.yaml")) {
      if (in == null)
        throw new IllegalStateException("contract/openapi.yaml missing from classpath");
      Map<String, Object> spec = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
      Map<String, Map<String, Object>> paths = (Map<String, Map<String, Object>>) spec.get("paths");
      List<Rule> rules = new ArrayList<>();
      paths.forEach((path, ops) ->
          ops.forEach((method, op) -> {
            if (!(op instanceof Map<?, ?> operation) || !operation.containsKey("security")) return;
            List<Map<String, List<String>>> security =
                (List<Map<String, List<String>>>) operation.get("security");
            List<String> scopes = security.getFirst().get("oidc");
            if (scopes == null || scopes.size() != 1) {
              throw new IllegalStateException(
                  method + " " + path + " must declare exactly one oidc scope");
            }
            rules.add(
                new Rule(
                    HttpMethod.valueOf(method.toUpperCase(Locale.ROOT)), path, scopes.getFirst()));
          }));
      return List.copyOf(rules);
    } catch (java.io.IOException e) {
      throw new IllegalStateException(e);
    }
  }
}
