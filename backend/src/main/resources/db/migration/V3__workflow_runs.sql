create table workflow_runs (
    id                  uuid primary key,
    user_id             uuid         not null references users (id) on delete cascade,
    session_id          uuid         not null references sessions (id) on delete cascade,
    target_table        varchar(255),
    target_fields_json  text         not null,
    sql_dialect         varchar(32)  not null,
    description         text         not null,
    status              varchar(32)  not null,
    current_stage       varchar(32),
    version             bigint       not null default 0,
    created_at          timestamptz  not null,
    updated_at          timestamptz  not null
);

create index idx_workflow_runs_user_updated on workflow_runs (user_id, updated_at desc);
create index idx_workflow_runs_session on workflow_runs (session_id);

create table workflow_stage_runs (
    id                  uuid primary key,
    workflow_run_id     uuid         not null references workflow_runs (id) on delete cascade,
    stage               varchar(32)  not null,
    attempt             integer      not null,
    status              varchar(32)  not null,
    idempotency_key     varchar(100) not null,
    input_json          text         not null,
    output_json         text,
    error_code          varchar(64),
    error_message       varchar(500),
    created_at          timestamptz  not null,
    started_at          timestamptz,
    finished_at         timestamptz,
    constraint uk_workflow_stage_attempt unique (workflow_run_id, stage, attempt),
    constraint uk_workflow_idempotency unique (workflow_run_id, idempotency_key)
);

create index idx_workflow_stage_runs_stage_status
    on workflow_stage_runs (workflow_run_id, stage, status);

create table workflow_artifacts (
    id                      uuid primary key,
    workflow_run_id         uuid         not null references workflow_runs (id) on delete cascade,
    stage_run_id            uuid         not null references workflow_stage_runs (id) on delete cascade,
    stage                   varchar(32)  not null,
    artifact_type           varchar(64)  not null,
    version                 integer      not null,
    schema_version          integer      not null,
    content_json            text         not null,
    content_hash            varchar(64)  not null,
    review_status           varchar(32)  not null,
    created_by              varchar(16)  not null,
    supersedes_artifact_id  uuid,
    created_at              timestamptz  not null,
    constraint uk_workflow_artifact_version unique (workflow_run_id, stage, version)
);

create index idx_workflow_artifacts_run_stage
    on workflow_artifacts (workflow_run_id, stage, version desc);

create table workflow_decisions (
    id              uuid primary key,
    workflow_run_id uuid         not null references workflow_runs (id) on delete cascade,
    artifact_id     uuid         not null references workflow_artifacts (id) on delete cascade,
    user_id         uuid         not null references users (id) on delete cascade,
    decision        varchar(16)  not null,
    artifact_hash   varchar(64)  not null,
    rationale       varchar(1000) not null,
    created_at      timestamptz  not null
);

create index idx_workflow_decisions_artifact
    on workflow_decisions (artifact_id, created_at);
