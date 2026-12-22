# AI opponent and web frontend

**Why:** battles needed two human accounts, and the only UI was Swagger. Anyone should be able to open the site and
play a battle, and see every existing feature.

**Goals:** a battle against an LLM that starts at once and costs nothing; a UI for auth, dex, moves, teams, lobby,
battles and the public simulation.
**Non-goals:** changing battle rules, LLM commentary or team coaching, accounts for the AI, push updates.

## Approaches considered

| | Trade-off |
|---|---|
| **LLM picks from a numbered list of legal options (chosen)** | Cannot make an illegal move; the prompt stays small |
| LLM plays freely with tools | More flexible, but several calls per turn and needs retries |
| Rule-based only | Free and reliable, but no LLM |

| | Trade-off |
|---|---|
| **React built into the Spring jar (chosen)** | One container, no CORS |
| Separately hosted frontend | Two deployments and CORS |

## Decisions

- Any OpenAI-compatible provider works: `LLM_BASE_URL`, `LLM_MODEL`, `LLM_API_KEY`. Groq's free plan now; Ollama also fits.
- The LLM is called **before** the turn's transaction opens, so a slow provider never holds a database connection. The
  player's and AI's actions are then saved together, so a battle can never be stuck waiting for the AI. The battle's
  version is checked, so a choice made for an older turn is refused (409).
- The AI does not see the action the player just submitted, nor the player's moves: only what a human opponent sees.
- No key, timeout, rate limit or bad answer: a rule-based player (best expected damage) chooses instead. After a failure
  the LLM is skipped for a short while so that players do not wait for a timeout every turn.
- Replacements after a faint are always rule-based: it saves a request and keeps the whole turn in one transaction.
- The AI is a seeded `users` row whose password hash matches nothing, so existing foreign keys keep working.
- Sprites load from PokeAPI's sprite repository; none are stored here.
- The token lives in `sessionStorage`, so two tabs can be two players.
