package com.stockpulse;

import java.time.Clock;
import java.io.IOException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Set;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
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
    HttpSessionSecurityContextRepository sessionRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, HttpSessionSecurityContextRepository sessions,
            Accounts accounts) throws Exception {
        return http
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .securityContext(context -> context.securityContextRepository(sessions))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, failure) ->
                        response.setStatus(401)))
                .logout(logout -> logout.logoutUrl("/api/session/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, auth) -> response.setStatus(204)))
                .addFilterBefore(new OncePerRequestFilter() {
                    @Override
                    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                            FilterChain chain) throws ServletException, IOException {
                        var auth = SecurityContextHolder.getContext().getAuthentication();
                        String path = request.getServletPath();
                        if (path.isEmpty()) path = request.getRequestURI().substring(request.getContextPath().length());
                        if (path.startsWith("/api/") && auth != null
                                && auth.getPrincipal() instanceof Accounts.AccountUser user) {
                            var state = accounts.credentialState(user.getUsername());
                            if (state.isEmpty() || !state.get().credentialVersion().equals(user.credentialVersion())) {
                                var session = request.getSession(false);
                                if (session != null) session.invalidate();
                                SecurityContextHolder.clearContext();
                                response.setStatus(401);
                                return;
                            }
                            if (state.get().passwordChangeRequired() && !Set.of(
                                    "/api/me", "/api/session", "/api/accounts/password").contains(path)) {
                                response.setStatus(403);
                                return;
                            }
                        }
                        chain.doFilter(request, response);
                    }
                }, AuthorizationFilter.class)
                .csrf(csrf -> csrf.requireCsrfProtectionMatcher(request ->
                        !Set.of("GET", "HEAD", "OPTIONS", "TRACE").contains(request.getMethod())
                                && !"StockPulse".equals(request.getHeader("X-StockPulse-Client"))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/api/accounts/OWNER").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/products").hasRole("OWNER")
                        .requestMatchers(HttpMethod.PUT, "/api/products/*").hasRole("OWNER")
                        .requestMatchers(HttpMethod.PUT, "/api/accounts/profile").hasRole("OWNER")
                        .requestMatchers("/api/accounts/STAFF").denyAll()
                        .requestMatchers("/api/waste", "/api/accounts/staff").hasRole("OWNER")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, failure) ->
                        response.setStatus(401)))
                .build();
    }

    @PostMapping("/api/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void startSession(Authentication auth, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        sessionRepository().saveContext(context, request, response);
    }

    @GetMapping("/health")
    Map<String, String> health() {
        return Map.of("status", "up");
    }
}
