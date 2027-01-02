# PLAN — Bot Lịch Âm & Nhắc Giỗ

> Handoff document for a new OpenCode session opened in this folder.
> Read this together with `README.md` and `docs/adr/0001-right-sized-spring-boot.md`.

Last updated: 2027-01-02

## 1. What this is

A **Zalo bot** built on the official Zalo Bot Platform: `/homnay` (today's lunar date + can chi),
`/doi` (solar ↔ lunar), `/tet` (Tết countdown), and `/gio` (yearly death-anniversary reminders sent
at 07:00 the day before and on the day). Built as a **portfolio side project** by a Java/Spring Boot
backend developer (Huỳnh Ánh Hưng — DarqPL, `github.com/DarqPL`) and hosted on the owner's existing
**VPS in Singapore**; the owner is based in Ho Chi Minh City, Vietnam.

**Success looks like**
- a live public bot with **10–50 real users** (the Zalo free tier caps a bot at 50 users),
- clean evidence of production ownership for the CV: real users, uptime, messages delivered, p95
  webhook latency, quota usage, monthly cost, a case study,
- simple, tested, operable code — not a big system.

**Non-goals:** revenue/payments, mobile app, AI features, scaling past the free tier, Redis /
message broker / Kubernetes / microservices.

## 2. Current state (2027-01-02)

All work is committed and pushed on `main` (`https://github.com/DarqPL/zalo-lich-am`); CI is green.
The bot is **live** at `https://licham.connection-app.online` on the owner's Singapore VPS (`solare VPS`,
`168.138.191.24`), with a real Zalo bot token and webhook registered (`verification ok`).

| Commit | What |
|---|---|
| `06d585a init` | `.gitignore` + short README stub |
| `1ca1c9c build: bootstrap Spring Boot 4 foundation (PostgreSQL, Flyway, Docker, CI)` | Spring Boot 4.2.1 (Java 21), Maven wrapper, Flyway `V1__init.sql`, `application.yml` + `AppProperties`, `Clock` bean, Dockerfile, Compose (app + Postgres + Caddy), Caddyfile, `.env.example`, GitHub Actions CI, ADR |
| `be162c3 feat: implement Zalo lunar calendar bot with reminders and quota-aware outbox` | Zalo webhook + command handler + lunar calendar + reminder scheduler + outbox worker + quota ledger + Zalo client (dry-run) + landing page + README + tests |
| `e1743aa docs: add project plan and agent guide` | `PLAN.md` (this file) + `AGENTS.md` |
| `e8add49 feat(bot): mobile-friendly replies and command menu fallback` | Short-line replies for large mobile fonts, `/menu`, non-command text returns compact menu |
| `9418603 feat(bot): show command menu for unknown commands` | Unknown `/xyz` replies with the menu |
| `4ad350c feat(bot): auto welcome and command menu on first private message` | One-time welcome + menu on first private message (`welcome:{userId}` dedupe) |

**Verified**
- `./mvnw verify`: unit tests + 5 PostgreSQL integration tests (`BotFlowIT`) pass, including first-contact
  welcome and group-skip logic.
- Production: Docker Compose (app + Caddy + Postgres 17 healthy), Flyway V1 applied, Let's Encrypt TLS
  valid, `/actuator/health` 200 UP, HTTP→HTTPS 308, webhook rejects bad secret 401, `/actuator/prometheus` 200.
- Real Zalo test messages processed and delivered (`outbound_message` status `SENT`, quota ledger incremented).
- UFW active (default deny incoming; 22 LIMIT, 80/443 allow). Provider forwards all ports, so UFW is the only firewall.
- Gatus status page container (`status`) checks `/actuator/health`, landing page, TLS certificate and
  PostgreSQL TCP every 1-5 min; public via Caddy at `https://statuslicham.connection-app.online`.
- Nightly encrypted backup at 02:00 ICT (19:00 UTC): `pg_dump | gzip | age` → `/var/backups/licham`
  (14-day retention) + copy to Google Drive `gdrive:licham-backups/` (30-day retention, scope `drive.file`).
  Restore tested into throwaway DB on 2027-01-02 with matching row counts; age key copied to
  `.secrets/licham-backup-age.key` (gitignored). Ops docs in `docs/runbook.md`.

