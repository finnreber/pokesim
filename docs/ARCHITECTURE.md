# Architecture

## Layers

```mermaid
flowchart TB
    Client[React web app / Swagger UI] --> API
    subgraph Spring Boot app
        API["api: controllers, DTOs, validation, error handler"] --> SVC
        SEC["security: JWT filter, rate limiting"] -.guards.-> API
        SVC["service: use cases, transactions, authorization rules"] --> ENG
        SVC --> REPO["persistence: JPA entities + repositories"]
        ENG["engine: PURE JAVA, no Spring, no DB<br/>Battle, BattleEngine, DamageCalculator, Ruleset"]
    end
    SVC -. "one call per AI turn" .-> LLM[OpenAI-compatible LLM]
    REPO --> DB[(PostgreSQL)]
    SEED[Seeder: PokeAPI -> DB, run once] --> DB
```

Dependency rule: arrows point inward. `engine` imports nothing from the rest of the app, so the
hardest logic is unit-testable in milliseconds and reusable.

## Generations

The game plays by the newest generation it contains, now Gen 5, and keeps only that one ruleset. The numbers are in
`Gen5Rules`, the mechanics in `BattleEngine` and `DamageCalculator`, and species and moves in the database. PokeAPI returns
today's values, so the importer rewinds types, base stats and move values to Gen 5: Clefairy is Normal, not Fairy.

Every Pokemon battles at level 50 (`Ruleset.LEVEL`). `team_members.level` is no longer read.

Whether a move is physical or special is stored with the move. Battles saved before that go by the move's type.
Learnsets are the union of all Gen 3 to 5 games (`version_group` = `gen-5`), because Pokemon keep their moves when they move up.

## Data model

```mermaid
erDiagram
    USERS ||--o{ TEAMS : owns
    TEAMS ||--|{ TEAM_MEMBERS : has
    POKEMON_SPECIES ||--o{ TEAM_MEMBERS : "is a"
    TEAM_MEMBERS ||--|{ TEAM_MEMBER_MOVES : knows
    MOVES ||--o{ TEAM_MEMBER_MOVES : "is a"
    POKEMON_SPECIES ||--o{ LEARNABLE_MOVE : can
    MOVES ||--o{ LEARNABLE_MOVE : "learned via"
    USERS ||--o{ BATTLES : "plays as p1/p2"
    BATTLES ||--o{ BATTLE_EVENTS : logs
    USERS { uuid id string username string password_hash }
    TEAMS { uuid id uuid owner_id string name }
    TEAM_MEMBERS { uuid id int position int level }
    BATTLES { uuid id string ruleset string status bigint seed jsonb state int version }
    BATTLE_EVENTS { bigint id int turn string type string message }
```

- `battles.state` is the serialized `Battle` (jsonb). Each team is snapshotted into the battle so later team
  edits never change a battle in progress.
- `battles.version` is the optimistic-locking column. Two simultaneous action submissions: one wins, the other gets 409.
- `battles.seed` + the action history means any battle can be replayed exactly.

## Endpoints (planned, `/api/v1`)

| | Endpoint | Auth |
|---|---|---|
| Auth | `POST /auth/register`, `POST /auth/login` | public |
| Dex | `GET /species`, `GET /species/{dex}`, `GET /moves`, `GET /moves/{id}` (paginated, filterable) | public |
| Teams | `POST /teams`, `GET /teams`, `GET/PUT/DELETE /teams/{id}` | JWT |
| Battles | `POST /battles`, `POST /battles/ai`, `POST /battles/{id}/join`, `GET /battles/{id}`, `POST /battles/{id}/actions`, `POST /battles/{id}/replacement`, `GET /battles/{id}/events` | JWT |
| Players | `GET /leaderboard`, `GET /players/{username}` | leaderboard public, players JWT |
| Replays | `POST /battles/{id}/share`, `GET /replays/{id}` | share JWT, replay public |
| Demo | `POST /simulate` runs a full random battle and returns the log | public, rate-limited |
| Ops | `GET /actuator/health` | public |

