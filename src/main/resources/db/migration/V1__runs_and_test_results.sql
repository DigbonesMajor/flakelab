create table runs (
    id          bigint generated always as identity primary key,
    repo        text        not null,
    commit_sha  text        not null,
    ci_run_id   text        not null,
    received_at timestamptz not null default now(),
    unique (repo, ci_run_id)
);

create index runs_repo_commit_sha_idx on runs (repo, commit_sha);

create table test_results (
    id              bigint generated always as identity primary key,
    run_id          bigint not null references runs (id) on delete cascade,
    class_name      text   not null,
    test_name       text   not null,
    status          text   not null check (status in ('PASSED', 'FAILED', 'ERROR', 'SKIPPED')),
    duration_ms     bigint not null,
    failure_message text
);

create index test_results_run_id_idx on test_results (run_id);
