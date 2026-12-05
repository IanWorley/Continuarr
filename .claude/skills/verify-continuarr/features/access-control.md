# Access control

Everything on the backend requires a session except the health endpoint, `/api/csrf` and `/api/setup` with any method, `POST /api/login`, `POST /api/logout`, and the SPA. For the SPA that means a `GET` of `/index.html`, of `/assets/**`, or of a path with no file extension whose first segment isn't `api`, `actuator`, `error`, or `v3`. Every state-changing request, meaning any method other than `GET`, `HEAD`, `OPTIONS`, or `TRACE`, also needs the CSRF token, sent back in the `X-XSRF-TOKEN` header. That includes login and logout, and the CSRF check runs before the session check. [Security in `docs/plan.md`](../../../../docs/plan.md#security) is the source for these rules.

## Sub-features

- `access-public` answers the public endpoints without a session. A missing file under `/assets/**` answers `404`, but any other path with a file extension, such as `http://localhost:8080/favicon.ico`, answers `401`.
- `access-protected` answers `401` to any other request without a session, including unknown `/api` paths.
- `access-csrf` rejects a state-changing request without the CSRF header with `403`, such as `POST /api/setup`, `POST /api/login`, `POST /api/logout`, or `PUT /api/v1/jellyfin/connection`.

## How to get to it (user POV)

- Call the backend on `http://localhost:8080` with `curl`, as a script or an API client would.

## Driving it with control.sh

Preconditions:

- `control.sh doctor` passes. The rules hold with or without an admin, except **Setup status** and **CSRF accepted**, which need a launch with no admin yet. Drive them before `first-run-setup`.

- **Health.** Run `curl -s -w ' %{http_code}\n' http://localhost:8080/actuator/health`. It prints `{"groups":["liveness","readiness"],"status":"UP"} 200`.
- **Setup status.** Run `curl -s -w ' %{http_code}\n' http://localhost:8080/api/setup`. It prints `{"required":true} 200` on a fresh launch.
- **SPA.** Run `curl -s -w ' %{http_code}\n' http://localhost:8080/people/123`. It prints the stand-in page titled `Continuarr test SPA` and `200`. The same `curl` with `-o /dev/null` prints `404` for `http://localhost:8080/assets/missing.js` and `401` for `http://localhost:8080/missing.js`.
- **Protected.** Run `curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/v3/api-docs` and the same for `/api/v1/anything`. Both print `401`.
- **CSRF.** Run `curl -s -o /dev/null -w '%{http_code}\n' -H 'Content-Type: application/json' -d '{"token":"x","username":"a","password":"12345678"}' http://localhost:8080/api/setup`. It prints `403`.
- **CSRF accepted.** This step needs a fresh launch, because with an admin the endpoint answers `409` first. Fetch the token with `curl -s -c cookies.txt http://localhost:8080/api/csrf`. Then run `curl -s -o /dev/null -w '%{http_code}\n' -b cookies.txt -H "X-XSRF-TOKEN: $(awk '$6 == "XSRF-TOKEN" { print $7 }' cookies.txt)" -H 'Content-Type: application/json' -d "{\"token\":\"$(.claude/skills/verify-continuarr/scripts/control.sh token)\",\"username\":\" \",\"password\":\"12345678\"}" http://localhost:8080/api/setup`. It prints `400`. The real setup token gets past the token check and the blank username fails validation, so the `400` proves the request passed the CSRF check. A wrong token prints `403` and proves nothing.
- **Login and logout without CSRF.** Run `curl -s -o /dev/null -w '%{http_code}\n' -d 'username=admin&password=wrong' http://localhost:8080/api/login`, then `curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8080/api/logout`, then `curl -s -o /dev/null -w '%{http_code}\n' -X PUT -H 'Content-Type: application/json' -d '{}' http://localhost:8080/api/v1/jellyfin/connection`. Each prints `403`.
- **Login and logout with CSRF.** Fetch the token with `curl -s -c cookies.txt http://localhost:8080/api/csrf`. Run `curl -s -o /dev/null -w '%{http_code}\n' -b cookies.txt -H "X-XSRF-TOKEN: $(awk '$6 == "XSRF-TOKEN" { print $7 }' cookies.txt)" -d 'username=admin&password=wrong' http://localhost:8080/api/login`. It prints `401`, so login answered without a session. Run `curl -s -o /dev/null -w '%{http_code}\n' -b cookies.txt -H "X-XSRF-TOKEN: $(awk '$6 == "XSRF-TOKEN" { print $7 }' cookies.txt)" -X POST http://localhost:8080/api/logout`. It prints `204`, so logout answers without a session too.

## Gotchas

- Port `8080` under `bootTestRun` serves a stand-in `index.html` titled `Continuarr test SPA`, not the real frontend. Drive the UI on `5173`. Only `docker compose up` serves the built frontend from the backend.
- Keep `cookies.txt` in a scratch directory and delete it afterward. It holds a session cookie once you sign in with it.