**Not done yet**
- Uptime monitoring / alerts not configured yet (need service/account choice); Prometheus not scraped yet.
- SSH hardening pending (provider config still allows root password auth; Hostdeck uses it).
- No real users yet beyond the owner; no case study / portfolio entry yet.
- Pending kernel update on the VPS (reboot not scheduled; optional maintenance task).

## 3. Key facts (so the next session does not re-research)

### Zalo Bot Platform (verified Dec 2026 — re-check docs; it is a new platform)
- **Create a bot:** in the Zalo app, find the OA **Zalo Bot Manager** → *Tạo bot* (opens Zalo Bot
  Creator). Community guides say the Zalo account needs eKYC, the bot name must start with `Bot`
  (≥10 chars), description ≥20 chars; the **Bot Token is sent to you in a Zalo message**.
- **API base:** `https://bot-api.zaloplatforms.com/bot{TOKEN}/...`
- **sendMessage:** `POST .../sendMessage` with JSON `{"chat_id":"...","text":"..."}`;
  `text` is 1–2000 chars. **Every call counts** against the monthly message quota (split replies =
  multiple messages). Quota exhausted / rate limited → HTTP `429`.
- **setWebhook:** `POST .../setWebhook` with `{"url":"https://public-https-url","secret_token":"8-256 chars"}`.
  Zalo adds header **`X-Bot-Api-Secret-Token: <secret_token>`** to every webhook request; setWebhook
  itself triggers a verification request. Helpers: `getWebhookInfo`, `testWebhook`, `deleteWebhook`.
- **getUpdates** is the long-polling alternative for local dev and is disabled once a webhook is set.
- **Webhook payload (POST, JSON):**
  ```json
  {"event_name":"message.text.received","message":{
    "message_id":"...","date":1791900000000,"message_type":"CHAT_TEXT",
    "from":{"id":"user-id","display_name":"Ted","is_bot":false},
    "chat":{"id":"chat-id","chat_type":"PRIVATE"},
    "text":"/homnay"}}
  ```
  Event names: `message.text.received`, `message.image.received`, `message.sticker.received`,
  `message.voice.received`, `message.file.received`, `message.link.received`,
  `message.unsupported.received`. **Reply to `chat.id`** (in a group `chat.id` is the group id,
  `from.id` is the sender). Community docs report that group messages are only delivered when the
  bot is @mentioned or replied to, and group chat ids start with `zgr-` — verify when testing.
- **Free "Basic" plan:** up to **3 bots**, each bot interacts with up to **50 distinct users**
  (total accounts per bot, not concurrent), **3,000 outgoing messages/month** per bot, up to
  **3 group chats (Beta)**. Pro listed at 129,000đ/month, "coming soon".
- Our bot is registered as a normal **private chat bot** first; group support is optional/beta.

### Already-made project decisions (keep unless the owner agrees to change)
- **Time:** all "today"/"this month"/cron logic uses the injected `Clock` bean pinned to
  `Asia/Ho_Chi_Minh` (VPS hosts usually run UTC or SGT = UTC+8). Never call `LocalDate.now()` directly.
- **Lunar rules:** algorithm by Hồ Ngọc Đức (UTC+7). `solarToLunar`, `lunarToSolar` (returns `null`
  for non-existent dates such as day 30 of a 29-day month), `nextOccurrence` (inclusive of today;
  regular month only; day 30 falls back to day 29), `nextTet`, `CanChi`. `/doi` does not support
  leap months.
- **Inbound webhook:** `ZaloWebhookController` verifies the secret header (constant time) →
  `WebhookService` in one transaction: `inbound_event` unique `event_id` (`event_name:message_id`)
  for dedupe → `bot_user` upsert → `BotCommandHandler` → insert into `outbound_message` (dedupe key
  `reply:{event_id}`) → return `200`. No Zalo call inside the webhook request.
