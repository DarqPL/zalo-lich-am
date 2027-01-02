# Bot Lịch Âm & Nhắc Giỗ

A Zalo bot built on the official **Zalo Bot Platform**: it tells you today's lunar date, converts
dates between the solar and lunar calendars, counts down to Tết, and remembers **giỗ**
(Vietnamese lunar death anniversaries) — reminding the chat at 07:00 the day before and on the day.

Java 21 · Spring Boot 4 · PostgreSQL · Flyway · Docker — sized to run on one small VPS.

> Personal project, not affiliated with Zalo. The lunar algorithm follows Hồ Ngọc Đức's
> well-known implementation of Jean Meeus' astronomical formulas, computed at UTC+7.

## Links

- **Try the bot on Zalo:** <https://bot.zaloplatforms.com/bots/2990532450412112922> (or scan the QR on the landing page)
- **Add the bot to a group** (group owner): <https://bot.zaloplatforms.com/groups/invite/bot.aOiaIXUn>
- **Landing page:** <https://licham.connection-app.online>
- **Uptime status page:** <https://statuslicham.connection-app.online>
- **Bot avatar assets:** `docs/branding/` (1024px for upload, web-sized copy in `static/`)

## Why this project

- **Real users inside the free tier.** Zalo Bot Platform "Basic" is free and allows 3 bots,
  **50 distinct users per bot**, **3,000 outgoing messages per month** per bot, and 3 group chats
  (Beta). Filling the 50-user cap with real people is the goal — small, but real.
- **Built for production, not a demo.** Webhook secret verification, idempotent event handling,
  transactional outbox, `FOR UPDATE SKIP LOCKED`, a monthly quota ledger, retries with backoff,
  `429` handling, Actuator/Prometheus metrics and a documented deploy.
- **A domain with sharp edges.** Vietnamese lunar calendar: UTC+7, 29/30-day months, leap months,
  Tết dates — all covered by tests.

## Commands

| Command | What it does |
|---|---|
| `/homnay` | Today's lunar date, can chi of day / month / year |
| `/doi 2/9/1945` | Solar → lunar conversion (also shows can chi) |
| `/doi am 15/8/2027` | Lunar → solar conversion (regular months; leap months not supported in this command) |
| `/tet` | Days until the next Tết Nguyên đán |
| `/gio 15 8 Giỗ cụ nội` | Save a yearly reminder for lunar day 15, month 8 |
| `/danhsach` | List saved reminders with their next occurrence |
| `/xoa` / `/xoa 3` | Delete all reminders in this chat / one reminder by id |
| `/help` / `/menu` | Command menu (also sent automatically for any non-command text) |

Reminders belong to the conversation they were created in: a private chat or a Zalo group
(mentions such as `@Bot Lịch Âm /homnay` are handled). On a user's first private-chat message,
the bot automatically sends a short welcome with the command menu (once per user). Zalo Bot
Platform has no event for opening/following a bot and no user lookup by id, so the bot cannot
message a user before their first message.

## Architecture

```mermaid
flowchart LR
    U[Zalo user] -->|message| Z[Zalo Bot Platform]
    Z -->|"POST /webhooks/zalo<br/>X-Bot-Api-Secret-Token"| W[ZaloWebhookController]
    W --> WS["WebhookService (one transaction)"]
    WS --> IE[(inbound_event)]
    WS --> CH[BotCommandHandler]
    CH --> CR[(chat_reminder)]
    WS --> OB[(outbound_message<br/>outbox)]
    RS["ReminderScheduler<br/>07:00 ICT"] --> CR
    RS --> OB
    OW["OutboxWorker<br/>every 2s"] -->|FOR UPDATE SKIP LOCKED| OB
    OW --> Q[(quota_usage)]
    OW --> ZC[ZaloBotClient] -->|sendMessage| Z
    Z -->|reply / reminder| U
```

**Inbound webhook** (`ZaloWebhookController` → `WebhookService`, one transaction):

1. Verify `X-Bot-Api-Secret-Token` in constant time against `ZALO_WEBHOOK_SECRET`.
2. Insert `inbound_event` with a unique `event_id` (`event_name:message_id`). A Zalo retry hits the
   unique key and is ignored — no second reply.
3. Upsert the sender in `bot_user`.
4. Parse the slash command and compute the reply (`BotCommandHandler`).
5. Insert the reply into `outbound_message` with dedupe key `reply:{event_id}` and return `200`.
   Nothing is sent to Zalo inside the request, so webhook processing stays fast.

**Outbound pipeline** (`OutboxWorker`, every 2 s):

1. Claim the next due message with `SELECT … FOR UPDATE SKIP LOCKED` (safe if a second worker ever
   appears; the scheduler and a manual trigger cannot send the same row twice).
2. Atomically reserve one unit in `quota_usage` for the current month (`Asia/Ho_Chi_Minh`).
   If the 3,000/month limit is exhausted the worker stops and leaves rows `PENDING`.
