-- NULL means the species' first ability, which is what teams built before abilities existed get.
ALTER TABLE team_members ADD COLUMN ability VARCHAR(24);
