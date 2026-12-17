package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.RegisterRequest;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.AuditAction;
import com.recovertogether.backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class UserService {

    private static final int MAX_FAILED_ATTEMPTS = 5;
    private static final int LOCKOUT_MINUTES = 15;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final RefreshTokenService refreshTokenService;
    private final DeviceService deviceService;

    @org.springframework.beans.factory.annotation.Autowired
    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuditLogService auditLogService,
                       RefreshTokenService refreshTokenService,
                       DeviceService deviceService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        this.refreshTokenService = refreshTokenService;
        this.deviceService = deviceService;
    }

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuditLogService auditLogService,
                       RefreshTokenService refreshTokenService) {
        this(userRepository, passwordEncoder, auditLogService, refreshTokenService, null);
    }

    public UserService(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AuditLogService auditLogService) {
        this(userRepository, passwordEncoder, auditLogService, null, null);
    }

    public User register(RegisterRequest request) {
        String normalizedEmail = request.getEmail().trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is already registered");
        }

        User user = new User();
        user.setName(request.getName().trim());
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setTimezone(UserTimeZone.normalizeOrDefault(request.getTimezone()));
        user.setFailedLoginAttempts(0);
        user.setLockoutUntil(null);
        user.setTokensInvalidatedBefore(null);

        User saved = userRepository.save(user);
        auditLogService.log(AuditAction.USER_REGISTERED, saved.getId(), saved.getEmail(), null);
        return saved;
    }

    public User register(User user) {
        if (userRepository.existsByEmail(user.getEmail())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Email is already registered");
        }

        if (user.getTimezone() == null || user.getTimezone().isBlank()) {
            user.setTimezone(User.DEFAULT_TIMEZONE);
        }

        user.setPassword(passwordEncoder.encode(user.getPassword()));
        User saved = userRepository.save(user);
        auditLogService.log(AuditAction.USER_REGISTERED, saved.getId(), saved.getEmail(), null);
        return saved;
    }

    public String login(String email, String password) {
        authenticate(email, password);
        return "Login Successful";
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public User authenticate(String email, String password) {
        String normalizedEmail = email == null ? null : email.trim().toLowerCase(java.util.Locale.ROOT);
        Optional<User> userOpt = normalizedEmail == null || normalizedEmail.isBlank()
                ? Optional.empty()
                : userRepository.findByEmail(normalizedEmail);

        if (userOpt.isEmpty()) {
            auditLogService.log(AuditAction.LOGIN_FAILURE, null, normalizedEmail, "User not found");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        User user = userOpt.get();

        // Check brute-force account lockout
        LocalDateTime now = LocalDateTime.now();
        if (user.getLockoutUntil() != null && user.getLockoutUntil().isAfter(now)) {
            // Locked accounts cannot perform BCrypt password matching while locked
            auditLogService.log(AuditAction.LOGIN_FAILURE, user.getId(), user.getEmail(), "Account locked");
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        // Lockout expired: reset lockout timestamp
        if (user.getLockoutUntil() != null && !user.getLockoutUntil().isAfter(now)) {
            user.setLockoutUntil(null);
            user.setFailedLoginAttempts(0);
        }

        boolean matches = passwordEncoder.matches(password, user.getPassword());
        if (!matches) {
            int attempts = user.getFailedLoginAttempts() + 1;
            user.setFailedLoginAttempts(attempts);

            if (attempts >= MAX_FAILED_ATTEMPTS) {
                user.setLockoutUntil(now.plusMinutes(LOCKOUT_MINUTES));
                userRepository.save(user);
                auditLogService.log(AuditAction.ACCOUNT_LOCKED, user.getId(), user.getEmail(),
                        "Account locked after " + attempts + " failed attempts");
                auditLogService.log(AuditAction.LOGIN_FAILURE, user.getId(), user.getEmail(), "Invalid password");
            } else {
                userRepository.save(user);
                auditLogService.log(AuditAction.LOGIN_FAILURE, user.getId(), user.getEmail(), "Invalid password");
            }

            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }

        // Successful login
        user.setFailedLoginAttempts(0);
        user.setLockoutUntil(null);
        userRepository.save(user);

        auditLogService.log(AuditAction.LOGIN_SUCCESS, user.getId(), user.getEmail(), null);
        return user;
    }

    @Transactional
    public void changePassword(User currentUser, String currentPassword, String newPassword) {
        if (!passwordEncoder.matches(currentPassword, currentUser.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password does not match");
        }

        if (passwordEncoder.matches(newPassword, currentUser.getPassword())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password cannot be the same as current password");
        }

        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "New password must be between 8 and 128 characters");
        }

        currentUser.setPassword(passwordEncoder.encode(newPassword));
        currentUser.setTokensInvalidatedBefore(LocalDateTime.now());
        userRepository.save(currentUser);

        if (refreshTokenService != null) {
            refreshTokenService.revokeAllForUser(currentUser);
        }
        if (deviceService != null) {
            deviceService.deactivateAll(currentUser);
        }

        auditLogService.log(AuditAction.PASSWORD_CHANGED, currentUser.getId(), currentUser.getEmail(), null);
    }

    /**
     * Re-authenticates the caller before an irreversible account deletion.
     *
     * <p>Deletion shares the login lockout counters: five wrong passwords lock
     * the account for 15 minutes, and a locked account cannot attempt a
     * deletion at all. Every denial is audited as
     * {@link AuditAction#ACCOUNT_DELETION_DENIED}.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void verifyPasswordForAccountDeletion(User currentUser, String password) {
        LocalDateTime now = LocalDateTime.now();

        if (currentUser.getLockoutUntil() != null && currentUser.getLockoutUntil().isAfter(now)) {
            auditLogService.log(AuditAction.ACCOUNT_DELETION_DENIED, currentUser.getId(),
                    currentUser.getEmail(), "Account locked");
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many failed attempts. Try again later.");
        }

        boolean lockoutExpired = currentUser.getLockoutUntil() != null;
        if (lockoutExpired) {
            currentUser.setLockoutUntil(null);
            currentUser.setFailedLoginAttempts(0);
        }

        if (!passwordEncoder.matches(password, currentUser.getPassword())) {
            int attempts = currentUser.getFailedLoginAttempts() + 1;
            currentUser.setFailedLoginAttempts(attempts);

            if (attempts >= MAX_FAILED_ATTEMPTS) {
                currentUser.setLockoutUntil(now.plusMinutes(LOCKOUT_MINUTES));
                userRepository.save(currentUser);
                auditLogService.log(AuditAction.ACCOUNT_LOCKED, currentUser.getId(), currentUser.getEmail(),
                        "Account locked after " + attempts + " failed attempts");
            } else {
                userRepository.save(currentUser);
            }

            auditLogService.log(AuditAction.ACCOUNT_DELETION_DENIED, currentUser.getId(),
                    currentUser.getEmail(), "Invalid password");
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password does not match");
        }

        // Successful re-authentication clears any stale failure state.
        if (currentUser.getFailedLoginAttempts() != 0 || lockoutExpired) {
            currentUser.setFailedLoginAttempts(0);
            currentUser.setLockoutUntil(null);
            userRepository.save(currentUser);
        }
    }

    /**
     * Re-authenticates the caller before changing their login email.
     * Shares the login lockout counters so a stolen access token cannot
     * brute-force the password or hijack the account via an email swap.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void verifyPasswordForEmailChange(User currentUser, String currentPassword) {
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Current password is required to change email");
        }

        LocalDateTime now = LocalDateTime.now();

        if (currentUser.getLockoutUntil() != null && currentUser.getLockoutUntil().isAfter(now)) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "Too many failed attempts. Try again later.");
        }

        boolean lockoutExpired = currentUser.getLockoutUntil() != null;
        if (lockoutExpired) {
            currentUser.setLockoutUntil(null);
            currentUser.setFailedLoginAttempts(0);
        }

        if (!passwordEncoder.matches(currentPassword, currentUser.getPassword())) {
            int attempts = currentUser.getFailedLoginAttempts() + 1;
            currentUser.setFailedLoginAttempts(attempts);

            if (attempts >= MAX_FAILED_ATTEMPTS) {
                currentUser.setLockoutUntil(now.plusMinutes(LOCKOUT_MINUTES));
                userRepository.save(currentUser);
                auditLogService.log(AuditAction.ACCOUNT_LOCKED, currentUser.getId(), currentUser.getEmail(),
                        "Account locked after " + attempts + " failed attempts");
            } else {
                userRepository.save(currentUser);
            }

            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Current password does not match");
        }

        if (currentUser.getFailedLoginAttempts() != 0 || lockoutExpired) {
            currentUser.setFailedLoginAttempts(0);
            currentUser.setLockoutUntil(null);
            userRepository.save(currentUser);
        }
    }
}