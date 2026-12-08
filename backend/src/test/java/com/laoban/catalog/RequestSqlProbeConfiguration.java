package com.laoban.catalog;

import com.zaxxer.hikari.HikariDataSource;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

@TestConfiguration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "r4.sql-count.enabled", havingValue = "true")
class RequestSqlProbeConfiguration {
    @Bean
    RequestSqlProbe requestSqlProbe() {
        return new RequestSqlProbe();
    }

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource dataSource(DataSourceProperties properties, RequestSqlProbe probe) {
        var source = new CountingDataSource(probe);
        source.setJdbcUrl(properties.determineUrl());
        source.setUsername(properties.determineUsername());
        source.setPassword(properties.determinePassword());
        source.setDriverClassName(properties.determineDriverClassName());
        return source;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> requestSqlProbeFilter(RequestSqlProbe probe) {
        var filter =
                new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(
                            HttpServletRequest request,
                            HttpServletResponse response,
                            FilterChain chain)
                            throws ServletException, IOException {
                        String token = request.getHeader(RequestSqlProbe.HEADER);
                        if (token == null) {
                            chain.doFilter(request, response);
                            return;
                        }
                        probe.begin(token);
                        try {
                            chain.doFilter(request, response);
                        } finally {
                            probe.finish(token);
                        }
                    }
                };
        var registration = new FilterRegistrationBean<OncePerRequestFilter>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    static final class CountingDataSource extends HikariDataSource {
        private final RequestSqlProbe probe;

        CountingDataSource(RequestSqlProbe probe) {
            this.probe = probe;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return probe.wrap(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return probe.wrap(super.getConnection(username, password));
        }
    }
}
