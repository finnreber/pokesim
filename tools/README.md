# tools/

`generate_seed.py` turns PokeAPI data into a Flyway migration. Applied migrations are frozen, so when the engine learns a
new mechanic, pass the next free version as `--out .../V8__name.sql`: it writes only what the earlier ones lack.
Run it from the repo root with Python 3.9+ (standard library only, no pip install needed):

    python tools/generate_seed.py

Raw API responses are cached in `tools/.cache/` (git-ignored), so reruns are offline.
It also writes `tools/seed_report.txt`: which moves are left out or missing an effect, and why.
Tests: `python -m unittest discover -s tools -p "test_*.py"`.
