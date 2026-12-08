# aether

Ktor service on [ktor-batterypack](https://kamil-perczynski.github.io/ktor-batterypack-docs/) 0.0.15-alpha:
PostgreSQL + Flyway, OpenAPI codegen, KSP validation, Micrometer/Prometheus, Swagger UI, JWT + authz.

## Run

```bash
docker compose up -d postgres
./gradlew run                      # http://localhost:8080 (profile: local)
```

Or everything in Docker:

```bash
./gradlew dockerDist
docker compose --profile app up -d --build   # http://localhost:18080
```

## Try it

```bash
TOKEN=$(curl -s -X POST localhost:8080/api/dev/token -H 'content-type: application/json' \
  -d '{"userId":"bob","groups":["writers"]}' | jq -r .accessToken)

curl -X POST localhost:8080/api/tasks -H "authorization: Bearer $TOKEN" -H 'content-type: application/json' \
  -d '{"title":"Ship it","dueDate":"2026-12-31"}'
curl localhost:8080/api/tasks -H "authorization: Bearer $TOKEN"
curl localhost:8080/api/tasks/1 -H "authorization: Bearer $TOKEN"
```

| URL | |
|---|---|
| `/swagger-ui.html` | Swagger UI (spec: `src/main/resources/static/schema/api.yaml`) |
| `/actuator/health/readiness` | readiness (DB + disk) |
| `/actuator/prometheus` | metrics |

Groups → permissions live in `application.yaml` under `authz.groups` (`readers`: `task:read`, `writers`: `task:read`, `task:write`).
`POST /api/dev/token` is mounted only when `auth.devTokens: true` (set in `application-local.yaml`).

Env overrides use a **double** underscore: `DATABASE__URL`, `DATABASE__PASSWORD`, `AUTH__SECRET`.
