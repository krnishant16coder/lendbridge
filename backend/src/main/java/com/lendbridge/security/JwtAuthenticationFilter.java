package com.lendbridge.security;

import com.lendbridge.auth.AuthUser;
import com.lendbridge.role.RoleName;
import com.lendbridge.user.User;
import com.lendbridge.user.UserRepository;
import com.lendbridge.user.UserStatus;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Authenticates requests from either "Authorization: Bearer <jwt>" (mobile / API clients)
 * or the HttpOnly "lb_access" cookie (web client). The user record is reloaded on every request
 * so deactivation and role changes take effect immediately.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_SOURCE_ATTRIBUTE = "lendbridge.authSource";
    public static final String SOURCE_COOKIE = "cookie";
    public static final String SOURCE_BEARER = "bearer";

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final CookieService cookieService;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository, CookieService cookieService) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.cookieService = cookieService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String bearer = resolveBearer(request);
            String token = bearer != null ? bearer : cookieService.readCookie(request, CookieService.ACCESS_COOKIE);
            String source = bearer != null ? SOURCE_BEARER : SOURCE_COOKIE;
            if (token != null) {
                authenticate(request, token, source);
            }
        }
        filterChain.doFilter(request, response);
    }

    private void authenticate(HttpServletRequest request, String token, String source) {
        try {
            JwtService.TokenClaims claims = jwtService.parse(token);
            User user = userRepository.findById(claims.userId()).orElse(null);
            if (user == null || user.getStatus() != UserStatus.ACTIVE) {
                return;
            }
            RoleName role = user.getRole().getName();
            if (role != claims.role()) {
                return;
            }
            AuthUser principal = new AuthUser(user.getId(), user.getEmail(), user.getFullName(), role);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal, null, List.of(new SimpleGrantedAuthority(role.authority())));
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            request.setAttribute(AUTH_SOURCE_ATTRIBUTE, source);
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
        }
    }

    private String resolveBearer(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String value = header.substring(7).trim();
            return value.isEmpty() ? null : value;
        }
        return null;
    }
}
