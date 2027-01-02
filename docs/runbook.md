# Runbook — Bot Lịch Âm & Nhắc Giỗ

Operational notes for the production deployment on the Singapore VPS. Never paste real tokens,
passwords or the backup age key into this file, tickets or chat.

## Production at a glance

| Item | Value |
|---|---|
| Public URL | `https://licham.connection-app.online` |
| Health | `https://licham.connection-app.online/actuator/health` |
| Status page (Gatus) | `https://statuslicham.connection-app.online` (local debug: `http://127.0.0.1:3001`) |
| Metrics (Prometheus) | `https://licham.connection-app.online/actuator/prometheus` (currently public) |
| Webhook | `POST https://licham.connection-app.online/webhooks/zalo` |
| VPS | Singapore, Ubuntu 24.04, `168.138.191.24`, timezone UTC (manage via Hostdeck) |
| App directory | `/opt/zalo-lich-am` (git clone of `https://github.com/DarqPL/zalo-lich-am`) |
| Env file | `/opt/zalo-lich-am/.env` (`root:root`, mode `600`, gitignored) |
| Containers | `zalo-lich-am-app-1`, `zalo-lich-am-caddy-1`, `zalo-lich-am-postgres-1`, `zalo-lich-am-status-1` (Gatus) |
| Database | PostgreSQL 17 inside container; bound to `127.0.0.1:5432` only |
| Backups | `/var/backups/licham/` (encrypted `.sql.gz.age`), script `/usr/local/bin/licham-backup` |
| Backup log | `/var/log/licham-backup.log` |
| Host firewall | UFW: `22/tcp LIMIT`, `80/tcp ALLOW`, `443/tcp ALLOW`, default deny incoming |

The provider forwards all TCP/UDP ports to the VPS, so **UFW is the only network firewall**.
Docker publishes only 80/443 (Caddy); Postgres stays on loopback and the app is internal (`expose`).
If you ever publish another container port, remember Docker can bypass UFW.

## Common commands

All commands via SSH/Hostdeck as root on the VPS:

```bash
cd /opt/zalo-lich-am

# Status + logs
docker compose ps
docker compose logs -f --tail=100 app
docker compose logs -f --tail=50 caddy
docker compose logs -f --tail=50 postgres
docker compose logs -f --tail=50 status   # Gatus uptime monitor

# Health check from outside the VPS (port 8080 is not published on the host)
curl -sS https://licham.connection-app.online/actuator/health

# Restart / recreate the app after an .env change
docker compose up -d --force-recreate app

# Git status of the deployment
git log --oneline -3
git status --short

# Firewall
ufw status verbose
```

## Deploy a new version

```bash
cd /opt/zalo-lich-am
git pull --ff-only
docker compose up -d --build
curl -sS https://licham.connection-app.online/actuator/health
```

- Flyway migrations run automatically on app startup (`V1__init.sql` etc.); schema changes are
  forward-only — never edit an applied migration.
- Caddy and Postgres are not recreated if their config/image did not change.
- Builds on the VPS reuse the Docker layer cache (Maven dependencies) and take ~20-40 s.
- Rollback: `git checkout <previous-commit> && docker compose up -d --build` (only safe if the older
  version does not need a rolled-back DB schema).

## Backups

### How it works

- `/usr/local/bin/licham-backup` runs daily at **19:00 UTC = 02:00 Asia/Ho_Chi_Minh** via
  `/etc/cron.d/licham-backup` (server timezone is UTC).
- It runs `pg_dump --clean --if-exists` inside the postgres container, gzips it, encrypts it with
  `age` using `/etc/licham-backup/age.pub`, and writes
  `/var/backups/licham/licham-YYYYMMDD-HHMMSS.sql.gz.age` (mode `600`).
- Local retention: **14 days**.
- If `/etc/licham-backup/rclone.conf` exists, the script also uploads the encrypted file to
  **Google Drive** `gdrive:licham-backups/` and prunes remote files older than **30 days**.
  The rclone config (mode `600`) uses Google OAuth scope `drive.file` — rclone can only see
  files it created itself.
- Logs: `/var/log/licham-backup.log`.
- The private decryption key lives at `/etc/licham-backup/age.key` on the VPS (mode `600`) and a
  copy is kept locally at `.secrets/licham-backup-age.key` (gitignored). **Keep it in a password
  manager too.** Without that key, backups cannot be restored if the VPS is lost.
  Google Drive only ever receives the encrypted file.

### Run a backup now

```bash
/usr/local/bin/licham-backup
tail -5 /var/log/licham-backup.log
ls -lh /var/backups/licham/
```

### Test a restore (safe, into a throwaway database)

