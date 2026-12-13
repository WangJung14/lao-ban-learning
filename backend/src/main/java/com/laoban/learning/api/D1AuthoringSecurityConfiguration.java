package com.laoban.learning.api;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;

import java.io.IOException;

@Configuration
@Profile("test")
@ConditionalOnProperty(
        name = {"identity.enabled", "learning.authoring.d1.enabled"},
        havingValue = "true")
public class D1AuthoringSecurityConfiguration {
    @Bean
    @Order(1)
    SecurityFilterChain d1AuthoringSecurity(
            HttpSecurity http, JwtDecoder decoder, ObjectMapper mapper) throws Exception {
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("role");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        var routes =
                new OrRequestMatcher(
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/levels/*/drafts", HttpMethod.POST.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*", HttpMethod.GET.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*/definitions",
                                HttpMethod.GET.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*/definitions:apply",
                                HttpMethod.POST.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*/reviews", HttpMethod.POST.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*/rights", HttpMethod.POST.name()),
                        new AntPathRequestMatcher(
                                "/api/v2/admin/learning/drafts/*/validate",
                                HttpMethod.POST.name()));
        return http.securityMatcher(routes)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(c -> c.disable())
                .authorizeHttpRequests(a -> a.anyRequest().hasRole("ADMIN"))
                .exceptionHandling(
                        e ->
                                e.authenticationEntryPoint(
                                                (q, r, x) ->
                                                        write(
                                                                r,
                                                                mapper,
                                                                401,
                                                                "AUTH_REQUIRED",
                                                                "Authentication required"))
                                        .accessDeniedHandler(
                                                (q, r, x) ->
                                                        write(
                                                                r,
                                                                mapper,
                                                                403,
                                                                "FORBIDDEN",
                                                                "Administrator required")))
                .oauth2ResourceServer(
                        o ->
                                o.authenticationEntryPoint(
                                                (q, r, x) ->
                                                        write(
                                                                r,
                                                                mapper,
                                                                401,
                                                                "AUTH_REQUIRED",
                                                                "Authentication required"))
                                        .jwt(
                                                j ->
                                                        j.decoder(decoder)
                                                                .jwtAuthenticationConverter(
                                                                        converter)))
                .build();
    }

    private static void write(
            HttpServletResponse response,
            ObjectMapper mapper,
            int status,
            String code,
            String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setHeader("Cache-Control", "no-store");
        if (status == 401) response.setHeader("WWW-Authenticate", "Bearer");
        mapper.writeValue(response.getOutputStream(), D1Problem.of(code, message));
    }
}
