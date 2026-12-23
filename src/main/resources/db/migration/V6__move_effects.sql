-- Stat changes, confusion, flinching, high critical rate, draining and healing, as one JSON object per move (see the
-- engine's MoveEffects). Absent keys mean "no such effect", so a new mechanic needs data but no new column.
ALTER TABLE moves ADD COLUMN effects JSONB NOT NULL DEFAULT '{}';
