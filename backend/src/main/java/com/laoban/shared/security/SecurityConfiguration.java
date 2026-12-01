package com.laoban.shared.security;

import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;

@Configuration
public class SecurityConfiguration {
    private static final String[] CATALOG = {"/api/v1/levels", "/api/v1/levels/*", "/api/v1/topics", "/api/v1/words", "/api/v1/words/*"};

    @Bean
    @Profile("local | test")
    SecurityFilterChain development(HttpSecurity http, ObjectProvider<JwtDecoder> decoderProvider) throws Exception {
        JwtDecoder decoder=decoderProvider.getIfAvailable();
        if(decoder!=null){
            var roles=new JwtGrantedAuthoritiesConverter();roles.setAuthoritiesClaimName("role");roles.setAuthorityPrefix("ROLE_");
            var converter=new JwtAuthenticationConverter();converter.setJwtGrantedAuthoritiesConverter(roles);
            http.oauth2ResourceServer(o->o.jwt(j->j.decoder(decoder).jwtAuthenticationConverter(converter)));
        }
        return http.csrf(c -> c.ignoringRequestMatchers("/api/v1/auth/register", "/api/v1/auth/verify-email", "/api/v1/auth/verify-email/resend", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/password-reset/request", "/api/v1/auth/password-reset/verify", "/api/v1/auth/password-reset/confirm", "/api/v1/auth/password-change/request", "/api/v1/auth/password-change/verify", "/api/v1/auth/password-change/confirm", "/api/v1/auth/account-deletion/request", "/api/v1/auth/account-deletion/verify", "/api/v1/auth/account-deletion/confirm", "/api/v1/auth/logout"))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET, CATALOG).permitAll()
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/register","/api/v1/auth/verify-email","/api/v1/auth/verify-email/resend", "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/password-reset/request", "/api/v1/auth/password-reset/verify", "/api/v1/auth/password-reset/confirm").permitAll()
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/password-change/request","/api/v1/auth/password-change/verify","/api/v1/auth/password-change/confirm","/api/v1/auth/account-deletion/request","/api/v1/auth/account-deletion/verify","/api/v1/auth/account-deletion/confirm").hasAnyRole("USER","ADMIN")
                .requestMatchers(HttpMethod.GET,"/api/v1/me").access((authentication,context)->new org.springframework.security.authorization.AuthorizationDecision(decoder!=null && authentication.get().isAuthenticated() && !(authentication.get() instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)))
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/logout").access((authentication,context)->new org.springframework.security.authorization.AuthorizationDecision(decoder!=null && authentication.get().isAuthenticated() && !(authentication.get() instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)))
                .requestMatchers("/actuator/health", "/api/v1/status",
                "/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**")
                .permitAll().anyRequest().denyAll()).build();
    }

    @Bean
    @Profile("!local & !test")
    SecurityFilterChain production(HttpSecurity http) throws Exception {
        return http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET, CATALOG).permitAll()
                .requestMatchers("/actuator/health").permitAll().anyRequest().denyAll()).build();
    }
}
