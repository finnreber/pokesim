# Pokesim

Pokémon battle simulator with Generation 5 (Black/White) rules: build a team, then battle an AI or another player in the browser.
Java 21, Spring Boot, PostgreSQL, React.

Non-commercial fan project. Pokémon is a trademark of Nintendo / Creatures / GAME FREAK / The Pokémon Company.
Data and sprites from [PokéAPI](https://pokeapi.co).

> Work in progress. See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Run it

    cp .env.example .env      # optional: add an LLM key for the AI opponent
    docker compose up --build

Open http://localhost:8080. The API docs are at http://localhost:8080/swagger-ui.html.

## AI opponent

Each turn, an LLM picks from a numbered list of legal options, and sees only what a human opponent could see. Any
OpenAI-compatible API works; set `LLM_BASE_URL`, `LLM_MODEL` and `LLM_API_KEY` in `.env`. If the LLM is missing, slow or
rate limited, a rule-based player takes the turn, so battles never stall.

## Develop

    docker compose up -d db                      # database only
    mvn spring-boot:run                          # API on :8080, reads .env
    cd frontend && npm install && npm run dev    # web app on :5173, forwards /api to :8080

## Tests

    mvn verify                      # needs Docker; coverage in target/site/jacoco/index.html
    cd frontend && npm test
