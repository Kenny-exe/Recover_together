package com.recovertogether.backend.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.recovertogether.backend.dto.ErrorResponse;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.repository.UserRepository;
import com.recovertogether.backend.service.JwtService;
import com.recovertogether.backend.service.JwtService.ParsedToken;
import com.recovertogether.backend.service.JwtService.TokenValidationResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.Date;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    @Autowired
    public JwtAuthenticationFilter(JwtService jwtService,
                                   UserRepository userRepository,
                                   ObjectMapper objectMapper) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository) {
        this(jwtService, userRepository, defaultObjectMapper());
    }

    private static ObjectMapper defaultObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        mapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        return mapper;
    }

    private boolean isPublicPath(String path) {
        if (path == null) return false;
        return path.equals("/auth/login")
                || path.equals("/auth/refresh")
                || path.equals("/auth/forgot-password")
                || path.equals("/auth/reset-password")
                || path.equals("/users/register")
                || path.equals("/health")
                || path.startsWith("/swagger-ui")
                || path.equals("/swagger-ui.html")
                || path.startsWith("/v3/api-docs");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {

        String path = request.getServletPath();
        String uri = request.getRequestURI();

        if (isPublicPath(path) || isPublicPath(uri)) {
            filterChain.doFilter(request, response);
            return;
        }

        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authHeader.substring(7);

        try {
            ParsedToken parsed = jwtService.parseToken(token);
            if (parsed == null || !parsed.isValid()) {
                String message = parsed != null && parsed.status() == TokenValidationResult.EXPIRED
                        ? "Token has expired"
                        : "Invalid token";
                writeUnauthorized(response, message);
                return;
            }

            User user = resolveUser(parsed);
            if (user == null) {
                writeUnauthorized(response, "User not found");
                return;
            }

            // Check if token was issued before a global session invalidation event (e.g. password change)
            if (user.getTokensInvalidatedBefore() != null) {
                Date issuedAt = parsed.issuedAt();
                if (issuedAt != null) {
                    LocalDateTime iat = LocalDateTime.ofInstant(issuedAt.toInstant(), ZoneId.systemDefault());
                    // Allow 1-second clock skew tolerance
                    if (iat.isBefore(user.getTokensInvalidatedBefore().minusSeconds(1))) {
                        writeUnauthorized(response, "Token has been invalidated");
                        return;
                    }
                }
            }

            LocalDateTime now = LocalDateTime.now();
            if (user.getLastSeen() == null || user.getLastSeen().isBefore(now.minusMinutes(5))) {
                user.setLastSeen(now);
                if (user.getId() != null) {
                    userRepository.updateLastSeen(user.getId(), now);
                }
            }

            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(user, null, Collections.emptyList());

            SecurityContextHolder.getContext().setAuthentication(auth);

        } catch (Exception e) {
            logger.debug("Authentication processing failure: {}", e.getMessage());
            writeUnauthorized(response, "Invalid or expired token");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private User resolveUser(ParsedToken parsed) {
        if (parsed.userId() != null) {
            return userRepository.findById(parsed.userId()).orElse(null);
        }
        if (parsed.subject() != null && !parsed.subject().isBlank()) {
            return userRepository.findByEmail(parsed.subject()).orElse(null);
        }
        return null;
    }

    private void writeUnauthorized(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), new ErrorResponse(
                LocalDateTime.now(),
                HttpServletResponse.SC_UNAUTHORIZED,
                message));
    }
}