3. Call `POST {ZALO_API_BASE_URL}/bot{token}/sendMessage` (`chat_id`, `text` ≤ 2000 chars).
4. Success → `SENT`; failure → refund the quota unit, increment `attempts`, set `next_attempt_at`
   with backoff (`1m → 5m → 15m → 1h → 6h`, `429` waits at least `1h`); after 6 failed attempts
   the row becomes `DEAD`. A temporary failure stops the current batch instead of burning retries
   on every queued message.

**Daily reminders** (`ReminderScheduler`, cron `0 0 7 * * *` in `Asia/Ho_Chi_Minh`):

- Computes each reminder's next occurrence from today (`LunarCalendar.nextOccurrence`).
- Occurrence is today → queues an "on the day" message; tomorrow → queues a "day before" message.
- Dedupe keys `reminder:{id}:{ON_DAY|DAY_BEFORE}:{solarDate}` make overlapping or repeated runs
  harmless.

### Design decisions and trade-offs

- **No broker, no Redis, no Quartz.** The PostgreSQL outbox replaces them at this scale; see
  [`docs/adr/0001-right-sized-spring-boot.md`](docs/adr/0001-right-sized-spring-boot.md).
- **At-least-once delivery.** The row lock is held during the Zalo HTTP call. If the process dies
  after Zalo accepted a message but before commit, the message is retried once after restart.
  Zalo's `sendMessage` has no idempotency key, so this is accepted and documented.
- **Lunar calendar rules for reminders.** Occurrences always use the regular (non-leap) month; a
  leap month does not trigger a second giỗ reminder. If a giỗ is on day 30 but that year's month
  only has 29 days, the reminder falls back to day 29 (common family practice). `/doi` does not
  convert leap months yet. All calculations use UTC+7.
- **Time.** All "today" and "this month" decisions use a `Clock` bean pinned to
  `Asia/Ho_Chi_Minh`, because VPS hosts usually run in UTC or SGT (UTC+8).
- **Dry-run without a token.** If `ZALO_BOT_TOKEN` is empty, `ZaloBotClient` logs
  `[zalo:dry-run] …` and reports success. Local development and integration tests work end-to-end
  without a Zalo bot.
- **No webhook secret in local dev.** If `ZALO_WEBHOOK_SECRET` is empty, requests are accepted.
  Always set it in production.

## Tech stack

- Java 21, Spring Boot 4.2 (Spring Framework 7), Spring Web MVC with virtual threads
- Spring JDBC (`JdbcClient`) + PostgreSQL 17 + Flyway migrations
- `RestClient` for the Zalo Bot API, `@Scheduled` worker and reminder scan
- Spring Boot Actuator + Micrometer Prometheus registry
- JUnit 5, AssertJ, Mockito; unit tests plus a PostgreSQL-backed `*IT` flow test
- Docker multi-stage build, Compose (app + Postgres + Caddy + Gatus status page), GitHub Actions CI (verify + GHCR image)

## Project layout

```
src/main/java/vn/darqpl/licham
├── bot/            webhook service, command handler & parser, Zalo update parser
├── config/         AppProperties (@ConfigurationProperties), Clock bean
├── lunar/          LunarCalendar, LunarDate, CanChi — no Spring dependency
├── outbox/         outbox repository/worker, quota ledger, MessageSender abstraction
├── reminder/       chat reminders repository, daily ReminderScheduler
├── user/           bot_user repository
├── web/            ZaloWebhookController
├── webhook/        inbound_event repository (idempotency)
└── zalo/           ZaloBotClient (RestClient, dry-run mode)
src/main/resources
├── application.yml
├── db/migration/V1__init.sql
└── static/index.html      small landing page
```

## Configuration

All settings have local-friendly defaults; override with environment variables.

| Variable | Default | Purpose |
|---|---|---|
| `SERVER_PORT` | `8080` | HTTP port |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/licham` | PostgreSQL JDBC URL |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | `licham` / `licham` | DB credentials |
| `APP_TIMEZONE` | `Asia/Ho_Chi_Minh` | Timezone for calendar, cron and quota month |
| `ZALO_API_BASE_URL` | `https://bot-api.zaloplatforms.com` | Zalo Bot API base URL |
| `ZALO_BOT_TOKEN` | *(empty = dry-run)* | Token from Zalo Bot Creator |
| `ZALO_WEBHOOK_SECRET` | *(empty)* | Secret token registered via `setWebhook` (8–256 chars) |
| `ZALO_MONTHLY_MESSAGE_LIMIT` | `3000` | Monthly outgoing-message cap (Basic plan) |
| `OUTBOX_POLL_INTERVAL_MS` | `2000` | Outbox poll interval |
| `OUTBOX_BATCH_SIZE` | `20` | Max messages per poll cycle |
| `OUTBOX_MAX_ATTEMPTS` | `6` | Failed attempts before a message becomes `DEAD` |
| `REMINDER_CRON` | `0 0 7 * * *` | Daily reminder scan (zone = `APP_TIMEZONE`) |

## Run locally

Prerequisites: JDK 21+ (the wrapper downloads Maven), Docker.

