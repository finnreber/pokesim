-- The held item (the engine's Item enum). NULL means none.
ALTER TABLE team_members ADD COLUMN item VARCHAR(24);
