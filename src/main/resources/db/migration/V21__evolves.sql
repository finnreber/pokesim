-- Eviolite only helps Pokemon that can still evolve.
ALTER TABLE pokemon_species ADD COLUMN evolves BOOLEAN NOT NULL DEFAULT FALSE;
