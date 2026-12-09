package com.laoban.shared.security;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfiguration {
    private static final String[] CATALOG = {
        "/api/v1/levels",
        "/api/v1/levels/*",
        "/api/v1/topics",
        "/api/v1/words",
        "/api/v1/words/*",
        "/api/v1/levels/*/release",
        "/api/v1/characters",
        "/api/v1/characters/*",
        "/api/v1/characters/*/words",
        "/api/v1/search",
        "/api/v1/media/*/content"
    };
    private static final String[] PUBLIC_AUTH = {
        "/api/v1/auth/register",
        "/api/v1/auth/verify-email",
        "/api/v1/auth/verify-email/resend",
        "/api/v1/auth/login",
        "/api/v1/auth/refresh",
        "/api/v1/auth/password-reset/request",
        "/api/v1/auth/password-reset/verify",
        "/api/v1/auth/password-reset/confirm"
    };
    private static final String[] PRIVATE_AUTH = {
        "/api/v1/auth/logout",
        "/api/v1/auth/password-change/request",
        "/api/v1/auth/password-change/verify",
        "/api/v1/auth/password-change/confirm",
        "/api/v1/auth/account-deletion/request",
        "/api/v1/auth/account-deletion/verify",
        "/api/v1/auth/account-deletion/confirm"
    };

    private static final String[] ADMIN_GET = {
        "/api/v1/admin/curriculums",
        "/api/v1/admin/curriculums/*",
        "/api/v1/admin/levels",
        "/api/v1/admin/levels/*",
        "/api/v1/admin/topics",
        "/api/v1/admin/topics/*",
        "/api/v1/admin/words",
        "/api/v1/admin/words/*",
        "/api/v1/admin/characters",
        "/api/v1/admin/characters/*",
        "/api/v1/admin/words/*/revisions",
        "/api/v1/admin/words/*/revisions/*",
        "/api/v1/admin/words/*/compare",
        "/api/v1/admin/imports",
        "/api/v1/admin/imports/*",
        "/api/v1/admin/imports/*/errors",
        "/api/v1/admin/imports/source-mappings",
        "/api/v1/admin/imports/*/mappings",
        "/api/v1/admin/media/uploads/*",
        "/api/v1/admin/media",
        "/api/v1/admin/media/*",
        "/api/v1/admin/media/*/preview",
        "/api/v1/admin/media/*/references",
        "/api/v1/admin/media/*/offline-rights",
        "/api/v1/admin/levels/*/media-coverage",
        "/api/v1/admin/levels/*/releases",
        "/api/v1/admin/releases/*",
        "/api/v1/admin/words/*/media",
        "/api/v1/admin/characters/*/media",
        "/api/v1/admin/audit-logs",
        "/api/v1/admin/audit-logs/*"
    };
    private static final String[] ADMIN_POST = {
        "/api/v1/admin/curriculums",
        "/api/v1/admin/curriculums/*/archive",
        "/api/v1/admin/levels",
        "/api/v1/admin/levels/*/drafts",
        "/api/v1/admin/levels/*/publish-validation",
        "/api/v1/admin/levels/*/publish",
        "/api/v1/admin/levels/*/rollback",
        "/api/v1/admin/releases/*/text-rights",
        "/api/v1/admin/releases/*/offline-package",
        "/api/v1/admin/media/*/offline-rights",
        "/api/v1/admin/levels/*/archive",
        "/api/v1/admin/topics",
        "/api/v1/admin/topics/*/archive",
        "/api/v1/admin/words",
        "/api/v1/admin/words/*/remove-from-draft",
        "/api/v1/admin/characters",
        "/api/v1/admin/words/*/restore",
        "/api/v1/admin/imports",
        "/api/v1/admin/imports/*/validate",
        "/api/v1/admin/imports/*/apply",
        "/api/v1/admin/imports/*/retry",
        "/api/v1/admin/imports/*/cancel",
        "/api/v1/admin/media/uploads",
        "/api/v1/admin/media/uploads/*/complete",
        "/api/v1/admin/media/*/review",
        "/api/v1/admin/media/*/rights",
        "/api/v1/admin/media/*/archive"
    };
    private static final String[] ADMIN_PATCH = {
        "/api/v1/admin/releases/*/version",
        "/api/v1/admin/curriculums/*",
        "/api/v1/admin/levels/*",
        "/api/v1/admin/topics/*",
        "/api/v1/admin/words/*",
        "/api/v1/admin/characters/*"
    };
    private static final String[] ADMIN_PUT = {
        "/api/v1/admin/words/*/characters",
        "/api/v1/admin/media/uploads/*/content",
        "/api/v1/admin/words/*/audio",
        "/api/v1/admin/words/*/images",
        "/api/v1/admin/characters/*/audio",
        "/api/v1/admin/characters/*/stroke-data"
    };

    @Bean
    @Profile("local | test")
    SecurityFilterChain development(HttpSecurity http, ObjectProvider<JwtDecoder> decoderProvider)
            throws Exception {
        JwtDecoder decoder = decoderProvider.getIfAvailable();
        if (decoder != null) {
            var roles = new JwtGrantedAuthoritiesConverter();
            roles.setAuthoritiesClaimName("role");
            roles.setAuthorityPrefix("ROLE_");
            var converter = new JwtAuthenticationConverter();
            converter.setJwtGrantedAuthoritiesConverter(roles);
            http.oauth2ResourceServer(
                    o -> o.jwt(j -> j.decoder(decoder).jwtAuthenticationConverter(converter)));
            // These explicit JSON endpoints use bearer tokens or no authentication, never cookies.
            http.csrf(
                    c ->
                            c.ignoringRequestMatchers(PUBLIC_AUTH)
                                    .ignoringRequestMatchers(PRIVATE_AUTH)
                                    .ignoringRequestMatchers(ADMIN_POST)
                                    .ignoringRequestMatchers(ADMIN_PATCH)
                                    .ignoringRequestMatchers(ADMIN_PUT));
        }
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        a -> {
                            a.requestMatchers(HttpMethod.GET, CATALOG)
                                    .permitAll()
                                    .requestMatchers(
                                            "/actuator/health",
                                            "/api/v1/status",
                                            "/v3/api-docs",
                                            "/v3/api-docs/**",
                                            "/swagger-ui.html",
                                            "/swagger-ui/**")
                                    .permitAll();
                            if (decoder != null) {
                                a.requestMatchers(HttpMethod.POST, PUBLIC_AUTH)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.POST, PRIVATE_AUTH)
                                        .hasAnyRole("USER", "ADMIN")
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/v1/offline/levels/*/package",
                                                "/api/v1/offline/packages/*/content")
                                        .hasAnyRole("USER", "ADMIN")
                                        .requestMatchers(HttpMethod.GET, "/api/v1/me")
                                        .hasAnyRole("USER", "ADMIN")
                                        .requestMatchers(HttpMethod.GET, "/api/v1/admin/status")
                                        .hasRole("ADMIN")
                                        .requestMatchers(HttpMethod.GET, ADMIN_GET)
                                        .hasRole("ADMIN")
                                        .requestMatchers(HttpMethod.POST, ADMIN_POST)
                                        .hasRole("ADMIN")
                                        .requestMatchers(HttpMethod.PATCH, ADMIN_PATCH)
                                        .hasRole("ADMIN")
                                        .requestMatchers(HttpMethod.PUT, ADMIN_PUT)
                                        .hasRole("ADMIN");
                            }
                            a.anyRequest().denyAll();
                        })
                .build();
    }

    @Bean
    @Profile("!local & !test")
    SecurityFilterChain production(HttpSecurity http) throws Exception {
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(
                        a ->
                                a.requestMatchers(HttpMethod.GET, CATALOG)
                                        .permitAll()
                                        .requestMatchers("/actuator/health")
                                        .permitAll()
                                        .anyRequest()
                                        .denyAll())
                .build();
    }
}
