create table rerun_experiments (
    id          bigint generated always as identity primary key,
    repo        text        not null,
    commit_sha  text        not null,
    class_name  text        not null,
    test_name   text        not null,
    kind        text        not null check (kind in ('ISOLATION', 'SHUFFLED_ORDER')),
    started_at  timestamptz not null default now(),
    finished_at timestamptz,
    error       text
);

create index rerun_experiments_test_idx on rerun_experiments (repo, class_name, test_name);

create table rerun_attempts (
    experiment_id   bigint not null references rerun_experiments (id) on delete cascade,
    attempt         int    not null,
    status          text   not null check (status in ('PASSED', 'FAILED', 'ERROR', 'TIMED_OUT')),
    duration_ms     bigint not null,
    failure_message text,
    primary key (experiment_id, attempt)
);
