-- Physical, special or status: since Gen 4 each move has its own, whatever its type.
ALTER TABLE moves ADD COLUMN category VARCHAR(8) NOT NULL DEFAULT 'STATUS';

-- V17 seeds what every Gen 3 to 5 game teaches ('gen-5'), which includes all of this.
DELETE FROM learnable_move;
