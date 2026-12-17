package com.recovertogether.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recovertogether.backend.entity.PartnerRequest;
import com.recovertogether.backend.entity.RecoveryPlan;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.NotificationType;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import com.recovertogether.backend.repository.NotificationRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import com.recovertogether.backend.repository.RecoveryPlanRepository;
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
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end real-database regression coverage for P1 recovery workflows:
 * same-day check-in updates, unpaired/plan-backed SOS + chat metadata,
 * readable/acknowledgeable support requests, partner lifecycle notifications,
 * sent-request cancellation, invite-code pairing, discreet notifications,
 * and enriched dashboard/partner-status ergonomics.
 */
@SpringBootTest
@AutoConfigureMockMvc
class P1WorkflowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PartnerRequestRepository partnerRequestRepository;

    @Autowired
    private RecoveryPlanRepository recoveryPlanRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User alice;
    private User bob;
    private String aliceToken;
    private String bobToken;

    @BeforeEach
    void setUp() {
        String suffix = System.nanoTime() + "";
        alice = saveUser("Alice P1", "p1_alice_" + suffix + "@example.com");
        bob = saveUser("Bob P1", "p1_bob_" + suffix + "@example.com");
        aliceToken = jwtService.generateToken(alice);
        bobToken = jwtService.generateToken(bob);
    }

    private User saveUser(String name, String email) {
        User u = new User();
        u.setName(name);
        u.setEmail(email);
        u.setPassword(passwordEncoder.encode("Password123!"));
        return userRepository.save(u);
    }

    @AfterEach
    void tearDown() {
        List<Long> ids = List.of(alice, bob).stream()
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

        jdbcTemplate.update("DELETE FROM recovery_plan_contacts WHERE plan_id IN (SELECT id FROM recovery_plans WHERE user_id IN (" + placeholders + "))", args);
        jdbcTemplate.update("DELETE FROM recovery_plan_coping_strategies WHERE plan_id IN (SELECT id FROM recovery_plans WHERE user_id IN (" + placeholders + "))", args);
        jdbcTemplate.update("DELETE FROM recovery_plan_triggers WHERE plan_id IN (SELECT id FROM recovery_plans WHERE user_id IN (" + placeholders + "))", args);
        jdbcTemplate.update("DELETE FROM recovery_plans WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM support_requests WHERE user_id IN (" + placeholders + ") OR partner_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM messages WHERE sender_id IN (" + placeholders + ") OR receiver_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM partner_invite_codes WHERE creator_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM partner_requests WHERE sender_id IN (" + placeholders + ") OR receiver_id IN (" + placeholders + ")", twiceArgs);
        jdbcTemplate.update("DELETE FROM daily_checkins WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM achievements WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM notifications WHERE receiver_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM notification_preferences WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM audit_logs WHERE user_id IN (" + placeholders + ")", args);
        jdbcTemplate.update("DELETE FROM users WHERE id IN (" + placeholders + ")", args);
    }

    private void pairAliceAndBob() {
        PartnerRequest req = new PartnerRequest();
        req.setSender(alice);
        req.setReceiver(bob);
        req.setStatus(PartnerRequestStatus.ACCEPTED);
        partnerRequestRepository.save(req);
    }

    @Test
    @DisplayName("CHECK-IN UPDATE: PUT /checkin/today updates status/note and only notifies partner once on transition")
    void testSameDayCheckInUpdateFlow() throws Exception {
        pairAliceAndBob();

        // Morning check-in: SUCCESS
        mockMvc.perform(post("/checkin")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "SUCCESS",
                                "note", "Feeling good this morning"))))
                .andExpect(status().isOk());

        // Evening update: RELAPSE -> triggers PARTNER_RELAPSE notification to Bob
        mockMvc.perform(put("/checkin/today")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "RELAPSE",
                                "note", "Slipped after work, being honest"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RELAPSE"))
                .andExpect(jsonPath("$.note").value("Slipped after work, being honest"));

        long relapseNotifs = notificationRepository.findByReceiverOrderByCreatedAtDesc(bob).stream()
                .filter(n -> n.getType() == NotificationType.PARTNER_RELAPSE)
                .count();
        assertEquals(1, relapseNotifs);

        // Editing the note while keeping status == RELAPSE must NOT re-notify Bob
        mockMvc.perform(put("/checkin/today")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "status", "RELAPSE",
                                "note", "Updated reflection note"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value("Updated reflection note"));

        long relapseNotifsAfterEdit = notificationRepository.findByReceiverOrderByCreatedAtDesc(bob).stream()
                .filter(n -> n.getType() == NotificationType.PARTNER_RELAPSE)
                .count();
        assertEquals(1, relapseNotifsAfterEdit, "Note edit without status transition must not re-notify partner");
    }

    @Test
    @DisplayName("SOS: works when unpaired (surfaces recovery plan + crisis hotlines) and tags chat message when paired")
    void testSosUnpairedAndPairedFlow() throws Exception {
        recoveryPlanRepository.save(new RecoveryPlan(
                alice,
                "Stay alcohol-free for 90 days",
                List.of("Take a cold shower", "Go for a brisk walk"),
                List.of("Friday nights"),
                List.of("Sponsor: 555-0199")
        ));

        // Unpaired SOS: 200 with personal plan + crisis fallback resources
        mockMvc.perform(post("/support/sos")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerNotified").value(false))
                .andExpect(jsonPath("$.goal").value("Stay alcohol-free for 90 days"))
                .andExpect(jsonPath("$.copingStrategies", hasSize(2)))
                .andExpect(jsonPath("$.personalContacts[0]").value("Sponsor: 555-0199"))
                .andExpect(jsonPath("$.fallbackResources", hasSize(greaterThan(0))));

        // Paired SOS: notifies Bob, returns plan + hotlines, and chat message exposes senderId + sosAlert
        pairAliceAndBob();

        mockMvc.perform(post("/support/sos")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerNotified").value(true))
                .andExpect(jsonPath("$.message").value("SOS alert sent to your partner"))
                .andExpect(jsonPath("$.copingStrategies", hasSize(2)))
                .andExpect(jsonPath("$.fallbackResources", hasSize(greaterThan(0))));

        mockMvc.perform(get("/messages/conversation/" + alice.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].senderId").value(alice.getId()))
                .andExpect(jsonPath("$[0].sosAlert").value(true));
    }

    @Test
    @DisplayName("SUPPORT REQUEST LOOP: partner reads requester's note and acknowledges it, notifying requester")
    void testSupportRequestReadAndAcknowledgeLoop() throws Exception {
        pairAliceAndBob();

        MvcResult createRes = mockMvc.perform(post("/support/request")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("note", "Strong urges right now, can we chat?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerNotified").value(true))
                .andExpect(jsonPath("$.requestId").isNumber())
                .andReturn();
        long requestId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("requestId").asLong();

        // Bob reads incoming support requests and sees Alice's note
        mockMvc.perform(get("/support/requests/partner")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(requestId))
                .andExpect(jsonPath("$[0].requesterId").value(alice.getId()))
                .andExpect(jsonPath("$[0].note").value("Strong urges right now, can we chat?"))
                .andExpect(jsonPath("$[0].acknowledged").value(false));

        // Bob acknowledges the request
        mockMvc.perform(post("/support/requests/" + requestId + "/acknowledge")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledged").value(true))
                .andExpect(jsonPath("$.acknowledgedAt").isNotEmpty());

        // Alice sees acknowledgement in her own history and received SUPPORT_ACKNOWLEDGED notification
        mockMvc.perform(get("/support/requests/mine")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(requestId))
                .andExpect(jsonPath("$[0].acknowledged").value(true));

        boolean ackNotified = notificationRepository.findByReceiverOrderByCreatedAtDesc(alice).stream()
                .anyMatch(n -> n.getType() == NotificationType.SUPPORT_ACKNOWLEDGED);
        assertTrue(ackNotified, "Requester must receive SUPPORT_ACKNOWLEDGED notification");
    }

    @Test
    @DisplayName("PARTNER LIFECYCLE: notifications on send/accept/unpair plus cancelling a sent request")
    void testPartnerLifecycleNotificationsAndCancel() throws Exception {
        // Alice sends request -> Bob receives PARTNER_REQUEST_RECEIVED
        mockMvc.perform(post("/partner/request/" + bob.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        assertTrue(notificationRepository.findByReceiverOrderByCreatedAtDesc(bob).stream()
                .anyMatch(n -> n.getType() == NotificationType.PARTNER_REQUEST_RECEIVED));

        // Dashboard shows pendingPartnerRequests == 1 for Bob
        mockMvc.perform(get("/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingPartnerRequests").value(1))
                .andExpect(jsonPath("$.unreadNotifications").value(1));

        // Alice cancels the pending request
        MvcResult sentRes = mockMvc.perform(get("/partner/sent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andReturn();
        long sentId = objectMapper.readTree(sentRes.getResponse().getContentAsString()).get(0).get("requestId").asLong();

        mockMvc.perform(delete("/partner/request/" + sentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Partner request cancelled"));

        mockMvc.perform(get("/partner/sent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Re-send and Bob accepts -> Alice receives PARTNER_REQUEST_ACCEPTED
        mockMvc.perform(post("/partner/request/" + bob.getId())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        MvcResult incomingRes = mockMvc.perform(get("/partner/requests")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andReturn();
        long reqId = objectMapper.readTree(incomingRes.getResponse().getContentAsString()).get(0).get("id").asLong();

        mockMvc.perform(post("/partner/accept/" + reqId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk());

        assertTrue(notificationRepository.findByReceiverOrderByCreatedAtDesc(alice).stream()
                .anyMatch(n -> n.getType() == NotificationType.PARTNER_REQUEST_ACCEPTED));

        // Enriched dashboard + non-404 partner status for newly paired partner with no check-ins yet
        mockMvc.perform(get("/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerId").value(bob.getId()))
                .andExpect(jsonPath("$.checkedInToday").value(false));

        mockMvc.perform(get("/partner/checkin/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partnerCheckedInToday").value(false))
                .andExpect(jsonPath("$.daysSinceLastCheckIn").value(nullValue()))
                .andExpect(jsonPath("$.lastCheckInDate").value(nullValue()));

        // Alice unpairs -> Bob receives PARTNER_UNPAIRED
        mockMvc.perform(post("/partner/unpair")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        assertTrue(notificationRepository.findByReceiverOrderByCreatedAtDesc(bob).stream()
                .anyMatch(n -> n.getType() == NotificationType.PARTNER_UNPAIRED));
    }

    @Test
    @DisplayName("INVITE CODE PAIRING: single-use code pairs users without email lookup and cannot be reused")
    void testInviteCodePairingFlow() throws Exception {
        MvcResult inviteRes = mockMvc.perform(post("/partner/invite")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").isString())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn();

        String rawCode = objectMapper.readTree(inviteRes.getResponse().getContentAsString()).get("code").asText();
        assertEquals(8, rawCode.length());

        // Self-redeem is rejected
        mockMvc.perform(post("/partner/invite/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", rawCode))))
                .andExpect(status().isBadRequest());

        // Bob redeems with lowercase + hyphen formatting
        String formatted = rawCode.substring(0, 4).toLowerCase() + "-" + rawCode.substring(4).toLowerCase();
        mockMvc.perform(post("/partner/invite/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", formatted))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(alice.getId()))
                .andExpect(jsonPath("$.name").value("Alice P1"));

        // Alice receives PARTNER_REQUEST_ACCEPTED notification
        assertTrue(notificationRepository.findByReceiverOrderByCreatedAtDesc(alice).stream()
                .anyMatch(n -> n.getType() == NotificationType.PARTNER_REQUEST_ACCEPTED));

        // Code is single-use: even after unpairing, reusing the same code fails with 400
        mockMvc.perform(post("/partner/unpair")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/partner/invite/accept")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("code", rawCode))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid or expired invite code"));
    }

    @Test
    @DisplayName("DISCREET NOTIFICATIONS: preference persists via GET/PUT /notifications/preferences")
    void testDiscreetNotificationPreferencePersistence() throws Exception {
        mockMvc.perform(get("/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discreetNotifications").value(false));

        mockMvc.perform(put("/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("discreetNotifications", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discreetNotifications").value(true));

        MvcResult reloaded = mockMvc.perform(get("/notifications/preferences")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(reloaded.getResponse().getContentAsString());
        assertTrue(json.get("discreetNotifications").asBoolean());
        assertNotNull(json.get("typePreferences").get("PARTNER_REQUEST_RECEIVED"));
        assertFalse(json.get("quietHoursEnabled").asBoolean());
    }
}
