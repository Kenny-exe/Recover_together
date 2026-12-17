package com.recovertogether.backend.security;

import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.repository.UserRepository;
import com.recovertogether.backend.service.JwtService;
import com.recovertogether.backend.service.JwtService.ParsedToken;
import com.recovertogether.backend.service.JwtService.TokenValidationResult;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.Date;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    @Mock
    private JwtService jwtService;

    @Mock
    private UserRepository userRepository;

    @Mock
    private FilterChain filterChain;

    private JwtAuthenticationFilter jwtAuthenticationFilter;

    private User user;

    @BeforeEach
    void setUp() {
        jwtAuthenticationFilter = new JwtAuthenticationFilter(jwtService, userRepository);
        user = new User();
        setUserId(user, 1L);
        user.setEmail("user@example.com");
        user.setName("Test User");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void setUserId(User user, Long id) {
        try {
            Field field = User.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(user, id);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("lastSeen is updated atomically when user.lastSeen is null (never full-entity save)")
    void testLastSeenThrottling_WhenLastSeenIsNull() throws ServletException, IOException {
        user.setLastSeen(null);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/dashboard");
        request.setServletPath("/dashboard");
        request.addHeader("Authorization", "Bearer valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtService.parseToken("valid-token"))
                .thenReturn(new ParsedToken(TokenValidationResult.VALID, 1L, "1", new Date()));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertNotNull(user.getLastSeen());
        verify(userRepository, times(1)).updateLastSeen(eq(1L), any(LocalDateTime.class));
        verify(userRepository, never()).save(any());
        verify(filterChain, times(1)).doFilter(request, response);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @DisplayName("lastSeen is NOT updated when user.lastSeen was updated 2 minutes ago (< 5 minutes)")
    void testLastSeenThrottling_WhenLastSeenIsRecent() throws ServletException, IOException {
        LocalDateTime recentTime = LocalDateTime.now().minusMinutes(2);
        user.setLastSeen(recentTime);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/dashboard");
        request.setServletPath("/dashboard");
        request.addHeader("Authorization", "Bearer valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtService.parseToken("valid-token"))
                .thenReturn(new ParsedToken(TokenValidationResult.VALID, 1L, "1", new Date()));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertEquals(recentTime, user.getLastSeen());
        verify(userRepository, never()).updateLastSeen(any(), any());
        verify(userRepository, never()).save(any());
        verify(filterChain, times(1)).doFilter(request, response);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @DisplayName("lastSeen is updated atomically when user.lastSeen was updated 10 minutes ago (> 5 minutes)")
    void testLastSeenThrottling_WhenLastSeenIsOld() throws ServletException, IOException {
        LocalDateTime oldTime = LocalDateTime.now().minusMinutes(10);
        user.setLastSeen(oldTime);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/dashboard");
        request.setServletPath("/dashboard");
        request.addHeader("Authorization", "Bearer valid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtService.parseToken("valid-token"))
                .thenReturn(new ParsedToken(TokenValidationResult.VALID, 1L, "1", new Date()));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertTrue(user.getLastSeen().isAfter(oldTime));
        verify(userRepository, times(1)).updateLastSeen(eq(1L), any(LocalDateTime.class));
        verify(userRepository, never()).save(any());
        verify(filterChain, times(1)).doFilter(request, response);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @DisplayName("Legacy email-subject tokens still resolve user via findByEmail")
    void testLegacyEmailTokenFallback() throws ServletException, IOException {
        user.setLastSeen(LocalDateTime.now());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/dashboard");
        request.setServletPath("/dashboard");
        request.addHeader("Authorization", "Bearer legacy-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtService.parseToken("legacy-token"))
                .thenReturn(new ParsedToken(TokenValidationResult.VALID, null, "user@example.com", new Date()));
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        verify(userRepository).findByEmail("user@example.com");
        verify(filterChain, times(1)).doFilter(request, response);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    @DisplayName("Password reset public paths bypass JWT filter even when an invalid Bearer header is sent")
    void testPasswordResetPathsBypassJwtFilter() throws ServletException, IOException {
        for (String publicPath : new String[]{"/auth/forgot-password", "/auth/reset-password"}) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            request.setRequestURI(publicPath);
            request.setServletPath(publicPath);
            request.addHeader("Authorization", "Bearer stale.expired.token");
            MockHttpServletResponse response = new MockHttpServletResponse();

            jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);
        }

        verify(filterChain, times(2)).doFilter(any(), any());
        verifyNoInteractions(jwtService, userRepository);
    }

    @Test
    @DisplayName("Invalid token returns standard ErrorResponse envelope with timestamp, status 401, and message")
    void testUnauthorizedReturnsStandardErrorEnvelope() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/dashboard");
        request.setServletPath("/dashboard");
        request.addHeader("Authorization", "Bearer bad-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(jwtService.parseToken("bad-token"))
                .thenReturn(new ParsedToken(TokenValidationResult.INVALID, null, null, null));

        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        assertEquals(401, response.getStatus());
        String body = response.getContentAsString();
        assertTrue(body.contains("\"status\":401"), "Response must include status 401: " + body);
        assertTrue(body.contains("\"timestamp\""), "Response must include timestamp: " + body);
        assertTrue(body.contains("\"message\":\"Invalid token\""), "Response must include message: " + body);
        verify(filterChain, never()).doFilter(any(), any());
    }
}
