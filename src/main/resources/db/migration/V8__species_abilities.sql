-- Ability names (the engine's Ability enum) a species can have in this game, in slot order.
ALTER TABLE pokemon_species ADD COLUMN abilities JSONB NOT NULL DEFAULT '[]';
