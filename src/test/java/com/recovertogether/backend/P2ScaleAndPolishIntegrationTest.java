package com.recovertogether.backend;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.recovertogether.backend.entity.DailyCheckIn;
import com.recovertogether.backend.entity.Notification;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.entity.UserDevice;
import com.recovertogether.backend.enums.CheckInStatus;
import com.recovertogether.backend.enums.DevicePlatform;
import com.recovertogether.backend.enums.NotificationType;
import com.recovertogether.backend.repository.DailyCheckInRepository;
import com.recovertogether.backend.repository.NotificationRepository;
import com.recovertogether.backend.repository.UserDeviceRepository;
import com.recovertogether.backend.repository.UserRepository;
import com.recovertogether.backend.service.AfterCommitDispatcher;
import com.recovertogether.backend.service.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end real-database regression coverage for P2 scale & polish features:
 * sobrietyStartDate + cleanDays separation, weekly report status breakdown,
 * DB-level notification pagination & bulk read-all, after-commit rollback
 * suppression + async executor, and logout/password-change push-device cleanup.
 */
@SpringBootTest
@AutoConfigureMockMvc
class P2ScaleAndPolishIntegrationTest {

    private static final String PASSWORD = "Password123!";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DailyCheckInRepository dailyCheckInRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private UserDeviceRepository userDeviceRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private AfterCommitDispatcher afterCommitDispatcher;

    @Autowired
    @Qualifier("sideEffectTaskExecutor")
    private Executor sideEffectTaskExecutor;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User alice;
    private String aliceToken;

    @BeforeEach
    void setUp() {
        String suffix = System.nanoTime() + "";
        alice = new User();
        alice.setName("Alice P2");
        alice.setEmail("p2_alice_" + suffix + "@example.com");
        alice.setPassword(passwordEncoder.encode(PASSWORD));
        alice.setTimezone("UTC");
        alice = userRepository.save(alice);
        aliceToken = jwtService.generateToken(alice);
    }

    @AfterEach
    void tearDown() {
        if (alice == null || alice.getId() == null) {
            return;
        }
        Long id = alice.getId();
        jdbcTemplate.update("DELETE FROM user_devices WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM notifications WHERE receiver_id = ?", id);
        jdbcTemplate.update("DELETE FROM daily_checkins WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM refresh_tokens WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM audit_logs WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM users WHERE id = ?", id);
    }