```bash
cd /opt/zalo-lich-am
set -a; . ./.env; set +a
latest=$(ls -t /var/backups/licham/licham-*.sql.gz.age | head -1)
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres -v ON_ERROR_STOP=1 \
  -c "drop database if exists licham_restore_test;" -c "create database licham_restore_test;"
age -d -i /etc/licham-backup/age.key "$latest" | gunzip \
  | docker compose exec -T postgres psql -U "$POSTGRES_USER" -d licham_restore_test -v ON_ERROR_STOP=1
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d licham_restore_test -At -F ' ' -c \
  "select 'bot_user', count(*)::text from bot_user union all
   select 'inbound_event', count(*)::text from inbound_event union all
   select 'chat_reminder', count(*)::text from chat_reminder union all
   select 'outbound_message', count(*)::text from outbound_message union all
   select 'quota_usage', count(*)::text from quota_usage union all
   select 'flyway_version', max(version)::text from flyway_schema_history;"
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres -q -c "drop database licham_restore_test;"
```

### Restore production from a backup

Only if the database is lost or corrupted. Stop the app first so it doesn't write during restore:

```bash
cd /opt/zalo-lich-am
set -a; . ./.env; set +a
# If restoring on a fresh VPS: restore .env and install the age key first, start only postgres.
docker compose stop app
latest=$(ls -t /var/backups/licham/licham-*.sql.gz.age | head -1)
# If the file is only on Drive:
#   install -d -m 700 /etc/licham-backup
#   rclone --config /etc/licham-backup/rclone.conf copy gdrive:licham-backups/<file> /var/backups/licham/
age -d -i /etc/licham-backup/age.key "$latest" | gunzip \
  | docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1
docker compose start app
curl -sS https://licham.connection-app.online/actuator/health
```

The dump uses `--clean --if-exists`, so it drops and recreates the application tables in the target
database. After restoring, check `outbound_message` statuses; pending rows are delivered by the
worker automatically.

## Rotating secrets

### Zalo bot token

1. In Zalo Bot Creator settings, reset/regenerate the bot token; Zalo sends the new token via Zalo
   message.
