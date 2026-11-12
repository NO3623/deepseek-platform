create table if not exists users (
    id              uuid primary key,
    display_name    varchar(120) not null,
    status          varchar(20)  not null,
    max_concurrent  integer      not null default 2,
    created_at      timestamptz  not null
);

create table if not exists access_tokens (
    id            uuid primary key,
    user_id       uuid         not null references users (id) on delete cascade,
    token_hash    varchar(64)  not null unique,
    token_prefix  varchar(16)  not null,
    label         varchar(120),
    revoked_at    timestamptz,
    last_used_at  timestamptz,
    created_at    timestamptz  not null
);
create index if not exists idx_access_tokens_user on access_tokens (user_id);

create table if not exists files (
    id          uuid primary key,
    user_id     uuid         not null references users (id) on delete cascade,
    name        varchar(255) not null,
    rel_path    varchar(512) not null,
    mime        varchar(150),
    size_bytes  bigint       not null,
    sha256      varchar(64),
    created_at  timestamptz  not null
);
create index if not exists idx_files_user on files (user_id);

create table if not exists sessions (
    id               uuid primary key,
    user_id          uuid         not null references users (id) on delete cascade,
    title            varchar(200) not null,
    dsh_session_id   varchar(120) not null unique,
    model            varchar(80)  not null,
    status           varchar(20)  not null,
    last_active_at   timestamptz  not null,
    created_at       timestamptz  not null
);
create index if not exists idx_sessions_user on sessions (user_id);

create table if not exists session_files (
    id                 uuid primary key,
    session_id         uuid         not null references sessions (id) on delete cascade,
    file_id            uuid         not null references files (id) on delete cascade,
    rel_path           varchar(512) not null,
    created_at         timestamptz  not null,
    unique (session_id, file_id)
);
create index if not exists idx_session_files_session on session_files (session_id);

create table if not exists session_events (
    id          bigserial primary key,
    session_id  uuid         not null references sessions (id) on delete cascade,
    seq         bigint       not null,
    type        varchar(120) not null,
    payload     text         not null,
    created_at  timestamptz  not null,
    unique (session_id, seq)
);
create index if not exists idx_session_events_session_seq on session_events (session_id, seq);

create table if not exists approvals (
    id          uuid primary key,
    session_id  uuid         not null references sessions (id) on delete cascade,
    request_id  varchar(80)  not null,
    kind        varchar(40)  not null,
    payload     text         not null,
    decision    varchar(40),
    decided_at  timestamptz,
    created_at  timestamptz  not null
);
create index if not exists idx_approvals_session on approvals (session_id);

create table if not exists audit_logs (
    id          bigserial primary key,
    user_id     uuid,
    action      varchar(80)  not null,
    target      varchar(200),
    detail      text,
    ip          varchar(64),
    created_at  timestamptz  not null
);
create index if not exists idx_audit_user_time on audit_logs (user_id, created_at desc);
