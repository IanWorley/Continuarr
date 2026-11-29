# Media server secrets stay on the server, in plain text

## Decision

Continuarr stores the Jellyfin API key, Plex tokens, and Plex Home PINs in plain text in Postgres. It never returns one in an API response, never logs one, and never echoes one in a validation error. Responses report a secret's state instead, such as `apiKeyState` or `tokenState`, and `POST /api/v1/jellyfin/connection/api-key/match` compares a submitted key on the server.

Don't reintroduce encryption at rest or an encryption key variable without a new decision here.

## Why

[#204](https://github.com/IanWorley/Continuarr/pull/204) removed `CONTINUARR_ENCRYPTION_KEY`, reversing [#34](https://github.com/IanWorley/Continuarr/issues/34). The key had to live beside the database on the same host, so it protected little. It also cost a lot: saving a secret answered 503 without the key, and changing the key left every secret unreadable. The real boundary is the API and the logs, because the browser and log files travel further than the database does.

Plain text means a database backup holds every secret. The user backup instructions say so.

## Revisit if

- Continuarr runs where the database and the app don't share a host or an operator, such as a managed Postgres.
- Continuarr gains users other than the single admin, who could read the database without being trusted with the servers.
