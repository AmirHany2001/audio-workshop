-- Stage 5: an account may have its own daily number of separations. NULL = app.separation.daily-limit; 0 = switched off.
ALTER TABLE users ADD COLUMN daily_splits_override INT CHECK (daily_splits_override >= 0);
