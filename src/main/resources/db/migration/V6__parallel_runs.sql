alter table rerun_experiments
    drop constraint rerun_experiments_kind_check,
    add constraint rerun_experiments_kind_check
        check (kind in ('ISOLATION', 'SHUFFLED_ORDER', 'POLLUTER_SEARCH', 'PARALLEL'));

alter table verdicts
    drop constraint verdicts_kind_check,
    add constraint verdicts_kind_check
        check (kind in ('TIMING', 'ORDER_DEPENDENT', 'CONCURRENCY', 'NOT_REPRODUCED', 'INCONCLUSIVE')),
    add column parallel_experiment_id bigint references rerun_experiments (id);
