-- Set while one sender is delivering the event; it lapses on its own if that sender dies.
ALTER TABLE webhook_events ADD COLUMN claimed_until TIMESTAMPTZ;