- **Outbox:** `OutboxWorker` polls every 2 s, claims one row per transaction with
  `FOR UPDATE SKIP LOCKED`, reserves quota, calls Zalo, marks `SENT`, or refunds + schedules retry
  (backoff 1m → 5m → 15m → 1h → 6h; `429` waits ≥1h; 6 failed attempts → `DEAD`; stops the batch on
  first failure). Row lock is held during the HTTP call — at-least-once delivery, accepted at this scale.
- **Quota ledger:** `quota_usage(month_key 'YYYY-MM' in ICT, used)`; atomic
  `INSERT ... ON CONFLICT DO UPDATE ... WHERE used < :limit RETURNING used`; refund on failure;
  worker stops when exhausted and leaves rows `PENDING`.
- **Deliberately absent:** Redis, RabbitMQ, Kafka, Quartz, Kubernetes. A broker/Redis is not
  justified at 50 users / 3,000 msgs per month.
- **Dry-run mode:** empty `ZALO_BOT_TOKEN` → `ZaloBotClient` logs `[zalo:dry-run] ...` and reports
  success, so local dev and ITs work without a Zalo bot. Empty `ZALO_WEBHOOK_SECRET` accepts any
  request (local only — **always set it in production**).
- **Replies** are truncated at 2,000 chars in `OutboxRepository.enqueue` (splitting is a roadmap item).
  Messages use short lines with blank lines between sections for mobile readability (large fonts). Zalo
  Bot Platform has no command-menu/keyboard API, so `/help`, `/menu`, `/start`, any non-command text and
  unknown commands return a compact plain-text command list. A new user's first private-chat message
  also triggers a one-time welcome + menu (`bot_user` first insert; dedupe key `welcome:{userId}`);
  Zalo has no open/follow event and no user lookup, so nothing can be sent before that first message.

### Environment (owner's Windows machine)
- Project path: `D:\project\zalo-lich-am`. Sibling `hungportfolio` is the owner's Next.js portfolio — **do not edit unless asked**.
- `java -version` → **JDK 25.0.1** (`F:\jdk-25.0.1`); `pom.xml` targets **Java 21** (`--release 21`). No global Maven → use `.\mvnw.cmd` on Windows (`./mvnw` on Linux/macOS/CI).
- Docker Desktop is installed; if `docker` says `failed to connect to the docker API ... DockerDesktopLinuxEngine`, start it: `Start-Process "C:\Program Files\Docker\Docker\Docker Desktop.exe"` and wait until `docker info` works.
- PowerShell 5 quirks: console output of Vietnamese may look garbled (data/logs/DB are proper UTF-8; set `-Encoding UTF8` when reading files); `curl.exe -d '{"a":"b"}'` can lose inner quotes → write JSON to a UTF-8 (no BOM) file and use `--data-binary "@file.json"`.
- `mvnw` must stay executable (`100755` in git) for the Linux CI runner.
- Harmless warning on JDK 25: "Mockito is currently self-attaching to enable the inline-mock-maker…".

## 4. Repo map

```
zalo-lich-am/
├─ PLAN.md, AGENTS.md, README.md
├─ docs/adr/0001-right-sized-spring-boot.md     design rationale
├─ pom.xml, mvnw, mvnw.cmd, .mvn/               Maven wrapper (3.9.16)
├─ Dockerfile, compose.yaml, Caddyfile, .env.example
├─ .github/workflows/ci.yml                     verify (Postgres service) + GHCR image on main
├─ src/main/resources/
│  ├─ application.yml                           env-overridable config
│  ├─ db/migration/V1__init.sql                 bot_user, inbound_event, chat_reminder, outbound_message, quota_usage
│  └─ static/index.html                         Vietnamese landing page (add real bot link later)
├─ src/main/java/vn/darqpl/licham/
│  ├─ LichAmBotApplication.java
│  ├─ config/       AppProperties, ClockConfig
│  ├─ lunar/        LunarCalendar, LunarDate, CanChi (no Spring dependency)
│  ├─ bot/          CommandParser, BotCommandHandler, ZaloUpdate, ZaloUpdateParser, WebhookService
│  ├─ web/          ZaloWebhookController                POST /webhooks/zalo
│  ├─ webhook/      InboundEventRepository               dedupe
│  ├─ user/         BotUserRepository
│  ├─ reminder/     ChatReminder, ChatReminderRepository, ReminderScheduler (cron 07:00 ICT)
│  ├─ outbox/       OutboxRepository, OutboxWorker, QuotaRepository, MessageSender, SendResult, OutboxMessage
│  └─ zalo/         ZaloBotClient (RestClient, dry-run)
└─ src/test/java/vn/darqpl/licham/
   ├─ lunar/LunarCalendarTest, lunar/CanChiTest
   ├─ bot/CommandParserTest, ZaloUpdateParserTest, BotCommandHandlerTest
   ├─ outbox/OutboxWorkerTest
   └─ BotFlowIT (Spring Boot + PostgreSQL end-to-end; runs in `verify`)
```

