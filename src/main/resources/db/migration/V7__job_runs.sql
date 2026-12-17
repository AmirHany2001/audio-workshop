-- The last run of each scheduled task, so "did it run while the host slept?" has an answer.
CREATE TABLE job_runs (
  job_name    VARCHAR(40) PRIMARY KEY,
  last_run_at TIMESTAMPTZ NOT NULL,
  last_status VARCHAR(10) NOT NULL CHECK (last_status IN ('OK','FAILED')),
  detail      VARCHAR(500)
);
