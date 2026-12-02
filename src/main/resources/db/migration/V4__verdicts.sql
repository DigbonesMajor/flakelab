create table verdicts (
    id                      bigint generated always as identity primary key,
    repo                    text        not null,
    commit_sha              text        not null,
    class_name              text        not null,
    test_name               text        not null,
    kind                    text        not null
        check (kind in ('TIMING', 'ORDER_DEPENDENT', 'NOT_REPRODUCED', 'INCONCLUSIVE')),
    failed_attempts         int         not null,
    attempts                int         not null,
    failing_seeds           bigint[]    not null default '{}',
    candidate_polluters     text[]      not null default '{}',
    reason                  text,
    isolation_experiment_id bigint      not null references rerun_experiments (id),
    shuffled_experiment_id  bigint      references rerun_experiments (id),
    decided_at              timestamptz not null default now()
);

create index verdicts_test_idx on verdicts (repo, class_name, test_name, decided_at desc);
