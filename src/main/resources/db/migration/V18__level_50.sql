-- Every Pokemon battles at level 50 now. The app no longer reads this column; the default keeps new rows valid.
UPDATE team_members SET level = 50;
ALTER TABLE team_members ALTER COLUMN level SET DEFAULT 50;

-- Battles nobody joined yet hold a copy of the host's team with its old levels and moves. Hosting again takes one click.
DELETE FROM battles WHERE phase = 'WAITING_FOR_OPPONENT';
