create table user_llm_credentials (
    id              uuid primary key,
    user_id         uuid         not null references users (id) on delete cascade,
    provider        varchar(32)  not null,
    base_url        varchar(500),
    model           varchar(120),
    key_hint        varchar(40)  not null,
    secret_cipher   text         not null,
    created_at      timestamptz  not null,
    updated_at      timestamptz  not null,
    constraint uk_user_llm_credential unique (user_id)
);

create table user_ssh_keys (
    id              uuid primary key,
    user_id         uuid         not null references users (id) on delete cascade,
    name            varchar(100) not null,
    key_type        varchar(64)  not null,
    public_key      text         not null,
    fingerprint     varchar(128) not null,
    created_at      timestamptz  not null,
    constraint uk_user_ssh_fingerprint unique (user_id, fingerprint)
);

create index idx_user_ssh_keys_user on user_ssh_keys (user_id, created_at desc);

create table test_archives (
    id                      uuid primary key,
    user_id                 uuid         not null references users (id) on delete cascade,
    workflow_run_id         uuid         not null references workflow_runs (id) on delete cascade,
    session_id              uuid         not null references sessions (id) on delete cascade,
    name                    varchar(120) not null,
    description             text         not null,
    target_table            varchar(255),
    target_fields_json      text         not null,
    sql_dialect             varchar(32)  not null,
    points_artifact_id      uuid         not null,
    points_version          integer      not null,
    points_hash             varchar(64)  not null,
    assertions_artifact_id  uuid         not null,
    assertions_version      integer      not null,
    assertions_hash         varchar(64)  not null,
    point_count             integer      not null,
    assertion_count         integer      not null,
    snapshot_json           text         not null,
    created_at              timestamptz  not null,
    constraint uk_test_archive_name unique (user_id, name)
);

create index idx_test_archives_user on test_archives (user_id, created_at desc);

create table regression_plans (
    id                          uuid primary key,
    user_id                     uuid         not null references users (id) on delete cascade,
    archive_id                  uuid         not null references test_archives (id),
    name                        varchar(120) not null,
    cron_expression             varchar(120),
    timezone                    varchar(64)  not null,
    enabled                     boolean      not null,
    notification_channel        varchar(24)  not null,
    notification_target_cipher  text,
    notification_target_hint    varchar(200),
    last_run_at                 timestamptz,
    created_at                  timestamptz  not null,
    updated_at                  timestamptz  not null,
    constraint uk_regression_plan_name unique (user_id, name)
);

create index idx_regression_plans_user on regression_plans (user_id, created_at desc);
create index idx_regression_plans_archive on regression_plans (archive_id);

create table regression_runs (
    id                      uuid primary key,
    plan_id                 uuid         not null references regression_plans (id) on delete cascade,
    user_id                 uuid         not null references users (id) on delete cascade,
    archive_id              uuid         not null references test_archives (id),
    status                  varchar(24)  not null,
    mode                    varchar(16)  not null,
    trigger_type            varchar(16)  not null,
    summary_json            text,
    error_message           varchar(500),
    notification_status     varchar(24),
    notification_message    varchar(500),
    created_at              timestamptz  not null,
    started_at              timestamptz,
    finished_at             timestamptz
);

create index idx_regression_runs_plan on regression_runs (plan_id, created_at desc);
create index idx_regression_runs_user on regression_runs (user_id, created_at desc);
