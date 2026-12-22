-- The AI is an ordinary row in users, so battles.player2_id and winner_id keep their foreign keys.
-- '!' is not a BCrypt hash, so nobody can log in as it, and the hyphen makes the name impossible to register.
INSERT INTO users (id, username, password_hash) VALUES ('00000000-0000-0000-0000-0000000000a1', 'pokesim-ai', '!');

ALTER TABLE battles ADD COLUMN ai_comment VARCHAR(200);   -- what the AI said about its latest action
ALTER TABLE battles ADD COLUMN ai_source  VARCHAR(8);     -- LLM or RULES: who chose that action