    @Test
    @DisplayName("SOBRIETY START DATE & CLEAN DAYS: rejects future date, tracks cleanDays separately from check-in streak")
    void testSobrietyStartDateAndCleanDays() throws Exception {
        LocalDate utcToday = LocalDate.now(java.time.ZoneOffset.UTC);

        // Future date rejected with 400
        mockMvc.perform(put("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice P2",
                                "email", alice.getEmail(),
                                "sobrietyStartDate", utcToday.plusDays(2).toString()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Sobriety start date cannot be in the future"));

        // Set sobrietyStartDate to 30 days ago
        LocalDate thirtyDaysAgo = utcToday.minusDays(30);
        mockMvc.perform(put("/users/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "name", "Alice P2",
                                "email", alice.getEmail(),
                                "sobrietyStartDate", thirtyDaysAgo.toString()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sobrietyStartDate").value(thirtyDaysAgo.toString()));

        // No check-ins yet -> currentStreak=0, cleanDays=30
        mockMvc.perform(get("/checkin/streak")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentStreak").value(0))
                .andExpect(jsonPath("$.cleanDays").value(30));

        // Missed yesterday (checked in 2 days ago + today) -> currentStreak=1, cleanDays still 30
        saveCheckIn(utcToday.minusDays(2), CheckInStatus.SUCCESS);
        saveCheckIn(utcToday, CheckInStatus.STRUGGLING);

        mockMvc.perform(get("/dashboard")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentStreak").value(1))
                .andExpect(jsonPath("$.cleanDays").value(30));
    }

    @Test
    @DisplayName("WEEKLY REPORT: returns per-status counts and breakdown map alongside legacy totals")
    void testWeeklyReportPerStatusBreakdown() throws Exception {
        LocalDate utcToday = LocalDate.now(java.time.ZoneOffset.UTC);
        saveCheckIn(utcToday.minusDays(3), CheckInStatus.SUCCESS);
        saveCheckIn(utcToday.minusDays(2), CheckInStatus.STRUGGLING);
        saveCheckIn(utcToday.minusDays(1), CheckInStatus.STRONG_URGE);
        saveCheckIn(utcToday, CheckInStatus.RELAPSE);

        mockMvc.perform(get("/checkin/weekly-report")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCheckIns").value(4))
                .andExpect(jsonPath("$.successDays").value(3))
                .andExpect(jsonPath("$.relapseDays").value(1))
                .andExpect(jsonPath("$.strugglingDays").value(1))
                .andExpect(jsonPath("$.strongUrgeDays").value(1))
                .andExpect(jsonPath("$.needSupportDays").value(0))
                .andExpect(jsonPath("$.cleanDays").value(0))
                .andExpect(jsonPath("$.statusBreakdown.SUCCESS").value(1))
                .andExpect(jsonPath("$.statusBreakdown.STRUGGLING").value(1))
                .andExpect(jsonPath("$.statusBreakdown.STRONG_URGE").value(1))
                .andExpect(jsonPath("$.statusBreakdown.RELAPSE").value(1));
    }

    @Test
    @DisplayName("NOTIFICATION PAGINATION & BULK READ-ALL: pages strictly by id DESC and marks all read in one update")
    void testNotificationDbPaginationAndBulkReadAll() throws Exception {
        List<Long> ids = new ArrayList<>();
        for (int i = 1; i <= 12; i++) {
            Notification n = new Notification();
            n.setReceiver(alice);
            n.setType(NotificationType.DAILY_CHECKIN_REMINDER);
            n.setMessage("Reminder #" + i);
            ids.add(notificationRepository.save(n).getId());
        }

        // First page of 5: newest 5 strictly by id DESC
        MvcResult page1Res = mockMvc.perform(get("/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .param("limit", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andReturn();
        JsonNode page1 = objectMapper.readTree(page1Res.getResponse().getContentAsString());
        assertEquals(ids.get(11), page1.get(0).get("id").asLong());
        assertEquals(ids.get(7), page1.get(4).get("id").asLong());

        // Second page using beforeId = smallest id on page 1
        long cursor = page1.get(4).get("id").asLong();
        MvcResult page2Res = mockMvc.perform(get("/notifications")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .param("limit", "5")
                        .param("beforeId", String.valueOf(cursor)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(5)))
                .andReturn();
        JsonNode page2 = objectMapper.readTree(page2Res.getResponse().getContentAsString());
        assertEquals(ids.get(6), page2.get(0).get("id").asLong());
        assertEquals(ids.get(2), page2.get(4).get("id").asLong());

        // Bulk read-all
        mockMvc.perform(put("/notifications/read-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/notifications/unread-count")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(0));
    }

    @Test
    @DisplayName("AFTER-COMMIT DISPATCH: rolled-back transaction suppresses side-effect; committed runs; async runs off-thread")
    void testAfterCommitRollbackSuppressionAndAsyncPool() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);

        // Rolled-back transaction must NOT invoke the callback
        transactionTemplate.executeWithoutResult(status -> {
            afterCommitDispatcher.runAfterCommit(counter::incrementAndGet);
            status.setRollbackOnly();
        });
        assertEquals(0, counter.get(), "Rolled-back transaction must never emit post-commit side-effects");

        // Committed transaction MUST invoke the callback
        transactionTemplate.executeWithoutResult(status ->
                afterCommitDispatcher.runAfterCommit(counter::incrementAndGet));
        assertEquals(1, counter.get(), "Committed transaction must invoke post-commit side-effect");

        // Async-enabled dispatcher runs on the side-effect-* thread pool
        AfterCommitDispatcher asyncDispatcher = new AfterCommitDispatcher(sideEffectTaskExecutor, true);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> threadName = new AtomicReference<>();
        asyncDispatcher.runAfterCommit(() -> {
            threadName.set(Thread.currentThread().getName());
            latch.countDown();
        });
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Async task should complete promptly");
        assertTrue(threadName.get().startsWith("side-effect-"),
                "Expected side-effect-* worker thread, got: " + threadName.get());
    }

    @Test
    @DisplayName("DEVICE LIFECYCLE: logout deactivates only the specified device; password change deactivates all")
    void testLogoutAndPasswordChangeDeviceDeactivation() throws Exception {
        String suffix = System.nanoTime() + "";
        String phoneToken = "phone-fcm-" + suffix;
        String tabletToken = "tablet-fcm-" + suffix;

        registerDevice(phoneToken, "Phone");
        registerDevice(tabletToken, "Tablet");

        // Logout with phoneToken deactivates only phone; tablet remains active
        mockMvc.perform(post("/auth/logout")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("deviceToken", phoneToken))))
                .andExpect(status().isOk());

        assertFalse(userDeviceRepository.findByToken(phoneToken).orElseThrow().isActive());
        assertTrue(userDeviceRepository.findByToken(tabletToken).orElseThrow().isActive());

        // Password change deactivates all remaining devices
        mockMvc.perform(post("/users/change-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "currentPassword", PASSWORD,
                                "newPassword", "BrandNewPass456!"))))
                .andExpect(status().isOk());

        assertFalse(userDeviceRepository.findByToken(tabletToken).orElseThrow().isActive());
    }

    private void saveCheckIn(LocalDate date, CheckInStatus status) {
        DailyCheckIn checkIn = new DailyCheckIn();
        checkIn.setUser(alice);
        checkIn.setDate(date);
        checkIn.setStatus(status);
        dailyCheckInRepository.save(checkIn);
    }

    private void registerDevice(String token, String name) {
        UserDevice device = new UserDevice();
        device.setUser(alice);
        device.setPlatform(DevicePlatform.ANDROID);
        device.setToken(token);
        device.setDeviceName(name);
        device.setActive(true);
        userDeviceRepository.save(device);
    }
}
