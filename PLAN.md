# PLAN — Bot Lịch Âm & Nhắc Giỗ

> Handoff document for a new OpenCode session opened in this folder.
> Read this together with `README.md` and `docs/adr/0001-right-sized-spring-boot.md`.

Last updated: 2026-12-31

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

## 2. Current state (2026-12-31)

All work is committed on `main`; **nothing has been pushed to GitHub yet**.

| Commit | What |
|---|---|
| `06d585a init` | `.gitignore` + short README stub |
| `1ca1c9c build: bootstrap Spring Boot 4 foundation (PostgreSQL, Flyway, Docker, CI)` | Spring Boot 4.2.1 (Java 21), Maven wrapper, Flyway `V1__init.sql`, `application.yml` + `AppProperties`, `Clock` bean, Dockerfile, Compose (app + Postgres + Caddy), Caddyfile, `.env.example`, GitHub Actions CI, ADR |
| `be162c3 feat: implement Zalo lunar calendar bot with reminders and quota-aware outbox` | Zalo webhook + command handler + lunar calendar + reminder scheduler + outbox worker + quota ledger + Zalo client (dry-run) + landing page + README + tests |
| `docs: add project plan and agent guide` | `PLAN.md` (this file) + `AGENTS.md` |

**Verified**
- `./mvnw verify`: 53 unit tests + 3 PostgreSQL integration tests (`BotFlowIT`) pass, BUILD SUCCESS.
- `docker build` succeeds; `docker compose config` is valid.
- Local smoke run (jar, dry-run Zalo, Postgres 17): `/actuator/health` UP, webhook returns `{"ok":true}`,
  duplicate `message_id` ignored, reply and reminder queued + sent via dry-run, `/actuator/prometheus` 200.

**Not done yet**
- No GitHub remote, no push. No Zalo bot created — no real `ZALO_BOT_TOKEN` / webhook configured.
- Not deployed on the VPS; no domain/TLS yet. No real users yet.
- No server monitoring/backup automation yet; no case study / portfolio entry yet.
- `README.md` roadmap checkboxes are still open (see §6 here for the prioritized version).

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

### Phase 0 — Repo & Zalo bot setup (owner actions, ~30 min)
- [ ] Create GitHub repo `DarqPL/zalo-lich-am`, `git remote add origin ...`, `git push -u origin main`.
      Check that the CI workflow passes and the GHCR image push job has package permissions.
- [ ] In Zalo: create the bot (eKYC account; name starts with `Bot`, e.g. "Bot Lịch Âm Nhà Mình"),
      copy the Bot Token, choose a webhook secret (8–256 chars).
- [ ] Buy/point a domain (e.g. `licham.<domain>`) at the SG VPS; open ports 22/80/443.

### Phase 1 — Deploy on the Singapore VPS
- [ ] Install Docker Engine + Compose plugin, clone the repo.
- [ ] `cp .env.example .env`; set `DOMAIN`, `POSTGRES_DB/USER/PASSWORD`, `ZALO_BOT_TOKEN`,
      `ZALO_WEBHOOK_SECRET`. Never commit `.env`.
- [ ] `docker compose up -d --build`; check `https://$DOMAIN/actuator/health` and `https://$DOMAIN/`.
- [ ] Register webhook (`setWebhook` with `https://$DOMAIN/webhooks/zalo` + `secret_token`), message
      the bot `/homnay`, `/tet`, `/gio 15 8 Giỗ cụ nội`, `/danhsach`, `/xoa`.
- [ ] Test a real reminder path: temporarily set `REMINDER_CRON` near "now + 2 min" (or add a debugging
      trigger — not yet implemented) and confirm a real Zalo message arrives; then restore `0 0 7 * * *`.
- [ ] Confirm `429`, `DEAD` and duplicate-webhook behaviour in logs (at least by reading code/tests).

### Phase 2 — Ops hardening
- [ ] Nightly backup: `docker compose exec -T postgres pg_dump -U "$POSTGRES_USER" "$POSTGRES_DB" | gzip > ...`,
      encrypted, copied off the VPS (S3/R2/Backblaze); **test a restore** once.
- [ ] Uptime check (Uptime Kuma or healthchecks.io) on `/actuator/health`; alert to email/Zalo.
- [ ] Metrics: scrape `/actuator/prometheus` with Grafana Cloud free tier (does not fit comfortably
      alongside the app on a 1 GB VPS — check VPS RAM first). Add custom Micrometer counters if useful:
      messages sent, quota remaining, dedupe hits, DEAD letters.
- [ ] Small runbook in `docs/runbook.md`: how to redeploy, rotate the bot token/webhook secret, inspect
      `outbound_message` / `quota_usage`, requeue `DEAD` rows, restore a backup.
- [ ] Optional: `sentry` or structured JSON logs if debugging needs it.

### Phase 3 — Product polish (only what real users ask for)
- [ ] Split replies longer than 2,000 chars into multiple messages (each part counts against quota);
      or verify current truncation is acceptable.
- [ ] Decide on an opt-in morning brief (e.g. daily lunar date). Quota math: 50 users × 30 days =
      1,500 messages/month, leaving ~1,500 for replies + giỗ reminders — do the math before enabling.
- [ ] Welcome/first-contact hint, nicer `/help`, graceful reply for non-text events (currently ignored).
- [ ] Group behaviour: verify real Zalo group mentions; decide whether reminders in groups are wanted.
- [ ] Add the real bot link/QR to `static/index.html` once the bot exists.
- [ ] Maybe `/suagio` or edit flow — only if users ask.

### Phase 4 — Engineering polish (CV-friendly, do after launch)
- [ ] Testcontainers for `BotFlowIT` so `./mvnw verify` needs no external DB.
- [ ] Custom metrics + Grafana dashboard screenshot for the case study.
- [ ] Honour `Retry-After` on `429`; lease-based outbox (stop holding row lock during HTTP) only if a
      second instance is ever needed.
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
