-- V12__p2_sobriety_start_and_pagination_indexes.sql
-- 1. Optional sobriety_start_date on users so clean-day time is tracked
--    separately from daily app check-in consistency streaks.
-- 2. Composite and partial indexes for DB-level notification pagination,
--    unread notification counts/bulk-read, and bounded check-in history queries.

ALTER TABLE users
    ADD COLUMN sobriety_start_date DATE;

CREATE INDEX idx_notifications_receiver_id_desc
    ON notifications (receiver_id, id DESC);

CREATE INDEX idx_notifications_receiver_unread
    ON notifications (receiver_id)
    WHERE read = FALSE;

CREATE INDEX idx_daily_checkins_user_date_desc
    ON daily_checkins (user_id, date DESC);
