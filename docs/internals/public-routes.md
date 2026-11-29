# The public routes stay fixed

## Decision

Don't add a `permitAll` to `SecurityConfig.kt`, and don't add a server path outside `/api`, `/actuator`, `/error`, and `/v3` without Ian's approval. The routes that answer without a session are the ones in [Security in `docs/plan.md`](../plan.md#security): actuator health, `GET /api/csrf`, `GET` and `POST /api/setup`, login and logout, and the SPA's pages and assets.

## Why

The SPA route matcher serves `index.html` for any `GET` with no file extension outside those prefixes, and it answers without a session so the login and setup pages can load. A new controller mapped outside `/api` lands in that public space and skips authentication without anyone writing `permitAll`. Keeping REST under `/api`, where every path needs a session by default, is what keeps the protected surface easy to check.

Auth and security changes are the high risk tier in [`AGENTS.md`](../../AGENTS.md#open-a-pr), so they always wait for Ian.

## Revisit if

- Continuarr adds per-user logins or an API token for other tools, which need new public endpoints by design.
- The SPA moves to its own origin, so the backend serves no pages.
