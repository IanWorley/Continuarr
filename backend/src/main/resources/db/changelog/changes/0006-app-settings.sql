--liquibase formatted sql

-- Application settings, one string value per key. Kotlin parses each value through its AppSettingKey in
-- settings/AppSettingKeys.kt, and each seeded config_key must equal a key's name there. Never holds secrets.
-- The seed runs once; after that the row is the source of truth.

--changeset ianworley:0006-app-settings
CREATE TABLE app_settings
(
  id           BIGINT GENERATED ALWAYS AS IDENTITY,
  config_key   TEXT NOT NULL,
  config_value TEXT NOT NULL,
  updated_at   TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  PRIMARY KEY (id),
  CONSTRAINT app_settings_config_key_key UNIQUE (config_key)
);
INSERT INTO app_settings (config_key, config_value)
VALUES ('continuarr.plex-tv.base-url', 'https://plex.tv')
ON CONFLICT (config_key) DO NOTHING;
--rollback DROP TABLE app_settings;
