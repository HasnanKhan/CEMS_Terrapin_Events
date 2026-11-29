package edu.umd.cems.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "cems.approval.enabled", havingValue = "true")
class ApprovalSecurityConfig {
    @Bean
    @Order(2)
    SecurityFilterChain approvalServiceSecurity(HttpSecurity http,
            @Value("${cems.approval.service-token}") String token) throws Exception {
        if (!token.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Configure a 64-character hexadecimal Spring approval service token");
        }
        byte[] bearer = ("Bearer " + token).getBytes(StandardCharsets.US_ASCII);
        return http
                .securityMatcher("/api/events/{id}/decision")
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                            throws ServletException, IOException {
                        String credential = request.getHeader("Authorization");
                        if (HttpMethod.POST.matches(request.getMethod()) && (credential == null
                                || !MessageDigest.isEqual(bearer, credential.getBytes(StandardCharsets.UTF_8)))) {
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                            return;
                        }
                        chain.doFilter(request, response);
                    }
                }, AuthorizationFilter.class)
                .authorizeHttpRequests(access -> access.requestMatchers(HttpMethod.POST, "/api/events/{id}/decision")
                        .permitAll().anyRequest().denyAll())
                .build();
    }
}