## Battle turn flow

1. Both players `POST /actions` (move or switch). The first is stored as pending; the second triggers resolution.
2. Engine order: switches, then moves by priority then speed (ties random), then burn/poison damage, then faint check.
3. A faint moves the battle to `AWAITING_REPLACEMENT`; the owner calls `/replacement`. All fainted = `FINISHED`.

## AI opponent

`POST /battles/ai` starts a battle against the seeded user `pokesim-ai`. When you submit an action, `BattleService` first
asks `AiOpponent` for its choice, **outside any transaction** because that can take seconds. It then saves both actions in
one transaction, after checking that the battle's `version` has not moved. So a battle is never left waiting for the AI,
and a double click cannot play two turns. `LlmClient` returns an empty answer on any failure and pauses for 30 seconds;
`AiOpponent` then plays its highest-scoring option instead.

## Move effects

Everything a move does besides damage and its status condition is one `MoveEffects` value: stat changes, confusion,
flinching, critical rate, draining, healing. It is stored as JSON (`moves.effects`, and inside saved battles), and an absent
field means "no such effect". That way a new mechanic needs no new column, and battles saved earlier still load.

Applied Flyway migrations never change. `tools/generate_seed.py` therefore writes a new migration holding only what the
earlier ones do not have. PokeAPI has no history for secondary effects, so the Gen 5 differences are listed in the script.

## Abilities

`BattleHooks` lists the points where something a Pokemon has can change a battle: entering, being touched, taking damage,
the end of a turn and so on. Each `Ability` overrides only the hooks it needs, and `BattleEngine` calls every hook without
knowing which ability it is talking to. Effects go back through `HookContext`, so they obey the same rules and produce the
same log as moves do.

A species' abilities are in `pokemon_species.abilities`, the hidden one last. Abilities that need a mechanic this game lacks
(double battles, wild Pokemon) exist but do nothing, and say so in the UI. Mold Breaker works by making the target's
ability read as NONE while a move is carried out.

Two abilities change a Pokemon's type (Forecast, Color Change). `BattlePokemon.types()` answers with the current type, while
saved battles keep the original next to it. Weather made by an ability has no turn limit, stored as 0 turns left.

Hidden Power is Dark with 70 power for everyone, which is
what it works out to when every individual value is 31.

## Moves with a mechanic of their own

Each is one value of `Special`, stored in the move's effects. `BattleEngine` handles those that are attacks or that change how a
move is carried out, `SpecialMoves` the rest. What they leave behind is a number under a `Mark` on the Pokemon (gone when it leaves
battle) or a `SideMark` on a player's half of the field. The first few of each are shown to players, and their order is part of
the API because log events carry the position.

- **Transform** (Ditto): a `BattlePokemon` keeps its own species, stats and moves next to the current ones and gets them back when
  it leaves. Saved battles hold both.
- **Smeargle** knows every move in the database except Chatter, so it needs no Sketch.
- **Baton Pass** interrupts the turn: the battle waits for a replacement although nobody fainted, `MidTurn` remembers the move that is
  still to come, and `replaceFainted` finishes the turn.
- **Power 1** in the database means that the engine works out the power or the damage.
- **Forms** that are chosen before a battle (Rotom, Deoxys, Giratina, ...) are species of their own, with PokeAPI's ids from
  10001 on; `ui.tsx` maps them to the number players know. Forms taken during a battle (Zen Mode, Relic Song) are in `Form`.
- **Illusion**: a `Disguise` on the `BattlePokemon` changes its name in the log and what the opponent's view returns. Damage ends it.
- **U-turn** and the like use the same `MidTurn` pause as Baton Pass; `SideMark.STEPPING_OUT` says that nothing is handed over.
- **Rooms and Gravity** cover the whole field and are stored on both sides, so every check only looks at one.
- **Gender** is rolled from the species' ratio when a battle is created, not chosen in the team editor.

## Held items

