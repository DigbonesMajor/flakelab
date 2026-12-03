-- runs doubles as the outbox for RunReceived events: a run waits here until it is on Kafka
alter table runs add column published_at timestamptz;
update runs set published_at = received_at;
create index runs_unpublished_idx on runs (id) where published_at is null;

-- ERROR counts as a fail since timeouts often show up that way; SKIPPED tells us nothing
create view flaky_tests as
select r.repo, r.commit_sha, t.class_name, t.test_name
from test_results t
join runs r on r.id = t.run_id
group by r.repo, r.commit_sha, t.class_name, t.test_name
having bool_or(t.status = 'PASSED')
   and bool_or(t.status in ('FAILED', 'ERROR'));

create table suspects (
    id              bigint generated always as identity primary key,
    repo            text        not null,
    commit_sha      text        not null,
    class_name      text        not null,
    test_name       text        not null,
    found_in_run_id bigint      not null references runs (id) on delete cascade,
    found_at        timestamptz not null default now(),
    investigated_at timestamptz,
    unique (repo, commit_sha, class_name, test_name)
);
