package com.challazo.auth.config;

import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Who may call what.
 *
 * <ul>
 *   <li>Public: the catalog reads used by the sign-up and profile pages, health and Swagger.</li>
 *   <li>Everything else needs a logged-in user (401 without one). Admin endpoints also
 *       check roles/permissions with {@code @PreAuthorize} (403 when missing).</li>
 * </ul>
 *
 * Login is added in a later phase (JWT); until then no request is authenticated.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private static final String UNAUTHORIZED_BODY =
            "{\"detail\":{\"code\":\"UNAUTHORIZED\",\"message\":\"Login required\"}}";
    private static final String FORBIDDEN_BODY =
            "{\"detail\":{\"code\":\"FORBIDDEN\",\"message\":\"You do not have access to this action\"}}";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET,
                                "/products",
                                "/universities",
                                "/universities/*",
                                "/universities/*/batches",
                                "/auth/registration-config").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/auth/register/start",
                                "/auth/email/send-otp",
                                "/auth/email/verify-otp",
                                "/auth/register/complete",
                                "/auth/register/evaluator/complete").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, e) ->
                                writeJson(response, HttpServletResponse.SC_UNAUTHORIZED, UNAUTHORIZED_BODY))
                        .accessDeniedHandler((request, response, e) ->
                                writeJson(response, HttpServletResponse.SC_FORBIDDEN, FORBIDDEN_BODY)));
        return http.build();
    }

    private static void writeJson(HttpServletResponse response, int status, String body) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
    }
}
