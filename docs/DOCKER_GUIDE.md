# LendBridge — Docker Guide

> Everything needed to run, test, reset and troubleshoot the LendBridge stack with Docker Compose. Compose project name: **`lendbridge`**. Files: `docker-compose.yml`, `.env.example` (copy to `.env`), `backend/Dockerfile`, `frontend/Dockerfile`, `frontend/nginx.conf`.

---

## 1. Prerequisites

| Requirement | Notes |
|---|---|
| Docker Engine 24+ with Compose v2 (`docker compose`) | The `name:` top-level key requires Compose v2. |
| ~4 GB free RAM for the full stack + test run | MySQL, the Spring Boot JVM and Vite/Node. |
| Free host ports | Defaults `3306` (MySQL), `8080` (backend), `5173` (frontend). Override via `.env` if occupied (see §3). |
| `openssl` (optional) | To generate a random `JWT_SECRET` (`openssl rand -base64 48`) or use any password manager/random generator. |

No local JDK, Maven, Node or MySQL installation is required — everything runs in containers.

---

## 2. Quick start

```bash
# from the repository root (D:\Workspace\lendbridge)
cp .env.example .env          # Windows PowerShell: Copy-Item .env.example .env

# Edit .env: at minimum replace MYSQL_ROOT_PASSWORD, MYSQL_PASSWORD and JWT_SECRET (>= 32 bytes)
# e.g. JWT_SECRET=$(openssl rand -base64 48)

docker compose up -d --build
docker compose ps
```

