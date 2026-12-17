package com.awj.o2c.common;

import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * The authenticated caller. {@code name} is what is recorded in created_by /
 * updated_by and on outbox events: the IdP username (immutable in the realm),
 * falling back to the subject.
 */
public record CurrentPrincipal(String name, String subject, Set<String> roles) {

    public static CurrentPrincipal get() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth instanceof JwtAuthenticationToken token)) {
            throw new IllegalStateException("no authenticated JWT principal");
        }
        Jwt jwt = token.getToken();
        String username = jwt.getClaimAsString("preferred_username");
        Set<String> roles = auth.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .filter(a -> a.startsWith("ROLE_"))
            .map(a -> a.substring(5))
            .collect(Collectors.toUnmodifiableSet());
        return new CurrentPrincipal(username != null ? username : jwt.getSubject(), jwt.getSubject(), roles);
    }

    public boolean hasRole(String role) {
        return roles.contains(role);
    }

    public boolean hasAnyRole(String... any) {
        for (String r : any) if (roles.contains(r)) return true;
        return false;
    }
}
