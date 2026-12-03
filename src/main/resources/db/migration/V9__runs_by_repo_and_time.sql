-- the dashboard counts a repo's commits per day over the last few weeks
create index runs_repo_received_at_idx on runs (repo, received_at);
