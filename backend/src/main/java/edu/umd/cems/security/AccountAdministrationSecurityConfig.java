package edu.umd.cems.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "cems.accounts.enabled", havingValue = "true")
class AccountAdministrationSecurityConfig {
    @Bean
    @Order(7)
    SecurityFilterChain accountAdministrationSecurity(HttpSecurity http,
            @Value("${cems.accounts.service-token}") String token) throws Exception {
        return PrivatePostSecurity.protect(http, token, "/internal/accounts/administration");
    }
}
