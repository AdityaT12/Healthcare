package com.hms.common;

import java.util.Optional;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.AuditorAware;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

/** Reads the signed-in staff member from the JWT. */
@Configuration
public class CurrentUser {

    public static Optional<Jwt> jwt() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return (auth != null && auth.getPrincipal() instanceof Jwt jwt) ? Optional.of(jwt) : Optional.empty();
    }

    public static Long id() {
        return jwt().map(j -> Long.valueOf(j.getClaimAsString("uid")))
            .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Sign in first"));
    }

    public static String username() {
        return jwt().map(Jwt::getSubject).orElse("system");
    }

    public static boolean hasRole(String role) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> ("ROLE_" + role).equals(a.getAuthority()));
    }

    /** Fills createdBy / updatedBy on audited entities. */
    @Bean
    AuditorAware<String> auditorAware() {
        return () -> Optional.of(username());
    }
}
