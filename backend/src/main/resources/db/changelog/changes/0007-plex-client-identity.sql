--liquibase formatted sql

-- The X-Plex-* headers Continuarr sends plex.tv to identify itself. plex.tv knows an install by its client ID,
-- so each install generates its own once, here, and nothing may change it afterwards.

--changeset ianworley:0007-plex-client-identity
INSERT INTO app_settings (config_key, config_value)
VALUES ('continuarr.plex-tv.client-id', gen_random_uuid()::text),
       ('continuarr.plex-tv.product', 'Continuarr'),
       ('continuarr.plex-tv.version', '0.0.1-SNAPSHOT'),
       ('continuarr.plex-tv.platform', 'Linux'),
       ('continuarr.plex-tv.device', 'Docker'),
       ('continuarr.plex-tv.device-name', 'Continuarr')
ON CONFLICT (config_key) DO NOTHING;
--rollback DELETE FROM app_settings WHERE config_key IN ('continuarr.plex-tv.client-id', 'continuarr.plex-tv.product', 'continuarr.plex-tv.version', 'continuarr.plex-tv.platform', 'continuarr.plex-tv.device', 'continuarr.plex-tv.device-name');
