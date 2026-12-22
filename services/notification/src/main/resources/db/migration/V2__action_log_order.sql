-- The log only grows, and every page reads it newest first
CREATE INDEX action_log_newest ON action_log (occurred_at DESC, event_id DESC);
