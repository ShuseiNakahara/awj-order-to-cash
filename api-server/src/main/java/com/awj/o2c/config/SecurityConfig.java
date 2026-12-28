package com.awj.o2c.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

/**
 * ステートレスな OAuth2 リソースサーバー。 発行者、audience (o2c-api)、有効期限は、application.yml の設定に基づいて Spring Security
 * が検証する。
 *
 * <p>権限は次の 2 種類であり、エンドポイントは両方を要求する (コントローラーの @PreAuthorize を参照)。
 *
 * <ul>
 *   <li>SCOPE_&lt;scope&gt;: "scope" クレームに基づく (クライアントに委譲された操作)
 *   <li>ROLE_&lt;role&gt;: realm_access.roles に基づく (利用者に許可された操作)
 * </ul>
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

  @Bean
  SecurityFilterChain api(HttpSecurity http) throws Exception {
    List<ContractScopes.Rule> rules = ContractScopes.load();
    http.authorizeHttpRequests(
            a -> {
              a.requestMatchers("/actuator/health/**", "/actuator/info").permitAll();
              for (ContractScopes.Rule r : rules) {
                a.requestMatchers(
                        PathPatternRequestMatcher.withDefaults().matcher(r.method(), r.path()))
                    .hasAuthority("SCOPE_" + r.scope());
              }
              a.anyRequest().authenticated();
            })
        .oauth2ResourceServer(o ->
            o.jwt(j -> j.jwtAuthenticationConverter(jwtConverter()))
                .accessDeniedHandler(SecurityConfig::problemForbidden))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .csrf(c -> c.disable()) // Cookie を使用せず、Bearer トークンだけを使用する
        .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'")));
    return http.build();
  }

  /** フィルターチェーンが返す 403 (スコープの不足) を、ハンドラーのエラーと同じ problem+json にする。 */
  static void problemForbidden(
      HttpServletRequest req, HttpServletResponse res, AccessDeniedException e)
      throws java.io.IOException {
    res.setStatus(HttpStatus.FORBIDDEN.value());
    res.setHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");
    res.setContentType("application/problem+json");
    res.getWriter()
        .write(
            "{\"type\":\"https://api.awj.example/problems/forbidden\",\"title\":\"Forbidden\","
                + "\"status\":403,\"detail\":\"The token lacks the scope required for this operation\",\"instance\":\""
                + req.getRequestURI().replace("\"", "")
                + "\"}");
  }

  static Converter<Jwt, AbstractAuthenticationToken> jwtConverter() {
    JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
    return jwt -> {
      Collection<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
      Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
      if (realmAccess != null && realmAccess.get("roles") instanceof List<?> roles) {
        for (Object r : roles) authorities.add(new SimpleGrantedAuthority("ROLE_" + r));
      }
      String name = jwt.getClaimAsString("preferred_username");
      return new JwtAuthenticationToken(jwt, authorities, name != null ? name : jwt.getSubject());
    };
  }
}
