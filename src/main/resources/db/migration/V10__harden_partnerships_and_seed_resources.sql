-- V10__harden_partnerships_and_seed_resources.sql
-- 1. Enforce partial unique indexes on accepted partnerships per sender/receiver
--    as a database-level backstop alongside deterministic row locking in
--    PartnerRequestService.acceptRequest.
-- 2. Seed baseline active crisis, hotline, and peer support group resources so
--    fresh deployments never serve an empty directory or empty unpaired fallback.

CREATE UNIQUE INDEX IF NOT EXISTS ux_partner_requests_accepted_sender
    ON partner_requests (sender_id)
    WHERE status = 'ACCEPTED';

CREATE UNIQUE INDEX IF NOT EXISTS ux_partner_requests_accepted_receiver
    ON partner_requests (receiver_id)
    WHERE status = 'ACCEPTED';

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    '988 Suicide & Crisis Lifeline',
    'Free, confidential 24/7 crisis support by call or text in the United States and Canada.',
    'CRISIS',
    '988',
    'https://988lifeline.org',
    NULL,
    '24/7',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = '988 Suicide & Crisis Lifeline'
);

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    'Find A Helpline (International)',
    'Global directory of free, confidential crisis and mental-health helplines across 130+ countries.',
    'CRISIS',
    NULL,
    'https://findahelpline.com',
    NULL,
    '24/7',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = 'Find A Helpline (International)'
);

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    'SAMHSA National Helpline',
    'Free, confidential 24/7 treatment referral and information service for substance use and mental health.',
    'HOTLINE',
    '1-800-662-4357',
    'https://www.samhsa.gov/find-help/national-helpline',
    NULL,
    '24/7',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = 'SAMHSA National Helpline'
);

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    'SMART Recovery',
    'Science-based mutual support groups and self-empowering tools for overcoming addictive behaviors.',
    'SUPPORT_GROUP',
    NULL,
    'https://smartrecovery.org',
    NULL,
    'Online and local meetings',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = 'SMART Recovery'
);

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    'Alcoholics Anonymous (AA)',
    'Peer-led fellowship offering in-person and online meetings worldwide for alcohol recovery.',
    'SUPPORT_GROUP',
    NULL,
    'https://www.aa.org',
    NULL,
    '24/7 online and local meetings',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = 'Alcoholics Anonymous (AA)'
);

INSERT INTO recovery_resources (name, description, category, contact_number, website_url, email, operating_hours, active, created_at, updated_at)
SELECT
    'Narcotics Anonymous (NA)',
    'Global community-based peer support network for people recovering from substance addiction.',
    'SUPPORT_GROUP',
    NULL,
    'https://www.na.org',
    NULL,
    '24/7 online and local meetings',
    TRUE,
    NOW(),
    NOW()
WHERE NOT EXISTS (
    SELECT 1 FROM recovery_resources WHERE name = 'Narcotics Anonymous (NA)'
);
