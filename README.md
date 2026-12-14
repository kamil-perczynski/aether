# Aether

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

To sign in through authentik instead, add the `authentik` profile (`application-authentik.yaml`) and its settings:

```bash
APP_PROFILES=local,authentik
OIDC_ISSUER=https://id.example.com/application/o/aether/   # with the trailing slash
OIDC_CLIENT_SECRET=...             # authentik: Applications → Providers → aether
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

- Toggles switched on and off per environment (`development`, `production`).
- Activation strategies per environment, as in Unleash: `flexibleRollout` (gradual rollout with stickiness and
  group), `default` (everyone), `userWithId`, `remoteAddress` (IPs and CIDR ranges) and `applicationHostname`. Each
  can have constraints (`IN`, `NOT_IN`, `STR_*`, `NUM_*`, `DATE_*`, `SEMVER_*`, inverted, case-insensitive) and its
  own variants, and can be made inactive. A toggle is on when any active strategy matches; with no strategies it is
  on for everyone. Segments and custom strategies aren't supported.
- Variants per environment: fixed or evenly split weights (out of 1000, like Unleash), stickiness, `string`/`json`/
  `csv`/`number` payloads and overrides that pin contexts to a variant. Variants of the matching strategy win.
- API tokens (`client` for server SDKs, `frontend` for browser/mobile SDKs), each scoped to one environment.
  Format matches Unleash: `*:<environment>.<random>`.
- Environments: create, change type and order, delete. New environments start with every toggle off. Names are
  fixed because API tokens embed them, and an environment that still has tokens can't be deleted.
- Playground (`/playground.html`): evaluate toggles for a context in chosen environments, from a form or raw JSON. It
  shows the result and variant per environment, why each strategy and constraint matched or not, the raw request and
  response, and the same context as a frontend API `curl`. API: `POST /api/admin/playground` (needs `feature:read`).
- Toggle lifecycle: edit description, type, stale flag and impression data; archiving instead of deleting (SDKs then
  see the toggle as unknown, which is off), with restore and permanent delete under `/archive.html`. Archived names
  stay reserved.
- Usage from SDK metrics: `/client/register` and `/client/metrics` (server and frontend SDKs) are stored as hourly
  counts per toggle, environment and app, kept `metrics.retentionDays` (30). The toggle page shows evaluations over
  24 hours and 7 days, variant counts and the apps using it; the list marks toggles nobody evaluated for 30 days.
- Audit log (`/audit.html`, `GET /api/admin/audit`): every change to toggles, environments and API tokens, with who
  made it (preferred username from the identity provider), the environment and before/after snapshots. Token secrets are never
  recorded. The toggle page shows its own history.
- Unleash-compatible export and import (`/api/admin/features-batch/{export,validate,import}`, buttons on the toggle
  list). Files from Unleash's own export import as-is: toggles are created or updated, and in the target environment
  strategies, variants and on/off state are replaced. All or nothing; validate first to see what changes. Tags,
  context fields and dependencies are skipped with a warning; segments and custom strategies are rejected.
- Permissions playground (`/permissions.html`, `POST /api/admin/permissions/evaluate`, needs `permission:read`): enter
  OIDC groups (defaults to yours) and see a matrix of allowed and denied actions per environment, plus global ones,
  with the permission and group behind each answer or the permission that would allow it. It uses the same rules as
  the API checks.
- htmx UI: `/` toggles, `/feature.html?name=…` toggle details, `/playground.html` playground, `/environments.html`
  environments, `/tokens.html` API tokens, `/login.html` sign-in. ⌘K / Ctrl+K opens a command palette over pages, actions, toggles and environments.

## Unleash compatibility

| Endpoint | Used by |
|---|---|
| `GET /api/client/features` (ETag / `If-None-Match` → 304) | server SDKs |
| `GET /api/client/features/{name}` | server SDKs |
| `POST /api/client/register`, `POST /api/client/metrics` (accepted, not stored) | server SDKs |
| `GET\|POST /api/frontend`, `POST /api/frontend/client/{register,metrics}` (CORS enabled) | frontend SDKs |

SDK reads are served from memory: the active toggles are loaded once per change into a snapshot, each environment's
`/api/client/features` payload and ETag are serialized once per snapshot, and token lookups (unknown secrets included)
are cached. A poll with an unchanged ETag doesn't touch the database. Changes made through an instance apply to its
next poll; `cache.snapshotTtlMs` (10 s) bounds how stale other instances can be, and revoking a token evicts it at once
on the instance that revoked it (others within `cache.apiTokenTtlMs`, 30 s). Hit and miss counts are exported as
`cache_gets_total{cache="aether.feature.snapshot|aether.api.token|aether.client.payload"}` on `/actuator/prometheus`. Admins can
clear an instance's caches from the user menu (`POST /api/admin/caches/clear`, needs `cache:clear`, audited).

Tokens go in the raw `Authorization` header, as Unleash SDKs send them. Server SDKs get the strategies,
constraints and variants and evaluate them; a toggle without strategies is sent with the built-in `default`
strategy. The frontend API evaluates for the SDK: the context comes from query parameters (`userId`, `sessionId`,
`remoteAddress`, `appName`, `currentTime`, `properties[name]=value`) or a POST body `{"context": {...}}`, and the
remote address defaults to the caller's IP. Evaluation uses the SDKs' MurmurHash3 bucketing, so a user gets the same
answer from both; `UnleashSdkE2E` checks that against the Unleash Java SDK.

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

`/api/admin/features`, `/api/admin/features/{name}/environments/{env}/on|off`,
`/api/admin/features/{name}/environments/{env}/strategies[/{id}]`, `/api/admin/features/{name}/environments/{env}/variants`,
`PATCH|DELETE /api/admin/features/{name}`, `/api/admin/features/{name}/restore`, `/api/admin/features/{name}/usage`,
`/api/admin/archive[/{name}]`, `/api/admin/audit`, `/api/admin/features-batch/{export,validate,import}`,
`/api/admin/api-tokens`, `/api/admin/environments`, `/api/me`. See `/swagger-ui.html` (spec: `src/main/resources/static/schema/api.yaml`).

## Sign-in

The UI and admin API need an OIDC login (authorization code flow with PKCE) through Cognito (`application.yaml`) or
authentik (the `authentik` profile). After the callback the access token is kept in an `HttpOnly` `access_token` cookie
and verified on every admin request; the ID token is kept in an `id_token` cookie sent only to `/auth/sign-out`. Signed
out or expired, the UI shows `/login.html`, whose button goes through `/auth/sign-in` to `/oidc/<oidc.name>/login`.
`/auth/sign-out` clears the cookies and ends the identity provider session, which sends the browser back to
`/oidc/<oidc.name>/logout`:

| `oidc.logoutStyle` | Logout |
|---|---|
| `COGNITO` | `oidc.logoutUrl` (the hosted UI `/logout`) with `client_id` and `logout_uri` |
| `END_SESSION` | the discovered `end_session_endpoint` with `client_id`, and `id_token_hint` and `post_logout_redirect_uri` when the ID token is known |

The identity provider must allow `<host>/oidc/<oidc.name>/callback` as a redirect URI and `<host>/oidc/<oidc.name>/logout`
as a logout URI, where `<host>` is what the browser used (`X-Forwarded-*` behind a proxy) unless
`oidc.signOutRedirectUri` is set.

`GET /api/me` (the user menu in the header) returns the profile from the discovered userinfo endpoint, called with the
access token, plus the groups and permissions from the token.

The token's groups claim (`authz.jwt.groupsClaim`) grants permissions, configured under `authz`. Cognito groups come
from `cognito:groups` (`application.yaml`), authentik roles assigned by hand in authentik from `roles`
(`application-authentik.yaml`):

| Cognito group | authentik role | Permissions |
|---|---|---|
| `readers` | `aether:reader` | read toggles, environments and the audit log |
| `developers` | `aether:developer` | + change toggles in `development` only |
| `editors` | `aether:editor` | + change toggles in every environment, archive them |
| `admins` | `aether:admin` | + environments, API tokens, export and import, the permissions playground, clearing caches |

Config maps merge across profiles, so with the `authentik` profile the Cognito groups stay configured too; authentik
never emits them. Keep both columns in sync when changing permissions.

Toggle changes in an environment need `feature:write` (all environments) or `feature:write:<environment>`. Creating and
editing a toggle's description need either; archiving, restoring and deleting need plain `feature:write`. Export needs
`feature:export`; import needs `feature:import` or `feature:import:<environment>`. The UI shows environments you can't
change as read-only.

Users outside these groups can sign in but get 403. SDK endpoints keep using API tokens.

Callback and sign-out URLs registered on the Cognito app client are for `http://localhost:8080` only, so Cognito login
does not work on the Docker Compose port (18080) yet. The authentik app allows only its deployed host.

| URL | |
|---|---|
| `/actuator/health/readiness` | readiness (DB + disk) |
| `/actuator/prometheus` | metrics |

Env overrides use a **double** underscore: `DATABASE__URL`, `DATABASE__PASSWORD`.
