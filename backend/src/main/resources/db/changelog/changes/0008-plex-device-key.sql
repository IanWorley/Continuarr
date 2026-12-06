--liquibase formatted sql

-- The device key Continuarr signs plex.tv requests with, and its current plex.tv JWT. The app inserts
-- the one row at startup when it's missing, because Postgres can't generate Ed25519 keys.

--changeset ianworley:0008-plex-device-key
CREATE TABLE plex_device_key
(
  id                     SMALLINT NOT NULL CHECK (id = 1),
  private_key            TEXT NOT NULL,
  public_jwk             TEXT NOT NULL,
  plex_tv_jwt            TEXT,
  plex_tv_jwt_expires_at TIMESTAMP WITH TIME ZONE,
  created_at             TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  PRIMARY KEY (id)
);
--rollback DROP TABLE plex_device_key;