Wait until `lendbridge-mysql-1`, `lendbridge-backend-1` and `lendbridge-frontend-1` are `running`/`healthy` (the backend healthcheck has a 30 s start period; the backend waits for MySQL's healthcheck before starting, and Flyway migrates the schema on first boot).

| Service | URL (defaults) |
|---|---|
| Web app | `http://localhost:5173` |
| API base | `http://localhost:8080/api/v1` |
| Swagger UI | `http://localhost:8080/swagger-ui/index.html` |
| OpenAPI JSON | `http://localhost:8080/v3/api-docs` |
| Health | `http://localhost:8080/actuator/health` |
| MySQL | `localhost:3306` (database `lendbridge`, user `lendbridge`) |

**First login:** the bootstrap administrator from `.env.example` is `admin@lendbridge.local` / `ChangeMe@2026!` (full name `LendBridge Administrator`). `DataInitializer` creates this account on first start **only while no administrator exists yet** and both e-mail and password are configured; changing `BOOTSTRAP_ADMIN_PASSWORD` later does not reset an existing account. Change the password through the app/API after first login and do not use the default credentials outside local development.

> **About `.env`:** Docker Compose reads `.env` from the project directory automatically. If you invoke Compose with an explicit `-f` path from another directory, also pass `--env-file D:\Workspace\lendbridge\.env`. `.env` is git-ignored; only `.env.example` with placeholders is committed. Compose refuses to start with an error if `MYSQL_ROOT_PASSWORD`, `MYSQL_PASSWORD` or `JWT_SECRET` are missing.

---

## 3. Services, ports and local overrides

| Compose service | Image / build target | Container port | Host port (env var) | Purpose |
|---|---|---|---|---|
| `mysql` | `mysql:8.4` | 3306 | `${MYSQL_PORT:-3306}` | Primary database, named volume `mysql_data`, healthcheck `mysqladmin ping` |
| `backend` | `backend/Dockerfile` target `runtime` | 8080 | `${BACKEND_PORT:-8080}` | Spring Boot API; waits for `mysql` healthy; volume `backend_storage:/app/storage`; healthcheck `wget /actuator/health` |
| `frontend` | `frontend/Dockerfile` target `dev` | 5173 | `${FRONTEND_PORT:-5173}` | Vite dev server with hot reload via polling (`CHOKIDAR_USEPOLLING=true`, interval 400 ms); bind-mounts `./frontend` to `/app` and named volume `frontend_node_modules` to `/app/node_modules` |

MySQL runs with `--character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci --default-time-zone=+00:00` and `TZ=UTC`. The backend connects internally to `mysql:3306` — the host `MYSQL_PORT` mapping is only for host tools.

**Port overrides.** On the machine where this project was built, unrelated Docker containers already used `3306`, `8080` and `5173`, so its local (git-ignored) `.env` maps:

```dotenv
MYSQL_PORT=3307
BACKEND_PORT=18080
FRONTEND_PORT=15173
CORS_ALLOWED_ORIGINS=http://localhost:15173
APP_BASE_URL=http://localhost:15173
VITE_API_BASE_URL=http://localhost:18080/api/v1
```

When you change any port you must keep these four values consistent:

1. `FRONTEND_PORT` ↔ `CORS_ALLOWED_ORIGINS` (scheme + host + port of the SPA; comma-separated if multiple).
2. `FRONTEND_PORT` ↔ `APP_BASE_URL` (used for invitation and password-reset links).
3. `BACKEND_PORT` ↔ `VITE_API_BASE_URL` (`http://localhost:<BACKEND_PORT>/api/v1`). Vite reads this at dev-server start; recreate the frontend container after changing it (`docker compose up -d --force-recreate frontend`).
4. `MYSQL_PORT` is host-only; no other variable depends on it.

With these overrides the live URLs are `http://localhost:15173` (web), `http://localhost:18080` (API / Swagger) and `localhost:3307` (MySQL). The smoke script in `docs/TESTING.md` targets these ports.

---

## 4. Common operations

```bash
# Start / update the stack (rebuilds changed images, keeps volumes and data)
docker compose up -d --build

# Status and health
docker compose ps

# Follow logs (all, or one service)
docker compose logs -f
docker compose logs -f backend

# Restart one service after a config/env change (recreate picks up new env values)
docker compose up -d --force-recreate backend

# Run a one-off command in a service
docker compose exec backend sh
docker compose exec mysql mysql -ulendbridge -p lendbridge     # password prompt: MYSQL_PASSWORD from .env

# Stop and remove containers/networks — DATA IS KEPT in named volumes
docker compose down

# Start again later
docker compose up -d
```

**Never use `docker compose down -v` as a routine command.** `-v` deletes the named volumes `mysql_data` (the entire database) and `backend_storage` (all uploaded KYC documents). Only use it deliberately when you truly want a clean slate and have accepted losing all data.

### Source code changes

- **Backend:** the image is built from source (`mvn package` in the multi-stage build), without a bind mount. After changing Java code or resources run `docker compose up -d --build backend`. Flyway migrations are applied automatically on start (never edit an already-applied migration; add a new `V4__…sql`).
- **Frontend:** `./frontend` is bind-mounted into the container and Vite runs in dev mode, so edits to `src/**` are hot-reloaded (file watching uses polling to work reliably on Windows/Docker Desktop). Changes to `package.json`/lockfile require a rebuild (`docker compose up -d --build frontend`) so the `frontend_node_modules` volume is refreshed. Changes to `VITE_API_BASE_URL` require recreating the container (env is read at startup).

---

## 5. Environment variables

`.env.example` documents every supported variable; the table summarises them.

### 5.1 Database

| Variable | Default in example | Used by | Notes |
|---|---|---|---|
| `MYSQL_ROOT_PASSWORD` | placeholder (required) | `mysql` | Root password; Compose errors if unset. |
| `MYSQL_DATABASE` | `lendbridge` | `mysql`, `backend` | Schema name. |
| `MYSQL_USER` / `MYSQL_PASSWORD` | `lendbridge` / placeholder (required) | `mysql`, `backend` | Application DB user and password. |
| `MYSQL_PORT` | `3306` | host mapping | Host port only. |

### 5.2 Backend (`backend` service)

| Variable | Default | Notes |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `dev` | `dev` enables verbose application logging profile; `test` is used by the test service. |
| `BACKEND_PORT` | `8080` | Host port mapped to container `8080`. |
| `JWT_SECRET` | placeholder (required) | **≥ 32 bytes**; HS256 signing key; startup fails fast otherwise. Generate with `openssl rand -base64 48`. |
| `ACCESS_TOKEN_MINUTES` | `15` | JWT lifetime. |
| `REFRESH_TOKEN_DAYS` | `7` | Refresh token lifetime and `lb_refresh`/`lb_csrf` cookie max-age. |
| `COOKIE_SECURE` | `false` | Set `true` when served over HTTPS. |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Comma-separated exact origins allowed with credentials. |
| `AUTH_RATE_LIMIT_PER_MINUTE` | `20` | Per IP + auth path sliding window; `≤ 0` disables. |
| `TRUST_PROXY_HEADERS` | `false` | Honour `X-Forwarded-*` for client IP; enable only behind a trusted proxy. |
| `BOOTSTRAP_ADMIN_EMAIL` / `BOOTSTRAP_ADMIN_PASSWORD` / `BOOTSTRAP_ADMIN_NAME` | `admin@lendbridge.local` / empty / `LendBridge Administrator` | Admin created once on first start while no administrator exists and both email and password are non-blank. Password must satisfy the policy if provided (otherwise startup fails). Handy tip: the invitation flow can create additional admins; a "forgot password" link is written to the backend log when `MAIL_ENABLED=false`. |
| `APP_BASE_URL` | `http://localhost:5173` | Public SPA URL used in invitation and password-reset links. |
| `INVITATION_EXPIRY_HOURS` | `72` | Invitation validity. |
| `PASSWORD_RESET_EXPIRY_MINUTES` | `30` | Reset token validity. |
| `STORAGE_LOCAL_PATH` | `./storage` (compose overrides to `/app/storage`) | Root folder for private KYC files; backed by volume `backend_storage`. |
| `MAIL_ENABLED` | `false` | When `false`, emails are suppressed and logged; invitation `inviteUrl` is returned by the API. |
| `MAIL_HOST` / `MAIL_PORT` | `localhost` / `1025` | SMTP relay host/port (e.g. Mailpit/MailHog on 1025 for local testing). |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | empty | SMTP credentials. |
| `MAIL_SMTP_AUTH` / `MAIL_STARTTLS` | `false` / `false` | Enable SMTP AUTH / STARTTLS. |
| `MAIL_FROM` / `MAIL_FROM_NAME` | `no-reply@lendbridge.local` / `LendBridge` | Sender identity. |
| `SCHEDULING_ENABLED` | `true` | Enables the invitation-expiry/status-refresh and due-reminder jobs. |
| `STATUS_REFRESH_CRON` | `0 5 0 * * *` | Daily maintenance cron (UTC, Spring 6-field cron). |
| `DUE_REMINDER_CRON` | `0 0 8 * * *` | Due-reminder cron (UTC). |
| `LOG_LEVEL_ROOT` / `LOG_LEVEL_APP` | `INFO` / `INFO` | Logging levels (`com.lendbridge`). |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=75` | JVM options passed to the runtime stage. |

### 5.3 Frontend (`frontend` service)

| Variable | Default | Notes |
|---|---|---|
| `FRONTEND_PORT` | `5173` | Host port mapped to container `5173`. |
| `VITE_API_BASE_URL` | `http://localhost:8080/api/v1` | API base URL compiled into the SPA at dev-server start / build time. Must match the browser-reachable backend URL and its CORS origins. |
| `CHOKIDAR_USEPOLLING` / `CHOKIDAR_INTERVAL` | `"true"` / `"400"` | Set in `docker-compose.yml` for reliable hot reload in containers; polling is also configured in `vite.config.ts`. |

---

## 6. Test profile

Services `mysql-test`, `backend-test` and `frontend-test` belong to the Compose profile **`test`** and are **not** started by `docker compose up`. They run on demand:

```bash
# Backend: 73 tests against a disposable MySQL 8.4 (tmpfs data dir, empty database, Flyway migrates on start)
docker compose run --rm --build backend-test

# Frontend: 77 tests (Vitest) in the Node 22 test stage
docker compose run --rm frontend-test

# Run both
docker compose run --rm --build backend-test
docker compose run --rm frontend-test
```

| Service | Build target | Details |
|---|---|---|
| `mysql-test` | `mysql:8.4` | `lendbridge_test` database, user `lendbridge` / `lendbridge_test`, `tmpfs: /var/lib/mysql` (no volume, data discarded with the container), healthcheck every 3 s. Not exposed on a host port. |
| `backend-test` | `backend/Dockerfile` `test` | Runs `mvn -B test` with `SPRING_PROFILES_ACTIVE=test`, `DB_URL=…mysql-test:3306/lendbridge_test`, `JWT_SECRET=lendbridge-test-only-…`, `COOKIE_SECURE=false`, `SCHEDULING_ENABLED=false`, `AUTH_RATE_LIMIT_PER_MINUTE=100000`, `MAIL_ENABLED=false`, test bootstrap admin, `STORAGE_LOCAL_PATH=/tmp/lendbridge-test-storage`. Depends on `mysql-test` healthy. |
| `frontend-test` | `frontend/Dockerfile` `test` | Copies the frontend and runs `npm run test:run` (`vitest run`) with `CI=true`. |

`docker compose run --rm` removes the one-off container afterwards; `mysql-test` started as a dependency is also cleaned up by the run, and its tmpfs storage means every run starts from a truly empty database. Results and logs for the latest runs are recorded in [TESTING.md](TESTING.md).

The backend test stage pre-compiles tests (`mvn -B -q test-compile`) during image build; the container command is `mvn -B test`, so `docker compose run --rm backend-test` after code changes works without rebuilding only if the source is rebuilt into the image — use `--build` after changing test or main sources.

---

## 7. Volumes and data persistence

| Named volume (actual name) | Mounted at | Contents |
|---|---|---|
| `mysql_data` (`lendbridge_mysql_data`) | `mysql:/var/lib/mysql` | Database files for schema `lendbridge`. |
| `backend_storage` (`lendbridge_backend_storage`) | `backend:/app/storage` | Private KYC documents under `/app/storage/kyc/<uuid>.<ext>`. |
| `frontend_node_modules` (`lendbridge_frontend_node_modules`) | `frontend:/app/node_modules` | Linux `node_modules` installed in the image, kept separate from the Windows bind mount. Can be deleted safely if dependencies get corrupted; it is recreated on the next up/build. |

`docker compose down` and `docker compose stop` keep these volumes. Only `docker compose down -v` (or `docker volume rm`) deletes them.

### Backup and restore

```bash
# --- MySQL logical backup (to ./backups/host) ---
mkdir -p backups
docker compose exec -T mysql sh -c 'exec mysqldump -u root -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers lendbridge' > backups/lendbridge-$(date +%F-%H%M).sql

# Restore into a running mysql (empty or existing schema)
docker compose exec -T mysql sh -c 'exec mysql -u root -p"$MYSQL_ROOT_PASSWORD" lendbridge' < backups/lendbridge-YYYY-MM-DD-HHMM.sql

# --- KYC document storage volume backup ---
docker run --rm -v lendbridge_backend_storage:/data:ro -v "$PWD/backups:/backup" alpine \
  tar czf /backup/backend_storage-$(date +%F).tar.gz -C /data .
```

Back up MySQL and `backend_storage` **together** so KYC metadata and the files it references stay consistent. Restoring MySQL without the storage volume leaves document rows whose files are missing (downloads would fail).

---

## 8. Dockerfile reference

### `backend/Dockerfile`

| Stage | Base | Purpose |
|---|---|---|
| `deps` | `maven:3.9-eclipse-temurin-21` | Copies `pom.xml` and runs `mvn -B -q dependency:go-offline` (cached dependency layer shared by `build` and `test`). |
| `build` | `deps` | Copies `src`, runs `mvn -B -DskipTests package`. |
| `test` | `deps` | Copies `src`, runs `mvn -B -q test-compile`; `CMD ["mvn","-B","test"]` — used by `backend-test`. |
| `runtime` | `eclipse-temurin:21-jre-alpine` | Adds non-root user `lendbridge`, copies the executable jar to `/app/app.jar`, creates `/app/storage`, runs as `lendbridge`, `EXPOSE 8080`, entrypoint `sh -c 'exec java $JAVA_OPTS -jar /app/app.jar'`. |

The runtime image is slim (JRE only), runs as a non-root user, and stores KYC files under `/app/storage` (the named volume).

### `frontend/Dockerfile`

| Stage | Base | Purpose |
|---|---|---|
| `deps` | `node:22-alpine` | Installs dependencies from `package.json` + `package-lock.json` (`npm ci`). |
| `test` | `deps` | Copies the app, sets `CI=true`, `CMD ["npm","run","test:run"]` — used by `frontend-test`. |
| `dev` | `deps` | Copies the app, `CHOKIDAR_USEPOLLING=true`, runs `npm run dev -- --host 0.0.0.0 --port 5173` — used by Compose `frontend`. |
| `build` | `deps` | Runs `npm run build` (TypeScript check + Vite production bundle to `/app/dist`). |
| `prod` | `nginx:1.27-alpine` | Serves `/app/dist` via `nginx.conf` on port 80. Not used by `docker-compose.yml`; build it manually for a static production deployment: `docker build --target prod -t lendbridge-frontend:prod ./frontend` (point `VITE_API_BASE_URL` at the public API URL at build time, e.g. `--build-arg` or a `.env.production` file; the SPA calls the API cross-origin with credentials, so the API's `CORS_ALLOWED_ORIGINS` and `APP_BASE_URL` must include the nginx origin). |

---

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `Set MYSQL_ROOT_PASSWORD in .env` / `Set JWT_SECRET in .env` | Required variable missing. Create `.env` from `.env.example` and fill it in. |
| Backend container exits at startup with `JWT_SECRET must be configured with at least 32 bytes` | The secret is shorter than 32 bytes; generate a longer one. |
| Backend container exits at startup with `BOOTSTRAP_ADMIN_PASSWORD does not satisfy the password policy` | The bootstrap admin password lacks a required character class/length (10–100 chars, upper, lower, digit, special, no whitespace). Fix it in `.env`. |
| No admin account is created on a fresh database | `BOOTSTRAP_ADMIN_EMAIL` or `BOOTSTRAP_ADMIN_PASSWORD` is blank: check the backend log for the `No administrator exists and BOOTSTRAP_ADMIN_EMAIL / BOOTSTRAP_ADMIN_PASSWORD are not configured` warning. |
| Backend restarts while MySQL is starting | Expected on very first boot; Compose waits for MySQL's healthcheck, but if you see repeated restarts inspect `docker compose logs mysql` (e.g. port conflict, volume permission). |
| `Bind for 0.0.0.0:3306 failed: port is already allocated` (or 8080 / 5173) | Another service uses the host port. Set `MYSQL_PORT`, `BACKEND_PORT`, `FRONTEND_PORT` in `.env` and update `CORS_ALLOWED_ORIGINS`, `APP_BASE_URL` and `VITE_API_BASE_URL` consistently (§3), then `docker compose up -d --force-recreate`. |
| Login returns `429 RATE_LIMIT_EXCEEDED` | The auth rate limiter (default 20/min per IP + endpoint). Wait for the 60-second window (`Retry-After: 60`), or raise `AUTH_RATE_LIMIT_PER_MINUTE` for local testing. Automated smoke scripts that log in many times should wait ~1 minute between runs. |
| Browser shows CORS error / `Failed to fetch` | `CORS_ALLOWED_ORIGINS` must exactly match the origin in the address bar (scheme, host, port), and `VITE_API_BASE_URL` must point at the host-mapped backend URL, not `http://backend:8080`. Recreate backend/frontend after edits. |
| Requests return `403 CSRF_TOKEN_INVALID` from a custom API client | Cookie-authenticated POST/PUT/PATCH/DELETE must send `X-CSRF-Token` equal to the `lb_csrf` cookie. Use `X-Client-Platform: mobile` / `Authorization: Bearer` for non-browser clients. |
| Login works but page reloads land on login again or requests fail after reload | Cookie `Secure` flag vs HTTP: keep `COOKIE_SECURE=false` for plain `http://localhost`; set `true` behind HTTPS. Also make sure the SPA origin is in `CORS_ALLOWED_ORIGINS` and `withCredentials` is used (the bundled client does). |
| Frontend hot reload does not trigger on Windows | Polling is already enabled (`CHOKIDAR_USEPOLLING=true`, `vite.config.ts` `usePolling`). Confirm the bind mount is active (`docker compose config`) and that files are saved inside `./frontend`. If `node_modules` looks broken after dependency changes: `docker compose down` (no `-v`) then `docker volume rm lendbridge_frontend_node_modules` and `docker compose up -d --build frontend`. |
| `npm ci` / install error after editing `package.json` | Rebuild the frontend image (`docker compose up -d --build frontend`). |
| Invitation or reset links point to the wrong host/port | Fix `APP_BASE_URL` in `.env` and recreate the backend. |
| No emails arrive | Expected when `MAIL_ENABLED=false` (emails are logged; invitation responses include `inviteUrl`). To test real email locally, run Mailpit/MailHog and set `MAIL_ENABLED=true`, `MAIL_HOST`, `MAIL_PORT`; `/actuator/health` deliberately ignores mail. |
| Flyway log: "MySQL 8.4 is newer than this version of Flyway and support has not been tested" | Informational warning; migrations run correctly on MySQL 8.4 (verified by the integration suite). |
| KYC upload returns 400 | Check file type (PDF/PNG/JPEG only), size ≤ 5 MB, total documents ≤ 5, content matching declared type (magic bytes), and age ≥ 18 for `dateOfBirth`. |
| Need a completely clean local environment | ⚠️ **Destructive:** `docker compose down -v` deletes the database and KYC files. Take a backup first (§7). For a normal restart never add `-v`. |
| `docker compose` says the `test` services are not found / nothing happens | They are behind `profiles: ["test"]`; invoke with `docker compose --profile test run --rm backend-test` (or `frontend-test`). |
| Integration tests fail to connect to `mysql-test` | Ensure `mysql-test` is healthy (`docker compose --profile test ps`); the first run pulls `mysql:8.4` and initializes the tmpfs database (~15–20 s start period). |
| Windows line-ending issues in scripts or containers | The stack itself is unaffected; if you add shell scripts into `backend/` or `frontend/`, keep LF line endings. |

---

## 10. Production notes (beyond this Compose file)

This Compose stack is tuned for local development and evaluation: Vite dev server with hot reload, MySQL exposed on the host, HTTP only, public Swagger. For production:

- Build the backend `runtime` image (already slim, non-root) and serve the frontend from the `prod` nginx stage (or a CDN/static host), built with the production `VITE_API_BASE_URL`.
- Put the API and SPA behind HTTPS (TLS termination at a reverse proxy/load balancer), set `COOKIE_SECURE=true`, and set `APP_BASE_URL` and `CORS_ALLOWED_ORIGINS` to the real HTTPS origins only.
- Use managed MySQL or a persistent, backed-up MySQL server; configure `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` directly for the backend rather than the Compose dev service.
- Replace local KYC storage with encrypted object storage (implementing the storage abstraction) or an encrypted, backed-up volume; mount it outside the container's writable layer.
- Run a single backend instance with scheduling enabled (or rely on the unique dedupe keys), and move rate limiting to a shared store/gateway if scaling horizontally.
- Restrict or disable Swagger/OpenAPI and `/actuator` endpoints at the edge.
- Set a strong, unique bootstrap admin password; change it after first login and remove the bootstrap variables from long-lived configuration.
- See [SECURITY.md §9](SECURITY.md#9-known-limitations-and-production-checklist) for the full hardened-deployment checklist.
