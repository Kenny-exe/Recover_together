package com.recovertogether.backend.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;

import com.recovertogether.backend.enums.ReminderWindow;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank(message = "Name is required")
    @Column(nullable = false)
    private String name;

    @Email(message = "Invalid email format")
    @NotBlank(message = "Email is required")
    @Column(unique = true, nullable = false)
    private String email;

    @NotBlank(message = "Password is required")
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Column(nullable = false)
    @Size(min=8)
    private String password;

    private LocalDateTime createdAt;

    @Column
    private LocalDateTime lastSeen;

    @Enumerated(EnumType.STRING)
    @Column
    private ReminderWindow reminderWindow = ReminderWindow.ANYTIME;

    public static final String DEFAULT_TIMEZONE = "UTC";

    @Column(nullable = false, length = 64)
    private String timezone = DEFAULT_TIMEZONE;

    /** Optional recovery/sobriety start date (in user's local calendar) for clean-day tracking. */
    @Column
    private LocalDate sobrietyStartDate;

    @Column
    private int failedLoginAttempts = 0;

    @Column
    private LocalDateTime lockoutUntil;

    @Column
    private LocalDateTime tokensInvalidatedBefore;

    /** Global mobile-push switch. In-app notifications are unaffected. */
    @Column(nullable = false)
    private boolean pushNotificationsEnabled = true;

    /** When true, lock-screen FCM pushes replace sensitive details with generic copy. */
    @Column(nullable = false)
    private boolean discreetNotifications = false;

    /** Quiet hours suppress non-SOS push in the user's own timezone. */
    @Column(nullable = false)
    private boolean quietHoursEnabled = false;

    @Column
    private LocalTime quietHoursStart;

    @Column
    private LocalTime quietHoursEnd;

    @PrePersist
    public void prePersist()
    {
        createdAt= LocalDateTime.now();
    }

    public User() {
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword(){return password;}

    public void setPassword(String password){this.password=password;}

    public LocalDateTime getCreatedAt(){return createdAt;}

    public LocalDateTime getLastSeen() {return lastSeen;}

    public void setLastSeen(LocalDateTime lastSeen) {this.lastSeen = lastSeen;}

    public ReminderWindow getReminderWindow() {return reminderWindow;}

    public void setReminderWindow(ReminderWindow reminderWindow) {this.reminderWindow = reminderWindow;}

    public String getTimezone() {return timezone;}

    public void setTimezone(String timezone) {this.timezone = timezone;}

    public LocalDate getSobrietyStartDate() {return sobrietyStartDate;}

    public void setSobrietyStartDate(LocalDate sobrietyStartDate) {this.sobrietyStartDate = sobrietyStartDate;}

    public int getFailedLoginAttempts() { return failedLoginAttempts; }

    public void setFailedLoginAttempts(int failedLoginAttempts) { this.failedLoginAttempts = failedLoginAttempts; }

    public LocalDateTime getLockoutUntil() { return lockoutUntil; }

    public void setLockoutUntil(LocalDateTime lockoutUntil) { this.lockoutUntil = lockoutUntil; }

    public LocalDateTime getTokensInvalidatedBefore() { return tokensInvalidatedBefore; }

    public void setTokensInvalidatedBefore(LocalDateTime tokensInvalidatedBefore) { this.tokensInvalidatedBefore = tokensInvalidatedBefore; }

    public boolean isPushNotificationsEnabled() {return pushNotificationsEnabled;}

    public void setPushNotificationsEnabled(boolean pushNotificationsEnabled) {this.pushNotificationsEnabled = pushNotificationsEnabled;}

    public boolean isDiscreetNotifications() {return discreetNotifications;}

    public void setDiscreetNotifications(boolean discreetNotifications) {this.discreetNotifications = discreetNotifications;}

    public boolean isQuietHoursEnabled() {return quietHoursEnabled;}

    public void setQuietHoursEnabled(boolean quietHoursEnabled) {this.quietHoursEnabled = quietHoursEnabled;}

    public LocalTime getQuietHoursStart() {return quietHoursStart;}

    public void setQuietHoursStart(LocalTime quietHoursStart) {this.quietHoursStart = quietHoursStart;}

    public LocalTime getQuietHoursEnd() {return quietHoursEnd;}

    public void setQuietHoursEnd(LocalTime quietHoursEnd) {this.quietHoursEnd = quietHoursEnd;}
}