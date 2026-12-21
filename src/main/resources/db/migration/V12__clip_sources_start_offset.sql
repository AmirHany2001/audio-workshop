-- Where a source starts inside a MIX result, in milliseconds (a clap at second 12 = 12000). A merge leaves it at 0.
ALTER TABLE clip_sources
  ADD COLUMN start_offset_ms INTEGER NOT NULL DEFAULT 0 CHECK (start_offset_ms >= 0);
