-- V11__p1_recovery_workflow_enhancements.sql
-- 1. Discreet lock-screen push notification preference on users.
-- 2. Support-request acknowledgement state + query indexes so partners can read
--    and acknowledge incoming requests.
-- 3. Privacy-friendly single-use partner invite codes (ON DELETE CASCADE).
-- 4. Align CHECK constraints for new NotificationType and AuditAction values.

ALTER TABLE users
    ADD COLUMN discreet_notifications BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE support_requests
    ADD COLUMN acknowledged BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN acknowledged_at TIMESTAMP;

CREATE INDEX idx_support_requests_partner_created
    ON support_requests (partner_id, created_at DESC)
    WHERE partner_id IS NOT NULL;

CREATE INDEX idx_support_requests_user_created
    ON support_requests (user_id, created_at DESC);

CREATE TABLE partner_invite_codes (
    id BIGSERIAL PRIMARY KEY,
    creator_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code VARCHAR(16) NOT NULL UNIQUE,
    expires_at TIMESTAMP NOT NULL,
    used BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL
);

CREATE INDEX idx_partner_invite_codes_creator_active
    ON partner_invite_codes (creator_id)
    WHERE used = FALSE;

ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications ADD CONSTRAINT notifications_type_check
    CHECK (type IN (
        'NEW_MESSAGE', 'SOS_ALERT', 'PARTNER_RELAPSE', 'MISSED_CHECKIN',
        'ACHIEVEMENT_UNLOCKED', 'PARTNER_ACHIEVEMENT', 'DAILY_CHECKIN_REMINDER',
        'SUPPORT_REQUEST', 'PARTNER_REQUEST_RECEIVED', 'PARTNER_REQUEST_ACCEPTED',
        'PARTNER_UNPAIRED', 'SUPPORT_ACKNOWLEDGED'
    ));

-- Drop unnamed inline CHECK constraint on notification_preferences dynamically
-- and recreate with a stable name matching all NotificationType values.
DO $$
DECLARE
    chk RECORD;
BEGIN
    FOR chk IN
        SELECT c.conname
        FROM pg_constraint c
        JOIN pg_class t ON t.oid = c.conrelid
        JOIN pg_namespace n ON n.oid = t.relnamespace
        WHERE c.contype = 'c'
          AND n.nspname = current_schema()
          AND t.relname = 'notification_preferences'
    LOOP
        EXECUTE format('ALTER TABLE notification_preferences DROP CONSTRAINT %I', chk.conname);
    END LOOP;
END $$;

ALTER TABLE notification_preferences ADD CONSTRAINT notification_preferences_type_check
    CHECK (notification_type IN (
        'NEW_MESSAGE', 'SOS_ALERT', 'PARTNER_RELAPSE', 'MISSED_CHECKIN',
        'ACHIEVEMENT_UNLOCKED', 'PARTNER_ACHIEVEMENT', 'DAILY_CHECKIN_REMINDER',
        'SUPPORT_REQUEST', 'PARTNER_REQUEST_RECEIVED', 'PARTNER_REQUEST_ACCEPTED',
        'PARTNER_UNPAIRED', 'SUPPORT_ACKNOWLEDGED'
    ));

ALTER TABLE audit_logs DROP CONSTRAINT IF EXISTS audit_logs_action_check;
ALTER TABLE audit_logs ADD CONSTRAINT audit_logs_action_check
    CHECK (action IN (
        'LOGIN_SUCCESS', 'LOGIN_FAILURE', 'USER_REGISTERED', 'ACCOUNT_DELETED',
        'PARTNER_REQUEST_SENT', 'PARTNER_REQUEST_ACCEPTED', 'PARTNER_REQUEST_REJECTED',
        'PARTNER_REQUEST_CANCELLED', 'PARTNER_INVITE_CREATED',
        'PARTNER_UNPAIRED', 'SUPPORT_REQUEST_CREATED', 'SOS_TRIGGERED',
        'LOGOUT', 'PASSWORD_CHANGED', 'ACCOUNT_LOCKED', 'PROFILE_UPDATED',
        'PASSWORD_RESET', 'ACCOUNT_DELETION_DENIED'
    ));
