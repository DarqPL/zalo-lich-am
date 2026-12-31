-- V1: initial schema for the Zalo lunar-calendar bot.

create table bot_user (
    id            bigserial primary key,
    zalo_user_id  varchar(64)  not null unique,
    display_name  varchar(255) not null default '',
    first_seen_at timestamptz  not null default now(),
    last_seen_at  timestamptz  not null default now()
);

-- Idempotent webhook consumer: a retried Zalo event hits the unique key and is ignored.
create table inbound_event (
    id          bigserial primary key,
    event_id    varchar(160) not null unique,
    chat_id     varchar(64),
    event_name  varchar(64)  not null,
    received_at timestamptz  not null default now()
);

-- Reminders belong to a conversation: a private chat or a (Beta) group chat.
create table chat_reminder (
    id          bigserial primary key,
    chat_id     varchar(64)  not null,
    title       varchar(100) not null,
    lunar_day   smallint     not null check (lunar_day between 1 and 30),
    lunar_month smallint     not null check (lunar_month between 1 and 12),
    created_by  varchar(64),
    created_at  timestamptz  not null default now(),
    constraint uq_chat_reminder unique (chat_id, title, lunar_day, lunar_month)
);

create index idx_chat_reminder_chat on chat_reminder (chat_id);

-- Transactional outbox. Every outgoing message (command reply, reminder) is inserted here first
-- and delivered by OutboxWorker, so webhook handling never waits on the Zalo API.
create table outbound_message (
    id              bigserial primary key,
    chat_id         varchar(64)  not null,
    kind            varchar(24)  not null,
    dedupe_key      varchar(200) not null unique,
    body            text         not null,
    status          varchar(16)  not null default 'PENDING' check (status in ('PENDING', 'SENT', 'DEAD')),
    attempts        integer      not null default 0,
    next_attempt_at timestamptz  not null default now(),
    last_error      varchar(500),
    created_at      timestamptz  not null default now(),
    sent_at         timestamptz
);

create index idx_outbound_pending_due on outbound_message (next_attempt_at, id) where status = 'PENDING';
create index idx_outbound_chat on outbound_message (chat_id);

-- Monthly outgoing-message ledger, keyed by 'YYYY-MM' in Asia/Ho_Chi_Minh.
create table quota_usage (
    month_key  varchar(7) primary key,
    used       integer     not null default 0 check (used >= 0),
    updated_at timestamptz not null default now()
);