2. Update `ZALO_BOT_TOKEN=` in `/opt/zalo-lich-am/.env` (mode `600`).
3. `cd /opt/zalo-lich-am && docker compose up -d --force-recreate app`
4. Verify: `curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/getMe"` after
   sourcing `.env` (don't echo the token), or message the bot `/homnay`.

### Webhook secret

The app reads `ZALO_WEBHOOK_SECRET` at startup, and `setWebhook` sends a verification request using
the new secret — so restart the app **before** calling `setWebhook`:

```bash
cd /opt/zalo-lich-am
# generate a new 8-256 char secret, e.g. openssl rand -hex 24
# put it in .env as ZALO_WEBHOOK_SECRET=...
docker compose up -d --force-recreate app
set -a; . ./.env; set +a
curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/setWebhook" \
  -H 'Content-Type: application/json' \
  -d "{\"url\":\"https://$DOMAIN/webhooks/zalo\",\"secret_token\":\"$ZALO_WEBHOOK_SECRET\"}"
curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/getWebhookInfo"
```

Expect `"ok":true` and `verification.outcome = "webhook.ok"`.

### Database password (optional)

`POSTGRES_PASSWORD` in `.env` only initialises a fresh volume; changing it later requires updating
the role inside Postgres too:

```bash
cd /opt/zalo-lich-am
set -a; . ./.env; set +a
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d postgres -c "alter user \"$POSTGRES_USER\" with password 'NEW_PASSWORD';"
# then update POSTGRES_PASSWORD in .env and:
docker compose up -d --force-recreate app postgres
```

## Inspecting data

```bash
cd /opt/zalo-lich-am
set -a; . ./.env; set +a
docker compose exec -T postgres psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -P pager=off
```

Useful queries:

```sql
-- Quota usage by month
select month_key, used, updated_at from quota_usage order by month_key desc;

-- Outbox status overview
select status, count(*) from outbound_message group by status;

-- Pending/failed messages
select id, chat_id, kind, attempts, next_attempt_at, left(last_error, 100) as error
from outbound_message where status = 'PENDING' order by next_attempt_at limit 20;

-- Dead letters
select id, chat_id, kind, attempts, left(last_error, 120) as error, created_at
from outbound_message where status = 'DEAD' order by id desc;

-- Users and reminders
select count(*) from bot_user;
select id, chat_id, title, lunar_day, lunar_month from chat_reminder order by id;
```

### Requeue a DEAD message

Fix the cause first (e.g. token, Zalo outage), then:

```sql
update outbound_message
set status = 'PENDING', attempts = 0, next_attempt_at = now(), last_error = null
where id = <id> and status = 'DEAD';
```

Requeue all DEAD rows only after confirming the cause is fixed:

```sql
update outbound_message
set status = 'PENDING', attempts = 0, next_attempt_at = now(), last_error = null
where status = 'DEAD';
```

The worker retries with backoff (`1m/5m/15m/1h/6h`; 429 waits at least 1h) and marks a row `DEAD`
after 6 failed attempts. Each send reserves one unit in `quota_usage`; exhausted monthly quota
leaves rows `PENDING` until next month (or you raise `ZALO_MONTHLY_MESSAGE_LIMIT`).

## Monitoring

- **Status page (Gatus):** `https://statuslicham.connection-app.online` — container `status`, config
  committed at `monitoring/gatus/config.yaml`, SQLite history in the `status_data` volume (survives
  restarts). Public via Caddy using `STATUS_DOMAIN`; loopback debug at `http://127.0.0.1:3001`.
  Checks every 1-5 minutes:
  - Bot API & Webhook Health — `/actuator/health` returns 200 and `{"status":"UP"}`, under 2 s
  - Landing Page — `/` returns 200, under 2 s
  - TLS Certificate — Let's Encrypt certificate has more than 7 days left
  - PostgreSQL (internal TCP) — `tcp://postgres:5432` accepts connections
  - Gatus maps `licham.connection-app.online` to `host-gateway` inside its container because Docker
    containers cannot hairpin to the VPS public IP; checks still hit Caddy on 443 with the real
    hostname/TLS cert.
  - Change checks: edit `monitoring/gatus/config.yaml`, commit/push, `git pull`, then
    `docker compose up -d --force-recreate status`. View JSON:
    `curl -s http://127.0.0.1:3001/api/v1/endpoints/statuses`.
  - Status page is public (read-only). Alerting is not configured yet; Gatus supports Slack,
    Discord, Telegram, email, ntfy and webhooks.
- **External uptime (recommended addition):** Gatus runs on the same VPS, so it cannot detect a
  full VPS/network outage. For that, point a free external check (healthchecks.io / UptimeRobot) at
  `https://licham.connection-app.online/actuator/health` (expect HTTP 200 + `"status":"UP"`).
- **Metrics:** `https://licham.connection-app.online/actuator/prometheus` exposes Spring Boot /
  JVM / HTTP metrics. Currently public; restrict in Caddy or front it with auth if you add
  dashboards. Grafana Cloud free tier can scrape it remotely.
- **App logs:** structured-friendly lines on stdout (`docker compose logs -f app`). Key lines:
  `Rejected webhook request...` (bad secret), `Duplicate webhook event ignored`, `Outbox message
  ... marked DEAD`, `Enqueued ... reminder(s)`.
- **Backup logs:** `/var/log/licham-backup.log` — daily line `backup ok: ...` and `offsite ok: ...`.
  A missing line for a day means cron/backup failed; check `cron` service and the log.

## Zalo checks

```bash
cd /opt/zalo-lich-am
set -a; . ./.env; set +a
# Check token
curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/getMe"
# Check webhook URL
curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/getWebhookInfo"
# Re-register webhook (after domain/secret change)
curl -sS -X POST "https://bot-api.zaloplatforms.com/bot$ZALO_BOT_TOKEN/setWebhook" \
  -H 'Content-Type: application/json' \
  -d "{\"url\":\"https://$DOMAIN/webhooks/zalo\",\"secret_token\":\"$ZALO_WEBHOOK_SECRET\"}"
```

## Firewall & security

- UFW active with default deny incoming, allow outgoing:
  `22/tcp LIMIT`, `80/tcp ALLOW`, `443/tcp ALLOW` (IPv4 + IPv6 rules; VPS has no global IPv6).
- SSH password auth is currently enabled by the provider's `/etc/ssh/sshd_config.d/00-solare.conf`
  and Hostdeck connects with root password. Recommended hardening: configure an SSH key in
  Hostdeck Vault, verify key login, then disable password authentication and root password login.
- `.env` and backup keys live on the VPS with mode `600`; never commit them or paste them into chat.
- `/actuator/prometheus` is public; `/webhooks/zalo` requires `X-Bot-Api-Secret-Token` and rejects
  invalid/missing secrets with 401.
- The VPS had a newer kernel pending on 2027-01-02 (`6.8.0-163` vs running `6.8.0-155`). Plan a
  reboot in a maintenance window if you want it applied (`docker compose` services restart
  automatically because of `restart: unless-stopped`).

## Incident checklist

1. `docker compose ps` — are `app`, `caddy`, `postgres` up/healthy?
2. `curl -sS https://licham.connection-app.online/actuator/health` — 200 UP?
3. `docker compose logs --tail=100 app` — look for 401 webhook rejects, outbox errors, quota warnings.
4. Zalo: `getWebhookInfo` shows the right URL; `getMe` works with the token.
5. DB: check `quota_usage` (month exhausted?), `outbound_message` DEAD/PENDING, disk `df -h`.
6. Caddy: `docker compose logs --tail=50 caddy` for TLS/ACME errors; ports 80/443 open in UFW.
7. Backup: does `/var/log/licham-backup.log` show today's `backup ok` (and `offsite ok`)?
