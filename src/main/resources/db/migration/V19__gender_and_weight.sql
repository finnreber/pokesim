-- Attract, Rivalry and Cute Charm need the gender; Low Kick needs the weight.
ALTER TABLE pokemon_species ADD COLUMN gender_rate SMALLINT NOT NULL DEFAULT -1;   -- how many of 8 are female, -1: no gender
ALTER TABLE pokemon_species ADD COLUMN weight      SMALLINT NOT NULL DEFAULT 0;    -- in tenths of a kilogram
