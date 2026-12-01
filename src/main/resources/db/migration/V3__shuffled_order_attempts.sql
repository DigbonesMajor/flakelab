alter table rerun_attempts
    add column seed       bigint,
    add column test_order text[] not null default '{}';
