package com.stockpulse;

import java.time.Clock;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class StockPulse {
    public static void main(String[] args) {
        SpringApplication.run(StockPulse.class, args);
    }

    @Bean
    Clock inventoryClock() {
        return Clock.systemUTC();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    InMemoryUserDetailsManager users(
            PasswordEncoder encoder,
            @Value("${STOCKPULSE_OWNER_PASSWORD}") String owner,
            @Value("${STOCKPULSE_STAFF_PASSWORD}") String staff) {
        if (!validPassword(owner) || !validPassword(staff) || owner.equals(staff)) {
            throw new IllegalArgumentException("Configure distinct owner and staff passwords of 12 to 72 UTF-8 bytes");
        }
        return new InMemoryUserDetailsManager(
                User.withUsername("owner").password(encoder.encode(owner)).roles("OWNER").build(),
                User.withUsername("staff").password(encoder.encode(staff)).roles("STAFF").build());
    }

    private static boolean validPassword(String password) {
        int bytes = password.getBytes(StandardCharsets.UTF_8).length;
        return !password.isBlank() && bytes >= 12 && bytes <= 72;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        return http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(request ->
                        !Set.of("GET", "HEAD", "OPTIONS", "TRACE").contains(request.getMethod())
                                && !"StockPulse".equals(request.getHeader("X-StockPulse-Client"))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/products").hasRole("OWNER")
                        .requestMatchers(HttpMethod.PUT, "/api/products/*").hasRole("OWNER")
                        .requestMatchers("/api/waste").hasRole("OWNER")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, failure) ->
                        response.setStatus(401)))
                .build();
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "up");
    }
}
