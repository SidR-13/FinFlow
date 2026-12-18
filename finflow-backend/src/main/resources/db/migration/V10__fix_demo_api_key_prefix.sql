-- The seeded demo key was stored with a 12-character prefix, but lookup uses the first 16 characters,
-- so the key never authenticated. Only the demo row matches; real keys are stored with 16 characters.
UPDATE api_keys SET prefix = 'pk_live_demo_tes' WHERE prefix = 'pk_live_demo';
