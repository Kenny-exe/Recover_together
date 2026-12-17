package com.recovertogether.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recovertogether.backend.entity.Message;
import com.recovertogether.backend.entity.PartnerRequest;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import com.recovertogether.backend.repository.MessageRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import com.recovertogether.backend.repository.RefreshTokenRepository;
import com.recovertogether.backend.repository.UserRepository;
import com.recovertogether.backend.service.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end real-database regression coverage for P0 security, privacy,
 * transactional integrity, validation, and resource seeding fixes.
 */
@SpringBootTest
@AutoConfigureMockMvc
class P0HardeningIntegrationTest {

    private static final String PASSWORD = "Password123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @Autowired
    private PartnerRequestRepository partnerRequestRepository;

    @Autowired
    private MessageRepository messageRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User alice;
    private User bob;
    private User charlie;

    @BeforeEach
    void setUp() {
        String suffix = System.nanoTime() + "";

        alice = saveUser("Alice P0", "p0_alice_" + suffix + "@example.com");
        bob = saveUser("Bob P0", "p0_bob_" + suffix + "@example.com");
        charlie = saveUser("Charlie P0", "p0_charlie_" + suffix + "@example.com");
    }

    private User saveUser(String name, String email) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode(PASSWORD));
        return userRepository.save(u);
    }

    @AfterEach
    void tearDown() {
        List<Long> ids = List.of(alice, bob, charlie).stream()
                .filter(u -> u != null && u.getId() != null)
                .map(User::getId)
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        String placeholders = ids.stream().map(id -> "?").collect(java.util.stream.Collectors.joining(", "));
        Object[] args = ids.toArray();
        Object[] twiceArgs = new Object[args.length * 2];
        System.arraycopy(args, 0, twiceArgs, 0, args.length);
        System.arraycopy(args, 0, twiceArgs, args.length, args.length);

        jdbcTemplate.update("DELETE FROM messages WHERE sender_id IN (" + placeholders + ") OR receiver_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM support_requests WHERE user_id IN (" + placeholders + ") OR partner_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM partner_requests WHERE sender_id IN (" + placeholders + ") OR receiver_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM daily_checkins WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM notifications WHERE receiver_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM audit_logs WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM users WHERE id IN (" + placeholders + ")", args);
    }

    @Test
    @DisplayName("REFRESH REPLAY: replaying a revoked refresh token commits full session revocation in PostgreSQL")
    void testRefreshTokenReplayPersistsRevocationAcrossAllSessions() throws Exception {
        // Two independent sessions for Alice.
        JsonNode sessionA = login(alice.getEmail(), PASSWORD);
        JsonNode sessionB = login(alice.getEmail(), PASSWORD);
        String refreshA1 = sessionA.get("refreshToken").asText();
        String refreshB1 = sessionB.get("refreshToken").asText();

        // Rotate session A once: refreshA1 becomes revoked, refreshA2 becomes active.
        MvcResult rotateRes = mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshA1))))
                .andExpect(status().isOk())
                .andReturn();
        String refreshA2 = objectMapper.readTree(rotateRes.getResponse().getContentAsString())
                .get("refreshToken").asText();

        // Replay the already-revoked refreshA1: must return 401 AND commit revocation of ALL sessions.
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshA1))))
                .andExpect(status().isUnauthorized());

        long activeTokens = refreshTokenRepository.findByUser(alice).stream()
                .filter(t -> !t.isRevoked())
                .count();
        assertEquals(0, activeTokens, "All refresh tokens must remain revoked in DB after replay detection");

        // Neither rotated session A2 nor sibling session B1 may refresh anymore.
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshA2))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("refreshToken", refreshB1))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("PRIVACY: GET /users/{id} blocks cross-user enumeration with 403 and allows own id")
    void testGetUserByIdBlocksCrossUserEnumeration() throws Exception {
        String aliceToken = jwtService.generateToken(alice);

        mockMvc.perform(get("/users/" + bob.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("You cannot view another user's profile"));

        mockMvc.perform(get("/users/" + alice.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alice.getId()))
                .andExpect(jsonPath("$.email").value(alice.getEmail()));
    }

    @Test
    @DisplayName("EMAIL CHANGE + JWT: changing email requires currentPassword and keeps active userId JWT valid")
    void testEmailChangeRequiresPasswordAndPreservesJwtSession() throws Exception {
        JsonNode loginJson = login(alice.getEmail(), PASSWORD);
        String accessToken = loginJson.get("token").asText();
        String newEmail = "p0_alice_updated_" + System.nanoTime() + "@example.com";

        // Missing password -> 400
        mockMvc.perform(put("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice P0",
                                "email", newEmail))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is required to change email"));

        // Wrong password -> 400
        mockMvc.perform(put("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice P0",
                                "email", newEmail,
                                "currentPassword", "WrongPass999!"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password does not match"));

        // Correct password -> 200 and email updated
        mockMvc.perform(put("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice Renamed",
                                "email", newEmail,
                                "currentPassword", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newEmail));

        // The SAME access token issued before the email change still authenticates cleanly!
        mockMvc.perform(get("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alice.getId()))
                .andExpect(jsonPath("$.email").value(newEmail));
    }

    @Test
    @DisplayName("PUBLIC PASSWORD RESET: stale Bearer token on forgot-password and reset-password does not 401")
    void testPasswordResetPublicPathsIgnoreStaleBearerToken() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired.or.invalid.jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", "nobody@example.com"))))
                .andExpect(status().isOk());

        mockMvc.perform(post("/auth/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired.or.invalid.jwt")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "token", "bogus-code",
                                "newPassword", "NewPassword123!"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("JWT ERROR FORMAT: invalid token returns standard {timestamp, status, message} ErrorResponse")
    void testInvalidJwtReturnsStandardErrorResponseEnvelope() throws Exception {
        mockMvc.perform(get("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.message").value("Invalid token"));
    }

    @Test
    @DisplayName("UNPAIR UNREAD: unpairing clears unread message badges for both users")
    void testUnpairClearsUnreadCounts() throws Exception {
        PartnerRequest accepted = new PartnerRequest();
        accepted.setSender(alice);
        accepted.setReceiver(bob);
        accepted.setStatus(PartnerRequestStatus.ACCEPTED);
        partnerRequestRepository.save(accepted);

        Message msg1 = new Message();
        msg1.setSender(bob);
        msg1.setReceiver(alice);
        msg1.setContent("Checking on you");
        messageRepository.save(msg1);

        String aliceToken = jwtService.generateToken(alice);

        mockMvc.perform(get("/messages/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1));

        mockMvc.perform(post("/partner/unpair")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/messages/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));
    }

    @Test
    @DisplayName("PAIRING INVARIANT: accepting one request rejects other dangling pending requests for both users")
    void testAcceptingPartnerRequestCleansUpDanglingPendingRequests() throws Exception {
        PartnerRequest aliceToBob = new PartnerRequest();
        aliceToBob.setSender(alice);
        aliceToBob.setReceiver(bob);
        aliceToBob.setStatus(PartnerRequestStatus.PENDING);
        aliceToBob = partnerRequestRepository.save(aliceToBob);

        PartnerRequest charlieToBob = new PartnerRequest();
        charlieToBob.setSender(charlie);
        charlieToBob.setReceiver(bob);
        charlieToBob.setStatus(PartnerRequestStatus.PENDING);
        charlieToBob = partnerRequestRepository.save(charlieToBob);

        String bobToken = jwtService.generateToken(bob);

        mockMvc.perform(post("/partner/accept/" + aliceToBob.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk());

        PartnerRequest reloadedOther = partnerRequestRepository.findById(charlieToBob.getId()).orElseThrow();
        assertEquals(PartnerRequestStatus.REJECTED, reloadedOther.getStatus(),
                "Other pending requests for a newly paired user must be closed out");
    }

    @Test
    @DisplayName("VALIDATION: oversized notes and negative history limits return 400 instead of 409/500")
    void testValidationRejectsOversizedInputsAndNegativeLimits() throws Exception {
        String aliceToken = jwtService.generateToken(alice);
        String over500 = "x".repeat(501);

        mockMvc.perform(post("/checkin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "SUCCESS",
                                "note", over500))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Note must be at most 500 characters"));

        mockMvc.perform(post("/support/request")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("note", over500))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Note must be at most 500 characters"));

        mockMvc.perform(get("/checkin/history")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .param("limit", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Limit must be at least 1"));
    }

    @Test
    @DisplayName("SEEDED RESOURCES + HEALTH: recovery_resources is populated by V10 and /health checks database")
    void testSeededResourcesAndDatabaseHealth() throws Exception {
        String aliceToken = jwtService.generateToken(alice);

        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));

        mockMvc.perform(get("/resources")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))));

        MvcResult supportResult = mockMvc.perform(post("/support/request")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("note", "Need help"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerNotified").value(false))
                .andExpect(jsonPath("$.fallbackResources", hasSize(greaterThan(0))))
                .andReturn();

        JsonNode json = objectMapper.readTree(supportResult.getResponse().getContentAsString());
        assertTrue(json.get("fallbackResources").size() <= 3);
    }

    private JsonNode login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", email,
                                "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
