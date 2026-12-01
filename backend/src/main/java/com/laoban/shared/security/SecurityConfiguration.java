package com.laoban.shared.security;

import org.springframework.context.annotation.Bean;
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
    SecurityFilterChain development(HttpSecurity http) throws Exception {
        return http.csrf(c -> c.ignoringRequestMatchers("/api/v1/auth/register", "/api/v1/auth/verify-email", "/api/v1/auth/verify-email/resend"))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.requestMatchers(HttpMethod.GET, CATALOG).permitAll()
                .requestMatchers(HttpMethod.POST,"/api/v1/auth/register","/api/v1/auth/verify-email","/api/v1/auth/verify-email/resend").permitAll()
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
