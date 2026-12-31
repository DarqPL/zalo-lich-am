# AGENTS.md — guide for OpenCode / AI coding agents

This repository is **Bot Lịch Âm & Nhắc Giỗ**, a personal portfolio side project: a Zalo bot
(official Zalo Bot Platform) for the Vietnamese lunar calendar and death-anniversary (giỗ) reminders.
Backend: Java 21 + Spring Boot 4.2.1 + PostgreSQL 17 + Flyway, one JVM on a small VPS in Singapore.
Owner: Huỳnh Ánh Hưng (DarqPL), based in Ho Chi Minh City, Vietnam.

## Before changing anything
1. Read `PLAN.md` (status, decisions, roadmap, open questions), `README.md` (behaviour, config,
   deploy), and `docs/adr/0001-right-sized-spring-boot.md` (why the design is deliberately small).
2. Check `git status` and `git log --oneline -5`.
3. Do the step that was asked; **ask before large or creative expansions**. Prefer small commits
   (Conventional Commits), one logical change each.
4. Don't edit the sibling portfolio `D:\project\hungportfolio` unless the owner explicitly asks.

## Stack & commands (Windows, PowerShell)
- JDK 25 installed locally, `pom.xml` targets Java 21 (`--release 21`). No global Maven: use `.\mvnw.cmd`
  on Windows (`./mvnw` on Linux/macOS/CI). Keep `mvnw` executable (git mode 100755).
- Unit tests (no DB): `.\mvnw.cmd test`
- Integration tests (`*IT`) need PostgreSQL. Throwaway container + env + verify:
  ```powershell
  docker run -d --name licham-it-pg -e POSTGRES_DB=licham_test -e POSTGRES_USER=licham -e POSTGRES_PASSWORD=licham -p 127.0.0.1:55432:5432 postgres:17-alpine
  $env:SPRING_DATASOURCE_URL="jdbc:postgresql://localhost:55432/licham_test"
  $env:SPRING_DATASOURCE_USERNAME="licham"; $env:SPRING_DATASOURCE_PASSWORD="licham"
  .\mvnw.cmd verify
  docker rm -f licham-it-pg
  ```
  (clear the three `SPRING_DATASOURCE_*` env vars afterwards)
- Run locally in dry-run (Zalo token empty): `docker compose up -d postgres` then `.\mvnw.cmd spring-boot:run`.
- Docker Desktop must be running (`docker info`); if not, start
  `"C:\Program Files\Docker\Docker\Docker Desktop.exe"` and wait.

## Architecture in one breath
- `POST /webhooks/zalo` (`ZaloWebhookController`) checks header `X-Bot-Api-Secret-Token`
  (constant-time) → `WebhookService` in one transaction: dedupe via `inbound_event(event_id)` →
  upsert `bot_user` → `BotCommandHandler` (commands `/homnay`, `/doi`, `/tet`, `/gio`, `/danhsach`,
  `/xoa`, `/help`) → insert reply into `outbound_message` outbox. No Zalo call in the request.
- `OutboxWorker` (every 2 s) claims one due row per transaction with `FOR UPDATE SKIP LOCKED`,
  reserves a unit in `quota_usage`, calls `ZaloBotClient.sendText` (RestClient → Zalo `sendMessage`),
  marks `SENT`, or refunds + retries with backoff (1m/5m/15m/1h/6h, `429` ≥1h, 6 attempts → `DEAD`).
- `ReminderScheduler` (cron 07:00 `Asia/Ho_Chi_Minh`, `REMINDER_CRON`) scans `chat_reminder`,
  computes occurrences with `LunarCalendar.nextOccurrence`, queues "Ngày mai …" / "Hôm nay …" via the
  same outbox. Dedupe keys `reminder:{id}:{DAY_BEFORE|ON_DAY}:{solarDate}`.
- `ZaloBotClient` with empty `ZALO_BOT_TOKEN` runs in dry-run (logs `[zalo:dry-run]`, reports success).
- Lunar logic lives in `vn.darqpl.licham.lunar` (no Spring).

## Guardrails
- **Right-sized by design:** do NOT add Redis, RabbitMQ, Kafka, Quartz, Kubernetes or microservices
  without explicit agreement. 50 users and 3,000 messages/month do not need them.
- **Time:** every date/time/quota-month decision must use the injected `Clock` bean or the configured
  zone (`Asia/Ho_Chi_Minh`); never use the server default timezone or `LocalDate.now()` without a clock.
- **Lunar behaviour:** regular (non-leap) month only for reminders; day 30 falls back to day 29 in
  29-day months; `lunarToSolar` returns `null` for non-existent dates; UTC+7. Any change needs tests
  (Tết dates, leap months, round trip, boundary cases) in `LunarCalendarTest` / `CanChiTest`.
- **Don't break idempotency/quota:** `inbound_event.event_id` unique, outbox `dedupe_key` unique,
  atomic `quota_usage` reserve/refund, 2,000-char Zalo limit (currently truncated in `enqueue`).
- **Secrets:** never commit `.env` or tokens, never log the bot token. Empty `ZALO_WEBHOOK_SECRET`
  accepts anything — local dev only; production must set it.
- **Zalo facts** (limits, webhook payload, header, setWebhook, quota rules): see `PLAN.md` §3; re-check
  the Zalo docs if the platform changed. Bot replies are plain Vietnamese text ≤ 2000 chars.
- **Tests before claims:** run unit tests, and `verify` with the throwaway Postgres, before saying
  something works. Report actual command output.
- **Windows/PowerShell quirks:** garbled Vietnamese in the terminal is usually display-only (files are
  UTF-8; read with `-Encoding UTF8`). `curl.exe -d '{...}'` drops inner quotes in PowerShell — write the
  JSON to a UTF-8 (no BOM) file and use `--data-binary "@file.json"`.
- **Honesty about state:** nothing is pushed/deployed yet unless the repo/PLAN says otherwise; never
  claim real users or real Zalo sends without evidence.

## Next steps
Follow `PLAN.md` §6 (Phase 0: push to GitHub + create the Zalo bot; Phase 1: deploy on the SG VPS).
Ask the owner which phase/task to do next instead of jumping ahead.
