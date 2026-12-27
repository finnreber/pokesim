-- Ratings count battles between two people only. Everyone starts at 1000; battles finished before this are not counted.
ALTER TABLE users ADD COLUMN rating INT NOT NULL DEFAULT 1000;
ALTER TABLE users ADD COLUMN wins   INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN losses INT NOT NULL DEFAULT 0;
ALTER TABLE users ADD COLUMN draws  INT NOT NULL DEFAULT 0;
CREATE INDEX idx_users_rating ON users(rating DESC);

ALTER TABLE battles ADD COLUMN rating_change INT;                      -- player 1's; player 2 gets the opposite. NULL: not rated
ALTER TABLE battles ADD COLUMN shared BOOLEAN NOT NULL DEFAULT FALSE;  -- a player made the replay public
