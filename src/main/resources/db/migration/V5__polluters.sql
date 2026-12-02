alter table rerun_experiments
    drop constraint rerun_experiments_kind_check,
    add constraint rerun_experiments_kind_check
        check (kind in ('ISOLATION', 'SHUFFLED_ORDER', 'POLLUTER_SEARCH'));

alter table verdicts
    add column polluter                      text,
    add column polluter_search_experiment_id bigint references rerun_experiments (id);
