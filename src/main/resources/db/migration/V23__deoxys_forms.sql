-- "deoxys" used to be the Attack Forme, which now has a row of its own: teams keep the Pokemon they had.
UPDATE team_members SET species_id = 10001 WHERE species_id = 386;
