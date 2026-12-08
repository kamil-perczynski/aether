# aether

Feature toggle service compatible with the [Unleash](https://www.getunleash.io/) SDKs, on
[ktor-batterypack](https://kamil-perczynski.github.io/ktor-batterypack-docs/) 0.0.15-alpha.

## Run

```bash
docker compose up -d postgres
./gradlew run                      # UI at http://localhost:8080 (profile: local)
```

Sign-in goes through the Cognito user pool `dev-kroplowa` (`eu-north-1_SyYIRtySr`). The app reads its secrets from a
gitignored `.env` in the project root:

```bash
COGNITO_CLIENT_SECRET=...          # aws cognito-idp describe-user-pool-client --user-pool-id eu-north-1_SyYIRtySr \
                                   #   --client-id 2srdne4f5vdutrcbuo7p7iucr5 --query UserPoolClient.ClientSecret --output text
OIDC_STATE_ENCRYPTION_KEY=...      # openssl rand -hex 16; keeps in-flight logins valid across restarts
```

Or everything in Docker:

```bash
./gradlew dockerDist
docker compose --profile app up -d --build   # http://localhost:18080
```

## Test

```bash
./gradlew test   # needs Docker (Testcontainers Postgres)
```

`UnleashSdkE2E` creates tokens and toggles through the admin API and reads them back with the official
Unleash Java SDK over real HTTP.

## What's there

- Simple on/off toggles, switched per environment (`development`, `production`).
- API tokens (`client` for server SDKs, `frontend` for browser/mobile SDKs), each scoped to one environment.
  Format matches Unleash: `*:<environment>.<random>`.
- htmx UI: `/` toggles, `/feature.html?name=…` toggle details, `/tokens.html` API tokens.

## Unleash compatibility

| Endpoint | Used by |
|---|---|
| `GET /api/client/features` (ETag / `If-None-Match` → 304) | server SDKs |
| `GET /api/client/features/{name}` | server SDKs |
| `POST /api/client/register`, `POST /api/client/metrics` (accepted, not stored) | server SDKs |
| `GET\|POST /api/frontend`, `POST /api/frontend/client/{register,metrics}` (CORS enabled) | frontend SDKs |

Tokens go in the raw `Authorization` header, as Unleash SDKs send them. Toggles are served with the built-in
`default` strategy, so an enabled toggle is on for everyone.

```js
import { initialize } from "unleash-client";

const unleash = initialize({
  url: "http://localhost:8080/api/",
  appName: "my-app",
  customHeaders: { Authorization: "<client token>" },
});
unleash.on("synchronized", () => unleash.isEnabled("checkout.new-flow"));
```

## Admin API

`/api/admin/features`, `/api/admin/features/{name}/environments/{env}/on|off`, `/api/admin/api-tokens`,
`/api/admin/environments`. See `/swagger-ui.html` (spec: `src/main/resources/static/schema/api.yaml`).

## Sign-in

The UI and admin API need a Cognito login (OIDC authorization code flow with PKCE). After the callback the access token
is kept in an `HttpOnly` `access_token` cookie and verified on every admin request; when it expires the UI sends the
browser back to `/oidc/cognito/login`. `/auth/sign-out` clears it and ends the hosted UI session.

Cognito groups (`cognito:groups`) grant permissions, configured under `authz` in `application.yaml`:

| Group | Permissions |
|---|---|
| `readers` | list toggles and environments |
| `editors` | + create, delete and switch toggles |
| `admins` | + API tokens |

Users outside these groups can sign in but get 403. SDK endpoints keep using API tokens.

Callback and sign-out URLs registered on the app client are for `http://localhost:8080` only, so login does not work on
the Docker Compose port (18080) yet.

| URL | |
|---|---|
| `/actuator/health/readiness` | readiness (DB + disk) |
| `/actuator/prometheus` | metrics |

Env overrides use a **double** underscore: `DATABASE__URL`, `DATABASE__PASSWORD`.
