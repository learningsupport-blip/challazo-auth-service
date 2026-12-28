package com.challazo.auth.config;

import java.util.ArrayList;
import java.util.List;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import com.challazo.auth.security.JsonErrors;
import com.challazo.auth.security.JwtConfig;
import com.challazo.auth.security.ProfileCompletionFilter;

/**
 * Who may call what.
 *
 * <ul>
 *   <li>Public: sign-up, login/refresh/logout, JWKS, the catalog reads used by the sign-up
 *       and profile pages, health and Swagger.</li>
 *   <li>Everything else needs "Authorization: Bearer &lt;access token&gt;" (401 without a
 *       valid one). Public endpoints ignore any Bearer token. Admin endpoints also check roles/permissions with {@code @PreAuthorize}
 *       (403 when missing).</li>
 *   <li>Until profile_completed is true, only the profile setup paths are allowed
 *       (403 PROFILE_INCOMPLETE).</li>
 * </ul>
 * The internal API (/internal/**) has its own shared-secret check.
 */
@Configuration
@EnableMethodSecurity
@Import(JwtConfig.class)
public class SecurityConfig {

    static final RequestMatcher PUBLIC = publicEndpoints();

    private static RequestMatcher publicEndpoints() {
        PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();
        List<RequestMatcher> matchers = new ArrayList<>();
        for (String p : List.of("/products", "/universities", "/universities/*", "/universities/*/batches",
                "/auth/registration-config", "/.well-known/jwks.json")) {
            matchers.add(path.matcher(HttpMethod.GET, p));
        }
        for (String p : List.of("/auth/register/start", "/auth/email/send-otp", "/auth/email/verify-otp",
                "/auth/register/complete", "/auth/register/evaluator/complete",
                "/auth/forgot-password/start", "/auth/forgot-password/reset",
                "/auth/login", "/auth/refresh", "/auth/logout")) {
            matchers.add(path.matcher(HttpMethod.POST, p));
        }
        for (String p : List.of("/actuator/health", "/actuator/health/**", "/actuator/info",
                "/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**", "/error",
                "/internal/**")) {
            matchers.add(path.matcher(p));
        }
        return new OrRequestMatcher(matchers);
    }

    /**
     * Public endpoints don't read the Bearer token at all, so an old or broken one (challazo-backend
     * forwards the browser's last access token) can't turn sign-up or login into a 401.
     */
    static BearerTokenResolver publicPathsAnonymous() {
        DefaultBearerTokenResolver bearer = new DefaultBearerTokenResolver();
        return request -> PUBLIC.matches(request) ? null : bearer.resolve(request);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtAuthenticationConverter jwtConverter)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(publicPathsAnonymous())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtConverter))
                        .authenticationEntryPoint((request, response, e) -> JsonErrors.write(response,
                                HttpServletResponse.SC_UNAUTHORIZED, "INVALID_TOKEN", "Invalid or expired token")))
                .addFilterAfter(new ProfileCompletionFilter(PUBLIC), AuthorizationFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, e) -> JsonErrors.write(response,
                                HttpServletResponse.SC_UNAUTHORIZED, "NOT_AUTHENTICATED", "Not authenticated"))
                        .accessDeniedHandler((request, response, e) -> JsonErrors.write(response,
                                HttpServletResponse.SC_FORBIDDEN, "FORBIDDEN", "You do not have access to this action")));
        return http.build();
    }
}