## 5. Commands

```powershell
# Unit tests only (no DB needed)
.\mvnw.cmd test

# Integration tests (*IT) against a throwaway PostgreSQL
docker run -d --name licham-it-pg -e POSTGRES_DB=licham_test -e POSTGRES_USER=licham -e POSTGRES_PASSWORD=licham -p 127.0.0.1:55432:5432 postgres:17-alpine
$env:SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:55432/licham_test"
$env:SPRING_DATASOURCE_USERNAME="licham"; $env:SPRING_DATASOURCE_PASSWORD="licham"
.\mvnw.cmd verify
Remove-Item Env:SPRING_DATASOURCE_URL, Env:SPRING_DATASOURCE_USERNAME, Env:SPRING_DATASOURCE_PASSWORD
docker rm -f licham-it-pg

# Run locally in dry-run mode (compose Postgres on 127.0.0.1:5432, defaults licham/licham)
docker compose up -d postgres
.\mvnw.cmd spring-boot:run

# Build image
docker build -t zalo-lich-am:local .
```

Smoke webhook (write the JSON to a UTF-8 file, then `curl.exe --data-binary "@payload.json"` to
`http://localhost:8080/webhooks/zalo`); see README for a sample body and the production `setWebhook` curl.

## 6. Roadmap (priority order)

### Phase 0 — Repo & Zalo bot setup (done 2027-01-01)
- [x] Create GitHub repo `DarqPL/zalo-lich-am`, `git remote add origin ...`, `git push -u origin main`.
      CI passes (verify workflow green; GHCR push job permissions still worth checking when used).
- [x] In Zalo: create the bot (eKYC account; name starts with `Bot`), copy the Bot Token, choose a
      webhook secret (8–256 chars).
- [x] Point `licham.connection-app.online` (Cloudflare DNS, DNS-only) at the SG VPS; ports 22/80/443 open.

### Phase 1 — Deploy on the Singapore VPS (done 2027-01-01)
- [x] Install Docker Engine + Compose plugin, clone the repo to `/opt/zalo-lich-am`.
- [x] `.env` set (`DOMAIN`, `POSTGRES_DB/USER/PASSWORD`, `ZALO_BOT_TOKEN`, `ZALO_WEBHOOK_SECRET`), mode `600`, never committed.
- [x] `docker compose up -d --build`; `/actuator/health` 200 UP, `/` landing page 200, TLS valid.
- [x] Register webhook (`setWebhook` → `webhook.ok`), real Zalo messages verified: `/help`, `/homnay`,
      `/gio`, `/danhsach`, welcome message.
- [x] Real reminder path confirmed working by owner (2027-01-02).
- [x] `429`, `DEAD` and duplicate-webhook behaviour covered by unit/IT tests (see `OutboxWorkerTest`, `BotFlowIT`).

### Phase 2 — Ops hardening (in progress)
- [x] Nightly backup: `pg_dump | gzip | age` at 02:00 ICT → `/var/backups/licham` (14 days) + Google Drive
      `gdrive:licham-backups/` (30 days, `drive.file` scope); **restore tested** 2027-01-02 into a throwaway DB
      with matching counts. Decryption key in `.secrets/licham-backup-age.key` (gitignored).
- [x] Self-hosted Gatus status page (`status` service, `statuslicham.connection-app.online`; checks health,
      landing page, TLS cert, PostgreSQL TCP; SQLite history). Public DNS record added by owner.