```bash
# 1. Start PostgreSQL only (defaults: db/user/password = licham)
docker compose up -d postgres

# 2. Run the app (dry-run mode, no Zalo token needed)
./mvnw spring-boot:run
```

Send a fake webhook event (the bot replies through the outbox; watch the log for `[zalo:dry-run]`):

```bash
curl -s -X POST http://localhost:8080/webhooks/zalo \
  -H "Content-Type: application/json" \
  -d '{"event_name":"message.text.received","message":{"message_id":"demo-1","date":1791900000000,"message_type":"CHAT_TEXT","from":{"id":"demo-user","display_name":"Demo","is_bot":false},"chat":{"id":"demo-user","chat_type":"PRIVATE"},"text":"/homnay"}}'
```

Posting the same `message_id` again is ignored (idempotency). Useful endpoints:
`GET /` (landing page), `GET /actuator/health`, `GET /actuator/prometheus`.

If you created a `.env` with custom `POSTGRES_*` values, export the matching
`SPRING_DATASOURCE_URL` / `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` before running
the app, or just keep the defaults for local work.

### Tests

```bash
./mvnw test      # unit tests only: lunar calendar, can chi, parser, command handler, backoff
./mvnw verify    # also runs BotFlowIT against PostgreSQL (Flyway + webhook + outbox + quota)
```

`BotFlowIT` needs a reachable, empty-ish database. With Docker:

```bash
docker compose up -d postgres
docker compose exec postgres createdb -U licham licham_test
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/licham_test ./mvnw verify
```

PowerShell: `$env:SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:5432/licham_test"; ./mvnw verify`

Coverage highlights: Tết dates 2020–2030, 2 Sep 1945 → 26/7 Ất Dậu, a full solar→lunar→solar round
trip for every day from 2000 to 2035, leap months (2023/2, 2025/6, 2028/5), day-30-in-a-29-day-month
fallback, next-occurrence boundaries, `nextTet`, can chi, webhook dedupe, reminder day-before /
on-day queueing with no duplicates, and atomic quota reserve/refund.

## Deploy on a VPS

1. Point a domain's `A` record at the VPS and open ports 22, 80, 443.
2. Install Docker Engine + Compose plugin, clone this repository.
3. `cp .env.example .env` and fill in `DOMAIN`, `POSTGRES_PASSWORD`, `ZALO_BOT_TOKEN`,
   `ZALO_WEBHOOK_SECRET`.
4. `docker compose up -d --build`. Caddy obtains TLS automatically; Flyway migrates on startup.
5. Check `https://$DOMAIN/actuator/health` and `https://$DOMAIN/`.
6. Register the webhook with Zalo (URL must be public HTTPS; `secret_token` must match
   `ZALO_WEBHOOK_SECRET`):

```bash
curl -X POST "https://bot-api.zaloplatforms.com/bot${ZALO_BOT_TOKEN}/setWebhook" \
  -H "Content-Type: application/json" \
  -d "{\"url\":\"https://${DOMAIN}/webhooks/zalo\",\"secret_token\":\"${ZALO_WEBHOOK_SECRET}\"}"
```

7. Message the bot `/homnay` from Zalo. If nothing arrives, check `docker compose logs -f app` and
   call `getWebhookInfo` / `testWebhook` on the Zalo Bot API.

Operational notes:

- **Footprint:** one JVM (`-XX:MaxRAMPercentage=65` is baked into the image) + PostgreSQL + Caddy;
  comfortable on a 1 GB VPS. Grafana Cloud's free tier can scrape `/actuator/prometheus` if you want
  dashboards without hosting Prometheus/Grafana on the box.
- **Backups:** nightly encrypted `pg_dump` (age) at 02:00 ICT, 14 days local retention + copy
  to Google Drive (30 days), restore tested — see [`docs/runbook.md`](docs/runbook.md).
- **Monitoring:** self-hosted **Gatus** status page at `https://statuslicham.connection-app.online`
  (`monitoring/gatus/config.yaml`; health, landing page, TLS certificate and PostgreSQL TCP checks).
  Logs are plain structured-friendly lines on stdout (`docker compose logs app`).
- **CI/CD:** GitHub Actions runs `./mvnw verify` against a PostgreSQL service and pushes
  `ghcr.io/<owner>/zalo-lich-am:latest` on `main`. Deploy with a manual `git pull && docker compose up -d --build`
  or wire an SSH deploy step with your own secrets.
- **Zalo Basic limits:** 3 bots, 50 distinct users per bot, 3,000 outgoing messages per month,
  3 group chats (Beta). The Pro plan is listed at 129,000đ/month ("coming soon").

## Roadmap

- [ ] Testcontainers for `*IT` (remove the external database requirement)
- [ ] Optional opt-in morning brief (quota-aware, with per-user send budgeting)
- [ ] Split long replies into ≤2000-character parts (each part counts against the quota)
- [ ] Admin stats endpoint (users, reminders, messages sent, quota used)
- [ ] Honour `Retry-After` on `429`, move sending to lease-based workers if multi-instance
- [ ] Deploy workflow, Grafana dashboard JSON, backup cron