`Item` implements the same `BattleHooks` as `Ability`, so the engine runs both through one list. A used, stolen or
knocked-off item becomes `NONE` for the rest of the battle. `team_members.item` stores the choice; an opponent's item is
never sent to the browser or to the language model until the battle log reveals it.

## Two-turn moves and limited choices

`MoveEffects.charge` says how a move spends its first turn, and `Charge` knows which moves still reach a Pokemon in the
air, underground or underwater. A Pokemon remembers three things: the move it is committed to, whether it is resting after
one (Hyper Beam), and the move Choice Band locked. `BattlePokemon.usableMoves()` turns those and PP into the legal choices,
and validation, the AI, the simulator and the web app all use that one answer. All of it is saved with the battle.

## Weather, Protect, Substitute and the like

Weather belongs to the `Battle`; `Weather` holds everything it changes. Mechanics that only one or a few moves have are one
value of `Special` in `MoveEffects`. What they leave on a Pokemon (substitute, seed, trap, Protect streak) is one immutable
`Conditions` value, which is saved with the battle and cleared when the Pokemon leaves. A substitute is hit in `strike`, the
code for a single hit, so a multi-hit move can break it and go on to the Pokemon behind it.

## Live updates

In battles between humans, `BattleSocket` tells both browsers over a WebSocket (`/api/v1/live`) that the battle changed, after
the transaction commits. It sends no battle data: the browser asks the normal API, so what each player may see is decided in
one place. While a turn waits for the second player nothing is sent, because that would reveal that the first has chosen.
The token travels in the first message, since browsers cannot add headers to a WebSocket and URLs end up in logs.

If the connection drops, the web app asks every 3 seconds until it is back (and every 30 seconds while connected, in case a
message got lost). Connections live in memory, so running more than one instance would need a shared channel such as
PostgreSQL LISTEN/NOTIFY. It uses the standard Jakarta API that Tomcat already includes, so there is no extra dependency.

## Ratings

`RatingService` keeps an Elo rating per user (start 1000, at most 32 points per battle) for battles between two people. It runs in
the transaction that finishes the battle, so the battle's version check also guarantees that a result counts once. Both user rows
are locked, always in the same order, before their ratings are read: two battles ending together cannot overwrite each other or
deadlock. A player who simply stops answering is not beaten yet, because turns have no time limit.

## Replays

A replay is the battle's event log on top of the starting teams, which are worked out from the final state, so nothing extra is
stored and battles from before this feature can be shared too. `battles.shared` is off until a player shares the battle; until then the
public `/replays/{id}` answers 404. Moves and items are left out, as in an opponent's view.

## Starting on a small host

Render's free plan gives a tenth of a CPU and cancels a deploy whose port does not open in time. The Dockerfile therefore
unpacks the jar and saves the loaded classes from a rehearsal start (class data sharing), which cuts a start from almost
4 minutes to about 1. The `image` job in CI starts the real image with that little CPU, so a slow start is caught there.

## Web app

`frontend/` is React + TypeScript, built into the jar by the Dockerfile and served from `/`. `replay.ts` applies the
event log one event at a time, which drives the animations for live battles and the public simulation alike. After each
animation the server's state replaces it.

`Stage.tsx` turns each event into pictures and sound as it is shown. `effects.ts` draws attacks on a canvas, one look per
type, in chunky pixels to match the sprites, and only runs while something is moving. `sound.ts` holds an original battle
theme, written as notes, and plays it and all effects with Web Audio, so there are no audio files. The theme plays only during a
battle or a replay, and gets quieter whenever an effect plays. Browsers allow sound only
after a click. With "reduce motion" set in the system, the drawing and the movement are left out.

## Current simplifications (documented, deliberate)

No natures or IV/EV customization, and no double battles: moves that need a partner fail.
Moves that call another move (Metronome, Assist) never pick a two-turn move, and one they pick never lasts several turns.
IV 31 / EV 0 / neutral nature. Sleep lasts 1-3 lost turns, then the Pokemon wakes and acts the same turn.
Moves that need a missing mechanic are not seeded; `tools/seed_report.txt` lists them with the reason.
