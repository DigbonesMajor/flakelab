-- One row per test that has been flaky on at least one commit. The known-flake lookup and the
-- dashboard read this instead of scanning suspects and verdicts. It is kept up to date by the same
-- statements that insert suspects and verdicts, so it can't disagree with them.
create table test_flakiness (
    repo              text        not null,
    class_name        text        not null,
    test_name         text        not null,
    flaky_commits     int         not null,
    first_flaky_at    timestamptz not null,
    last_flaky_at     timestamptz not null,
    last_flaky_commit text        not null,
    latest_verdict    text,
    primary key (repo, class_name, test_name)
);

insert into test_flakiness (repo, class_name, test_name, flaky_commits,
                            first_flaky_at, last_flaky_at, last_flaky_commit)
select repo, class_name, test_name, count(*), min(found_at), max(found_at),
       (array_agg(commit_sha order by found_at desc))[1]
from suspects
group by repo, class_name, test_name;

update test_flakiness f
set latest_verdict = v.kind
from (select distinct on (repo, class_name, test_name) repo, class_name, test_name, kind
      from verdicts
      order by repo, class_name, test_name, decided_at desc, id desc) v
where f.repo = v.repo and f.class_name = v.class_name and f.test_name = v.test_name;

-- the alert rule counts a test's suspects over the last few days
create index suspects_test_found_at_idx on suspects (repo, class_name, test_name, found_at);

-- alerts doubles as the outbox for notifications: an alert waits here until a channel took it
create table alerts (
    id                   bigint generated always as identity primary key,
    repo                 text        not null,
    class_name           text        not null,
    test_name            text        not null,
    recent_flaky_commits int         not null,
    raised_at            timestamptz not null default now(),
    sent_at              timestamptz,
    attempts             int         not null default 0,
    next_attempt_at      timestamptz not null default now(),
    last_error           text
);

create index alerts_test_idx on alerts (repo, class_name, test_name, raised_at);
create index alerts_unsent_idx on alerts (id) where sent_at is null;
