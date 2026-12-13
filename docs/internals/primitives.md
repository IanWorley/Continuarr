# Primitives

The building blocks a change should reuse before it adds its own. Read this before you add or change code. Use the existing primitive when it does the job, and read its decisions first. Planned modules that don't exist yet are in [Architecture in `docs/plan.md`](../plan.md#architecture).

A PR that adds or reshapes a primitive, or writes or replaces a decision page, updates this table in the same PR. `python3 scripts/check_primitives.py` runs in CI. It fails when a Spring Modulith module has no row, or when a root or decision path here doesn't exist.

| Primitive | Roots | Decisions | Reuse it for |
|---|---|---|---|
| `mediaproviders` module | `backend/src/main/kotlin/xyz/ianworley/continuarr/mediaproviders` | `docs/internals/media-server-writes-go-through-sync-mode.md`, `docs/internals/secrets-stay-on-the-server.md` | Every call to Plex or Jellyfin. `MediaServer` and the shared types (`ServerItem`, `ServerAccount`, `Duration` positions) are its public API. The adapters and connection stores stay internal. |
| `security` module | `backend/src/main/kotlin/xyz/ianworley/continuarr/security` | `docs/internals/public-routes.md` | Login, logout, CSRF, first-run setup, and the admin account. It exposes no types. |
| `settings` module | `backend/src/main/kotlin/xyz/ianworley/continuarr/settings` | `docs/internals/liquibase-changesets-are-immutable.md` | Reading an app-wide setting with `AppSettings.get<T>` and a key name from `AppSettingKeys`. A new key gets its constant there and a changeset that seeds its row. `get` converts the stored string to `T` with Spring's conversion service. `AppSettings` is an interface, so a caller's test can pass a fake instead of a database. Secrets never go in `app_settings`. |
| `web` module | `backend/src/main/kotlin/xyz/ianworley/continuarr/web` | `docs/internals/public-routes.md` | Serving the SPA and its client-side routes, and redacting request bodies from JSON parse errors. |
| Liquibase changelog | `backend/src/main/resources/db/changelog` | `docs/internals/liquibase-changesets-are-immutable.md` | Every schema change, as a new changeset listed in `db.changelog-master.yaml`. |
| API client | `frontend/src/api` | [] | Every request from the SPA. `apiFetch` adds the CSRF header, the session cookie, and a timeout. Fetchers for paths in the generated `schema.d.ts` call them through `openapi-fetch`, which types the response and still sends through `apiFetch`, so they need no type assertion. |
| Router | `frontend/src/router.tsx` | `docs/internals/public-routes.md` | Every page route, the session redirect to `/login`, and the setup redirect. |
| Shell | `frontend/src/shell` | [] | The signed-in layout: header, icon rail, navigation drawer, and `Icon`. New signed-in pages nest under it. |
| Auth layout | `frontend/src/auth` | [] | The signed-out page frame and the form parts that login and setup share. |
| Settings cards | `frontend/src/settings/cardParts.tsx`, `frontend/src/settings/laterSamples.ts` | [] | The row layout, `FieldRow`, `SectionTitle`, and status `Pill` for a media server's settings card. `CardFooter` puts Test connection beside the card's Save, `LaterButton` is a focusable `aria-disabled` button for an action with no endpoint yet, and `LaterZone` keeps the disabled `LATER_SAMPLES` controls inside a collapsed preview. |
