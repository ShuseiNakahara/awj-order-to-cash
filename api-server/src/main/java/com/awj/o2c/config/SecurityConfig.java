package com.awj.o2c.config;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpStatus;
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
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;

/**
 * Stateless OAuth2 resource server. Issuer, audience (o2c-api) and expiry are
 * validated by Spring Security from application.yml. Authorities:
 *   SCOPE_<scope>  from the "scope" claim   (what the client was delegated)
 *   ROLE_<role>    from realm_access.roles (what the user may do)
 * Endpoints require both (see @PreAuthorize on controllers).
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        List<ContractScopes.Rule> rules = ContractScopes.load();
        http
            .authorizeHttpRequests(a -> {
                a.requestMatchers("/actuator/health/**", "/actuator/info").permitAll();
                for (ContractScopes.Rule r : rules) {
                    a.requestMatchers(PathPatternRequestMatcher.withDefaults().matcher(r.method(), r.path()))
                        .hasAuthority("SCOPE_" + r.scope());
                }
                a.anyRequest().authenticated();
            })
            .oauth2ResourceServer(o -> o
                .jwt(j -> j.jwtAuthenticationConverter(jwtConverter()))
                .accessDeniedHandler(SecurityConfig::problemForbidden))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(c -> c.disable())          // no cookies, bearer tokens only
            .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'")));
        return http.build();
    }

    /** 403 from the filter chain (missing scope) as problem+json, like errors from handlers. */
    static void problemForbidden(HttpServletRequest req, HttpServletResponse res, AccessDeniedException e)
            throws java.io.IOException {
        res.setStatus(HttpStatus.FORBIDDEN.value());
        res.setHeader("WWW-Authenticate", "Bearer error=\"insufficient_scope\"");
        res.setContentType("application/problem+json");
        res.getWriter().write("{\"type\":\"https://api.awj.example/problems/forbidden\",\"title\":\"Forbidden\","
            + "\"status\":403,\"detail\":\"The token lacks the scope required for this operation\",\"instance\":\""
            + req.getRequestURI().replace("\"", "") + "\"}");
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
