create table if not exists analysis_runs (
    id              uuid primary key,
    user_id         uuid         not null references users (id) on delete cascade,
    session_id      uuid         not null references sessions (id) on delete cascade,
    started_at      timestamptz  not null,
    prompt          text,
    workspace_json  text         not null,
    sql_flow_json   text         not null,
    event_seq       bigint       not null default 0,
    file_count      integer      not null default 0,
    table_count     integer      not null default 0,
    job_count       integer      not null default 0
);
create index if not exists idx_analysis_runs_session_time
    on analysis_runs (session_id, started_at desc);
create index if not exists idx_analysis_runs_user_time
    on analysis_runs (user_id, started_at desc);