- [ ] External uptime check (healthchecks.io / UptimeRobot) for full-VPS outage detection + alerts to
      email/Zalo; Gatus alerting providers optional.
- [ ] Metrics: scrape `/actuator/prometheus` with Grafana Cloud free tier (VPS has 16 GB RAM, so agent fits).
      Add custom Micrometer counters if useful: messages sent, quota remaining, dedupe hits, DEAD letters.
- [x] Small runbook in `docs/runbook.md`: how to redeploy, rotate the bot token/webhook secret, inspect
      `outbound_message` / `quota_usage`, requeue `DEAD` rows, restore a backup.
- [ ] Optional: `sentry` or structured JSON logs if debugging needs it.

### Phase 3 — Product polish (only what real users ask for)
- [ ] Split replies longer than 2,000 chars into multiple messages (each part counts against quota);
      or verify current truncation is acceptable.
- [ ] Decide on an opt-in morning brief (e.g. daily lunar date). Quota math: 50 users × 30 days =
      1,500 messages/month, leaving ~1,500 for replies + giỗ reminders — do the math before enabling.
- [x] First-contact welcome + compact mobile-friendly `/help`/menu (2027-01-02).
- [ ] Graceful reply for non-text events (currently ignored).
- [ ] Group behaviour: verify real Zalo group mentions; decide whether reminders in groups are wanted.
- [x] Add the real bot link/QR + group invite link to `static/index.html` and avatar to `docs/branding/`
      (2027-01-02).
- [ ] Maybe `/suagio` or edit flow — only if users ask.

### Phase 4 — Engineering polish (CV-friendly, do after launch)
- [x] Testcontainers for `BotFlowIT` so `./mvnw verify` needs no external DB (Testcontainers 2.0.5,
      CI runs it with its built-in Docker; no Postgres service needed).
- [ ] Custom metrics + Grafana dashboard screenshot for the case study.
- [x] Honour `Retry-After` on `429`/HTTP errors (delta-seconds or HTTP-date; worker waits at least
      that long).
- [ ] Lease-based outbox (stop holding row lock during HTTP) only if a second instance is ever needed.
- [ ] Deploy workflow (GitHub Actions SSH deploy gated by secrets) and Dependabot.
- [ ] GraalVM native image — optional stretch, only after launch; not needed for the CV story.

### Phase 5 — Launch & portfolio
- [ ] Recruit first users: family, friends, university groups, Facebook groups (lịch âm / Tết / sinh viên).
      Goal: 10 users week 1, 25–50 by month 1. Ask for feedback; log what they request.
- [ ] Record real numbers for the case study: distinct users, messages sent, reminders delivered,
      commands handled, p95 webhook handling time, uptime, quota used / 3,000, monthly cost.
- [ ] Write `docs/case-study.md` (problem → users → architecture diagram → trade-offs → numbers →
      incidents/fixes).
- [ ] Add the project to `D:\project\hungportfolio` (`src/data/projects.ts`, existing project schema;
      slug e.g. `zalo-lich-am`) with live URL, repo, metrics, `architectureNotes` — **ask the owner first**.
- [ ] Add CV bullets with the real numbers (see README/chat history draft).

## 7. Open questions for the owner
- Domain name and VPS RAM (1 GB vs 2 GB) — affects whether Grafana Cloud agent fits on the box.
- Auto-deploy on push (GitHub Actions → SSH) or manual `git pull && docker compose up -d --build`?
- Morning brief: yes/no (quota trade-off above)?
- Which Zalo account creates the bot (personal eKYC account is fine per community guides)?

## 8. Rules for working together in the next session
- The owner wants **permission before large/creative expansions**; do the requested step, then confirm.
- Keep the project small. No new infrastructure (Redis, MQ, K8s) without explicit agreement.
- Use Conventional Commits; keep the working tree clean; never commit `.env` or real tokens.
- Run `.\mvnw.cmd verify` (with the throwaway Postgres) before claiming something works.
- Update `README.md` and this `PLAN.md` when behaviour, config or roadmap changes.
