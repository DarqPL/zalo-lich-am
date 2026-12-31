# ADR 0001 — A deliberately small Spring Boot service on a 1 GB VPS

- **Status:** accepted
- **Context:** A Zalo bot for the Vietnamese lunar calendar and death-anniversary reminders.
  The Zalo Bot Platform "Basic" plan is free and allows at most 3 bots, **50 distinct users per bot**
  and **3,000 outgoing messages per month** per bot. The service runs on one small VPS in Singapore
  and is developed part-time.

## Decisions

1. **One Spring Boot application, two runtime modes.**
   Webhook handling and scheduled jobs live in the same JVM. Splitting into microservices would add
   network failure modes and memory cost without serving the 50-user ceiling.

2. **PostgreSQL outbox + `FOR UPDATE SKIP LOCKED` instead of a message broker.**
   Every outbound message (command reply or reminder) is inserted in the same transaction that
   accepts the webhook event or runs the daily reminder scan. A scheduled worker claims due rows
   with `FOR UPDATE SKIP LOCKED`, sends them and records the outcome.
   - At-least-once delivery; duplicates are prevented upstream by unique `dedupe_key` values.
   - No RabbitMQ, Kafka, Redis or Quartz. A broker would be another process to operate,
     monitor and back up for fewer than a few hundred messages per day.
   - The row lock is held during the Zalo HTTP call (timeouts: 3 s connect / 5 s read). That is a
     conscious trade-off for simplicity at this scale; the scaling path is documented below.

3. **Quota ledger in the database.**
   Zalo counts every `sendMessage` call against the monthly cap. `quota_usage(month_key, used)` is
   incremented atomically (`INSERT ... ON CONFLICT DO UPDATE ... WHERE used < :limit RETURNING used`)
   before a send and refunded on failure. When the cap is reached the worker stops draining the
   outbox instead of burning retries; `429` responses from Zalo are retried with at least a one-hour
   backoff.

4. **Idempotent webhook consumer.**
   `inbound_event.event_id` is unique, where `event_id = event_name + ":" + message_id`, so Zalo
   retries never produce a second reply. Reply dedupe keys are derived from the same event id.

5. **Webhook-first, priority on fast acknowledgement.**
   The controller verifies `X-Bot-Api-Secret-Token` in constant time and only writes to the
   database before returning `200`. No Zalo API call happens inside the webhook request.

6. **Lunar logic lives in a dependency-free package** (`vn.darqpl.licham.lunar`) with unit tests
   for Tết dates, leap months, short-month fallback and a 36-year round trip. This is the part most
   likely to be wrong and the easiest to verify without Spring.

7. **Dry-run when no bot token is configured.**
   The Zalo client logs messages and reports success, so the complete flow can be exercised locally
   and in integration tests without contacting Zalo.

## Scaling path (if the project ever outgrows the Basic plan)

- Move the outbox claim/send into separate leases (or a broker) so the transaction does not wrap
  the HTTP call; run the web and worker roles as separate deployments.
- Split `reply` and `reminder` queues so reminder fan-out cannot delay command replies.
- Add a second instance and shard chats, or keep one worker and scale the API horizontally.
- Add per-user rate limiting in front of the outbox if group chats start generating bursts.

None of this is needed while the platform caps a bot at 50 users and 3,000 messages per month.
