package com.challazo.auth.security;

import java.io.IOException;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 403 PROFILE_INCOMPLETE for a signed-in user whose profile_completed claim is false, except
 * on the profile setup paths and public endpoints (challazo-backend's _enforce_profile_ready).
 */
public class ProfileCompletionFilter extends OncePerRequestFilter {

    static final Set<String> PROFILE_SETUP_PATHS = Set.of(
            "/auth/me",
            "/auth/profile/start",
            "/auth/profile/complete",
            "/auth/student-profile/start",
            "/auth/student-profile/complete");

    static final String STUDENT_MESSAGE =
            "Complete your profile (portal linked mobile number and details) to continue.";
    static final String STAFF_MESSAGE =
            "Verify your email and mobile number and add your employee ID before continuing.";

    private final RequestMatcher publicEndpoints;

    public ProfileCompletionFilter(RequestMatcher publicEndpoints) {
        this.publicEndpoints = publicEndpoints;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Jwt jwt
                && Boolean.FALSE.equals(jwt.getClaimAsBoolean(TokenClaims.PROFILE_COMPLETED))
                && !PROFILE_SETUP_PATHS.contains(request.getRequestURI().substring(request.getContextPath().length()))
                && !publicEndpoints.matches(request)) {
            String message = "student".equals(jwt.getClaimAsString(TokenClaims.ROLE)) ? STUDENT_MESSAGE : STAFF_MESSAGE;
            JsonErrors.write(response, HttpServletResponse.SC_FORBIDDEN, "PROFILE_INCOMPLETE", message);
            return;
        }
        chain.doFilter(request, response);
    }
}
