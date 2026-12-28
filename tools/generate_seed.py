#!/usr/bin/env python3
"""
PokeAPI -> Flyway migration. V2 seeded the first moves; applied migrations are frozen, so each time the engine learns a
mechanic this writes a NEW migration with only the difference: new rows, plus the effects of moves that were already there.

Why a generator instead of a runtime import?
  * The deployed API never calls PokeAPI (no runtime dependency, no rate limits, deterministic data).
  * The SQL is committed, so every environment (local, CI, Render) gets identical data from Flyway.
  * Raw API responses are cached in tools/.cache/, so re-running is offline and polite to PokeAPI.

Run:  python tools/generate_seed.py            (from the repo root)
Test: python -m unittest discover -s tools -p "test_*.py"

Generation-awareness: PokeAPI returns CURRENT data (Gen 9 values). The game plays by Gen 5 rules, so this script
applies `past_types` and `past_stats` (species) and `past_values` (moves) to rewind to the target generation.
"""
import argparse
import datetime
import json
import re
import sqlite3
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

API = "https://pokeapi.co/api/v2"
TOOLS_DIR = Path(__file__).resolve().parent
ROOT = TOOLS_DIR.parent
CACHE_DIR = TOOLS_DIR / ".cache"
MIGRATIONS = ROOT / "src/main/resources/db/migration"
DEFAULT_OUT = MIGRATIONS / "V22__seed_sinnoh_and_unova.sql"
DEFAULT_REPORT = TOOLS_DIR / "seed_report.txt"

GENERATIONS = {"generation-i": 1, "generation-ii": 2, "generation-iii": 3, "generation-iv": 4,
               "generation-v": 5, "generation-vi": 6, "generation-vii": 7, "generation-viii": 8,
               "generation-ix": 9}

# Chronological order of games. Unknown (newer) version groups are treated as "later than everything".
VERSION_GROUPS = ["red-blue", "yellow", "gold-silver", "crystal", "ruby-sapphire", "emerald",
                  "firered-leafgreen", "colosseum", "xd", "diamond-pearl", "platinum",
                  "heartgold-soulsilver", "black-white", "black-2-white-2", "x-y",
                  "omega-ruby-alpha-sapphire", "sun-moon", "ultra-sun-ultra-moon",
                  "lets-go-pikachu-lets-go-eevee", "sword-shield", "the-isle-of-armor",
                  "the-crown-tundra", "brilliant-diamond-and-shining-pearl", "legends-arceus",
                  "scarlet-violet", "the-teal-mask", "the-indigo-disk"]

# Pokemon keep the moves they learned in older games, so a species can use what any of these teach it.
LEARN_GROUPS = {"ruby-sapphire", "emerald", "firered-leafgreen", "diamond-pearl", "platinum", "heartgold-soulsilver",
                "black-white", "black-2-white-2"}
LEARNSET = "gen-5"         # what the database calls that union
LAST_MOVE_GENERATION = 5

# PokeAPI move "meta.category" values that need no special mechanic. Every other move has to be in SPECIAL_MOVES or WEATHER_MOVES.
INCLUDED_CATEGORIES = {"damage", "ailment", "damage-ailment", "damage-lower", "damage-raise", "net-good-stats", "swagger",
                       "heal", "damage-heal"}

# The first is not a real move, the second only teaches Smeargle its moves: here it simply knows them.
UNSUPPORTED_MOVES = {"struggle", "sketch"}
# Smeargle can sketch every move but these.
UNSKETCHABLE = UNSUPPORTED_MOVES | {"chatter"}

LEARN_METHODS = {"level-up", "machine", "tutor", "egg"}
AILMENT_MAP = {"paralysis": "PARALYSIS", "sleep": "SLEEP", "freeze": "FREEZE", "burn": "BURN",
               "poison": "POISON"}
BADLY_POISONS = {"toxic", "poison-fang"}           # PokeAPI calls these plain "poison"
STAGE_NAMES = {"attack": "ATTACK", "defense": "DEFENSE", "special-attack": "SP_ATTACK", "special-defense": "SP_DEFENSE",
               "speed": "SPEED", "accuracy": "ACCURACY", "evasion": "EVASION"}

# PokeAPI has no history for secondary effects, so these are the Gen 5 values where they differ from today's.
GEN5_STAT_CHANGES = {"string-shot": [("SPEED", -1)], "sweet-scent": [("EVASION", -1)], "rapid-spin": [], "skull-bash": [("DEFENSE", 1)]}
GEN5_CONFUSION = {"chatter": 31}   # a loud recording
GEN5_AILMENTS = {"poison-fang": ("BADLY_POISONED", 30), "secret-power": ("PARALYSIS", 30)}   # the latter as in a building
CHARGE_MOVES = {"solar-beam": "IN_PLACE", "sky-attack": "IN_PLACE", "razor-wind": "IN_PLACE", "skull-bash": "IN_PLACE",
                "fly": "IN_THE_AIR", "bounce": "IN_THE_AIR", "dig": "UNDERGROUND", "dive": "UNDERWATER",
                "shadow-force": "VANISHED", "sky-drop": "IN_THE_AIR", "freeze-shock": "IN_PLACE", "ice-burn": "IN_PLACE"}
RECHARGE_MOVES = {"hyper-beam", "blast-burn", "frenzy-plant", "hydro-cannon", "giga-impact", "rock-wrecker", "roar-of-time"}
WEATHER_MOVES = {"rain-dance": "RAIN", "sunny-day": "SUN", "sandstorm": "SANDSTORM", "hail": "HAIL"}
SPECIAL_MOVES = {"protect": "PROTECT", "detect": "PROTECT", "endure": "ENDURE", "substitute": "SUBSTITUTE", "leech-seed": "LEECH_SEED",
                 "mean-look": "PREVENT_ESCAPE", "block": "PREVENT_ESCAPE", "spider-web": "PREVENT_ESCAPE", "rapid-spin": "FREE_USER",
                 "counter": "COUNTER", "mirror-coat": "MIRROR_COAT", "jump-kick": "CRASH", "high-jump-kick": "CRASH",
                 "moonlight": "WEATHER_HEAL", "synthesis": "WEATHER_HEAL", "morning-sun": "WEATHER_HEAL",
                 # attacks
                 "eruption": "HP_POWER", "water-spout": "HP_POWER", "flail": "FLAIL", "reversal": "FLAIL", "low-kick": "LOW_KICK",
                 "facade": "FACADE", "smelling-salts": "SMELLING_SALTS", "revenge": "REVENGE", "pursuit": "PURSUIT",
                 "fury-cutter": "FURY_CUTTER", "rollout": "ROLL", "ice-ball": "ROLL", "spit-up": "SPIT_UP", "beat-up": "BEAT_UP",
                 "triple-kick": "TRIPLE_KICK", "magnitude": "MAGNITUDE", "present": "PRESENT", "seismic-toss": "LEVEL_DAMAGE",
                 "night-shade": "LEVEL_DAMAGE", "sonic-boom": "TWENTY_DAMAGE", "dragon-rage": "FORTY_DAMAGE", "psywave": "PSYWAVE",
                 "super-fang": "HALF_HP", "endeavor": "ENDEAVOR", "fissure": "ONE_HIT_KO", "guillotine": "ONE_HIT_KO",
                 "horn-drill": "ONE_HIT_KO", "sheer-cold": "ONE_HIT_KO", "tri-attack": "TRI_ATTACK", "dream-eater": "DREAM_EATER",
                 "snore": "SNORE", "fake-out": "FAKE_OUT", "false-swipe": "FALSE_SWIPE", "focus-punch": "FOCUS_PUNCH",
                 "self-destruct": "SELF_KO", "explosion": "SELF_KO", "thrash": "RAMPAGE", "petal-dance": "RAMPAGE",
                 "outrage": "RAMPAGE", "uproar": "UPROAR", "rage": "RAGE", "bide": "BIDE", "future-sight": "DELAYED",
                 "doom-desire": "DELAYED",
                 # everything else
                 "metronome": "METRONOME", "assist": "ASSIST", "sleep-talk": "SLEEP_TALK", "nature-power": "NATURE_POWER",
                 "mirror-move": "MIRROR_MOVE", "mimic": "MIMIC", "transform": "TRANSFORM", "attract": "ATTRACT", "taunt": "TAUNT",
                 "encore": "ENCORE", "disable": "DISABLE", "torment": "TORMENT", "imprison": "IMPRISON", "spite": "SPITE",
                 "yawn": "YAWN", "nightmare": "NIGHTMARE", "curse": "CURSE", "foresight": "IDENTIFY", "odor-sleuth": "IDENTIFY",
                 "roar": "FORCE_OUT", "whirlwind": "FORCE_OUT", "perish-song": "PERISH_SONG", "destiny-bond": "DESTINY_BOND",
                 "grudge": "GRUDGE", "memento": "MEMENTO", "spikes": "SPIKES", "reflect": "REFLECT", "light-screen": "LIGHT_SCREEN",
                 "safeguard": "SAFEGUARD", "mist": "MIST", "wish": "WISH", "aromatherapy": "CURE_TEAM", "heal-bell": "CURE_TEAM",
                 "refresh": "REFRESH", "rest": "REST", "ingrain": "INGRAIN", "baton-pass": "BATON_PASS", "belly-drum": "BELLY_DRUM",
                 "focus-energy": "FOCUS_ENERGY", "charge": "CHARGE_UP", "stockpile": "STOCKPILE", "swallow": "SWALLOW",
                 "lock-on": "LOCK_ON", "mind-reader": "LOCK_ON", "magic-coat": "MAGIC_COAT", "snatch": "SNATCH",
                 "mud-sport": "MUD_SPORT", "water-sport": "WATER_SPORT", "recycle": "RECYCLE", "conversion": "CONVERSION",
                 "conversion-2": "CONVERSION_2", "camouflage": "CAMOUFLAGE", "haze": "HAZE", "psych-up": "PSYCH_UP",
                 "pain-split": "PAIN_SPLIT", "role-play": "ROLE_PLAY", "skill-swap": "SKILL_SWAP", "trick": "TRICK",
                 "follow-me": "NEEDS_PARTNER", "helping-hand": "NEEDS_PARTNER", "splash": "NOTHING", "teleport": "NOTHING",
                 # Sinnoh and Unova
                 "acrobatics": "ACROBATICS", "assurance": "ASSURANCE", "avalanche": "REVENGE", "brine": "BRINE",
                 "crush-grip": "WRING_OUT", "wring-out": "WRING_OUT", "echoed-voice": "ECHOED_VOICE",
                 "electro-ball": "ELECTRO_BALL", "gyro-ball": "GYRO_BALL", "heat-crash": "HEAVY_SLAM",
                 "heavy-slam": "HEAVY_SLAM", "grass-knot": "LOW_KICK", "hex": "HEX", "venoshock": "VENOSHOCK",
                 "wake-up-slap": "WAKE_UP_SLAP", "payback": "PAYBACK", "punishment": "PUNISHMENT",
                 "stored-power": "STORED_POWER", "retaliate": "RETALIATE", "trump-card": "TRUMP_CARD", "fusion-bolt": "FUSION",
                 "fusion-flare": "FUSION", "foul-play": "FOUL_PLAY", "chip-away": "IGNORE_STAGES",
                 "sacred-sword": "IGNORE_STAGES", "psyshock": "PHYSICAL_DEFENSE", "psystrike": "PHYSICAL_DEFENSE",
                 "secret-sword": "PHYSICAL_DEFENSE", "judgment": "ITEM_TYPE", "techno-blast": "ITEM_TYPE", "fling": "FLING",
                 "natural-gift": "NATURAL_GIFT", "final-gambit": "FINAL_GAMBIT", "last-resort": "LAST_RESORT",
                 "sucker-punch": "SUCKER_PUNCH", "synchronoise": "SHARED_TYPE", "clear-smog": "CLEAR_STAGES",
                 "circle-throw": "DRAG_OUT", "dragon-tail": "DRAG_OUT", "u-turn": "SWITCH_OUT", "volt-switch": "SWITCH_OUT",
                 "bug-bite": "EAT_BERRY", "pluck": "EAT_BERRY", "incinerate": "BURN_BERRY", "feint": "BREAK_PROTECT",
                 "shadow-force": "BREAK_PROTECT", "smack-down": "SMACK_DOWN", "relic-song": "RELIC_SONG",
                 "sky-drop": "SKY_DROP", "copycat": "COPYCAT", "me-first": "ME_FIRST", "toxic-spikes": "TOXIC_SPIKES",
                 "stealth-rock": "STEALTH_ROCK", "captivate": "CAPTIVATE", "embargo": "EMBARGO", "heal-block": "HEAL_BLOCK",
                 "gastro-acid": "GASTRO_ACID", "worry-seed": "WORRY_SEED", "simple-beam": "SIMPLE_BEAM",
                 "entrainment": "ENTRAINMENT", "soak": "SOAK", "telekinesis": "TELEKINESIS", "miracle-eye": "MIRACLE_EYE",
                 "defog": "DEFOG", "psycho-shift": "PSYCHO_SHIFT", "trick-room": "TRICK_ROOM", "gravity": "GRAVITY",
                 "magic-room": "MAGIC_ROOM", "wonder-room": "WONDER_ROOM", "quick-guard": "QUICK_GUARD",
                 "wide-guard": "WIDE_GUARD", "tailwind": "TAILWIND", "lucky-chant": "LUCKY_CHANT", "aqua-ring": "AQUA_RING",
                 "magnet-rise": "MAGNET_RISE", "autotomize": "AUTOTOMIZE", "roost": "ROOST", "acupressure": "ACUPRESSURE",
                 "power-trick": "POWER_TRICK", "healing-wish": "HEALING_WISH", "lunar-dance": "LUNAR_DANCE", "bestow": "BESTOW",
                 "reflect-type": "REFLECT_TYPE", "heal-pulse": "HEAL_PULSE", "guard-split": "GUARD_SPLIT",
                 "power-split": "POWER_SPLIT", "guard-swap": "GUARD_SWAP", "power-swap": "POWER_SWAP",
                 "heart-swap": "HEART_SWAP", "metal-burst": "METAL_BURST", "switcheroo": "TRICK", "after-you": "NEEDS_PARTNER",
                 "ally-switch": "NEEDS_PARTNER", "rage-powder": "NEEDS_PARTNER", "quash": "NEEDS_PARTNER"}
# PokeAPI files these under "unique" although stat changes are all they do.
PLAIN_MOVES = {"shell-smash"}
# The engine works these out itself, so what PokeAPI says about their stats, healing or hits must not happen twice.
WHOLLY_SPECIAL = {"memento", "stockpile", "swallow", "triple-kick", "beat-up", "captivate", "heal-pulse"}
NO_POWER_OF_THEIR_OWN = {"counter", "mirror-coat", "bide", "metal-burst"}   # it depends on the damage taken
# Hidden Power depends on individual values. All of ours are 31, which makes it Dark with 70 power.
GEN5_VALUES = {"hidden-power": {"type": "dark", "power": 70}, "luster-purge": {"power": 70},
               "return": {"power": 102}, "frustration": {"power": 102}}   # as strong as friendship can make them
                 # PokeAPI lacks the latter's history
# Forms that play differently and are chosen before the battle. PokeAPI numbers them from 10001 on. Forms that Pokemon take in the
# middle of a battle are in the engine.
FORMS = {10001: 386, 10002: 386, 10003: 386, 10004: 413, 10005: 413, 10006: 492, 10007: 487, 10008: 479, 10009: 479, 10010: 479, 10011: 479,
         10012: 479, 10016: 550, 10019: 641, 10020: 642, 10021: 645, 10022: 646, 10023: 646}
ONLY_BY_FORM = {10008: "overheat", 10009: "hydro-pump", 10010: "blizzard", 10011: "air-slash", 10012: "leaf-storm"}   # Rotom's appliances teach these
ONLY_AT_EVENTS = {494: "v-create"}
LAST_ABILITY = 164   # what the engine knows; ability ids are in order of introduction
# PokeAPI does not say which moves touch the target. These are the damaging ones that do.
CONTACT_MOVES = {
    "pound", "mega-punch", "scratch", "vice-grip", "cut", "bind", "slam", "stomp", "mega-kick", "headbutt", "horn-attack", "tackle",
    "body-slam", "wrap", "take-down", "double-edge", "strength", "quick-attack", "constrict", "dizzy-punch", "hyper-fang", "slash",
    "rapid-spin", "extreme-speed", "karate-chop", "jump-kick", "rolling-kick", "submission", "high-jump-kick", "mach-punch",
    "dynamic-punch", "vital-throw", "cross-chop", "rock-smash", "brick-break", "sky-uppercut", "superpower", "fire-punch",
    "flame-wheel", "covet", "feint-attack", "ice-punch", "thunder-punch", "spark", "wing-attack", "peck", "drill-peck", "aerial-ace", "vine-whip",
    "poison-fang", "bite", "thief", "crunch", "knock-off", "waterfall", "clamp", "crabhammer", "lick", "astonish",
    "shadow-punch", "steel-wing", "iron-tail", "metal-claw", "meteor-mash", "megahorn", "leech-life", "dragon-claw",
    "skull-bash", "fly", "bounce", "dig", "dive", "double-slap", "comet-punch", "fury-attack", "fury-swipes", "double-kick",
    "needle-arm", "crush-claw", "leaf-blade", "blaze-kick", "poison-tail", "arm-thrust",
    "flail", "reversal", "low-kick", "facade", "smelling-salts", "revenge", "pursuit", "fury-cutter", "rollout", "ice-ball", "triple-kick",
    "seismic-toss", "super-fang", "endeavor", "guillotine", "horn-drill", "fake-out", "false-swipe", "focus-punch", "thrash", "petal-dance",
    "outrage", "rage", "bide", "return", "frustration",
    "acrobatics", "aqua-jet", "aqua-tail", "assurance", "avalanche", "bolt-strike", "brave-bird", "bug-bite", "bullet-punch",
    "chip-away", "circle-throw", "close-combat", "cross-poison", "crush-grip", "double-hit", "dragon-rush", "dragon-tail", "drain-punch",
    "drill-run", "dual-chop", "final-gambit", "fire-fang", "flame-charge", "flare-blitz", "force-palm", "foul-play", "gear-grind",
    "giga-impact", "grass-knot", "gyro-ball", "hammer-arm", "head-charge", "head-smash", "heart-stamp", "heat-crash", "heavy-slam",
    "horn-leech", "ice-fang", "iron-head", "last-resort", "low-sweep", "night-slash", "payback", "pluck", "poison-jab",
    "power-whip", "punishment", "razor-shell", "retaliate", "rock-climb", "sacred-sword", "shadow-claw", "shadow-force", "shadow-sneak",
    "sky-drop", "steamroller", "storm-throw", "sucker-punch", "tail-slap", "thunder-fang", "trump-card", "u-turn", "v-create",
    "wake-up-slap", "wild-charge", "wood-hammer", "wring-out", "x-scissor", "zen-headbutt",
}
STAT_NAMES = {"hp": "hp", "attack": "attack", "defense": "defense", "special-attack": "sp_attack",
              "special-defense": "sp_defense", "speed": "speed"}


# ----------------------------------------------------------------------------- pure helpers (unit tested)

def gen_number(name):
    return GENERATIONS[name]


def vg_order(name):
    try:
        return VERSION_GROUPS.index(name)
    except ValueError:
        return len(VERSION_GROUPS)   # newer than anything listed


def generation_of_dex(dex):
    dex = FORMS.get(dex, dex)
    for upper, gen in ((151, 1), (251, 2), (386, 3), (493, 4), (649, 5), (721, 6), (809, 7), (905, 8)):
        if dex <= upper:
            return gen
    return 9


def valid_types(target_gen):
    base = {"NORMAL", "FIRE", "WATER", "ELECTRIC", "GRASS", "ICE", "FIGHTING", "POISON", "GROUND",
            "FLYING", "PSYCHIC", "BUG", "ROCK", "GHOST", "DRAGON"}
    if target_gen >= 2:
        base |= {"DARK", "STEEL"}
    if target_gen >= 6:
        base |= {"FAIRY"}
    return base


def resolve_types(pokemon, target_gen):
    """past_types entry = the types that applied up to and including that generation."""
    candidates = [(gen_number(e["generation"]["name"]), e["types"])
                  for e in pokemon.get("past_types", [])
                  if gen_number(e["generation"]["name"]) >= target_gen]
    raw = min(candidates, key=lambda c: c[0])[1] if candidates else pokemon["types"]
    return [t["type"]["name"].upper() for t in sorted(raw, key=lambda t: t["slot"])]


def resolve_abilities(pokemon, target_gen):
    """Like types, but per slot: the earliest past entry at or after the target generation wins, and may say "none"."""
    slots = {a["slot"]: a["ability"] for a in pokemon.get("abilities", [])}
    past = sorted((e for e in pokemon.get("past_abilities", []) if gen_number(e["generation"]["name"]) >= target_gen),
                  key=lambda e: gen_number(e["generation"]["name"]), reverse=True)
    for entry in past:
        slots.update({a["slot"]: a["ability"] for a in entry["abilities"]})
    # Slot 3 is the hidden ability. Some have the same one twice.
    found = [slots[s] for s in (1, 2, 3) if slots.get(s) and int(slots[s]["url"].rstrip("/").split("/")[-1]) <= LAST_ABILITY]
    return list(dict.fromkeys(a["name"].upper().replace("-", "_") for a in found))


def resolve_base_stats(pokemon, target_gen):
    """past_stats works like past_types, but an entry lists only the stats that changed after it."""
    stats = {STAT_NAMES[s["stat"]["name"]]: s["base_stat"] for s in pokemon["stats"]}
    for entry in sorted(pokemon.get("past_stats", []), key=lambda e: gen_number(e["generation"]["name"]), reverse=True):
        if gen_number(entry["generation"]["name"]) >= target_gen:
            stats.update({STAT_NAMES[s["stat"]["name"]]: s["base_stat"] for s in entry["stats"]})
    missing = set(STAT_NAMES.values()) - set(stats)
    if missing:
        raise ValueError(f"{pokemon['name']}: missing stats {missing}")
    return stats


def learnable_moves(pokemon):
    return {m["move"]["name"] for m in pokemon["moves"]
            for d in m["version_group_details"]
            if d["version_group"]["name"] in LEARN_GROUPS and d["move_learn_method"]["name"] in LEARN_METHODS}


def resolve_move_values(move, version_group):
    """Start from current values, then rewind: for each field the EARLIEST past_values entry at or after
    the target game that mentions it holds the value that was in effect at the target game."""
    values = {"power": move.get("power"), "accuracy": move.get("accuracy"), "pp": move.get("pp"),
              "type": move["type"]["name"]}
    target = vg_order(version_group)
    later = sorted((pv for pv in move.get("past_values", []) if vg_order(pv["version_group"]["name"]) >= target),
                   key=lambda pv: vg_order(pv["version_group"]["name"]))
    settled = set()
    for pv in later:
        for field in ("power", "accuracy", "pp"):
            if field not in settled and pv.get(field) is not None:
                values[field] = pv[field]
                settled.add(field)
        if "type" not in settled and pv.get("type"):
            values["type"] = pv["type"]["name"]
            settled.add("type")
    return values


def map_ailment(move_name, meta):
    raw = ((meta or {}).get("ailment") or {}).get("name", "none")
    mapped = AILMENT_MAP.get(raw, "NONE")
    if mapped == "POISON" and move_name in BADLY_POISONS:
        mapped = "BADLY_POISONED"
    return mapped, raw


def recoil_divisor(meta):
    drain = (meta or {}).get("drain") or 0
    return round(100 / -drain) if drain < 0 else 0


def build_effects(move):
    """Everything besides damage and status, shaped like the engine's MoveEffects. Leaves out whatever does not apply."""
    name, meta = move["name"], move.get("meta") or {}
    category = (meta.get("category") or {}).get("name")
    status = move["damage_class"]["name"] == "status"
    if name in WHOLLY_SPECIAL:
        return {"special": SPECIAL_MOVES[name]} | ({"contact": True} if name in CONTACT_MOVES else {})
    changes = GEN5_STAT_CHANGES.get(name)
    if changes is None:
        changes = [(STAGE_NAMES[c["stat"]["name"]], c["change"]) for c in move.get("stat_changes") or []]
    effects = {}
    if changes:
        effects["statChanges"] = [{"stat": stat, "stages": stages} for stat, stages in changes]
        effects["statChance"] = 100 if status else meta.get("stat_chance") or 100
        if category == "damage-raise" or name == "skull-bash" or (move.get("target") or {}).get("name") in ("user", "user-and-allies"):
            effects["onUser"] = True
    if (meta.get("ailment") or {}).get("name") == "confusion":
        effects["confusionChance"] = GEN5_CONFUSION.get(name) or (100 if status else meta.get("ailment_chance") or 100)
    if meta.get("flinch_chance"):
        effects["flinchChance"] = meta["flinch_chance"]
    if meta.get("crit_rate"):
        effects["critStage"] = meta["crit_rate"]
    if (meta.get("drain") or 0) > 0:
        effects["drainPercent"] = meta["drain"]
    if meta.get("healing"):
        effects["healPercent"] = meta["healing"]
    if name in CHARGE_MOVES:
        effects["charge"] = CHARGE_MOVES[name]
    if name in RECHARGE_MOVES:
        effects["recharge"] = True
    if name == "knock-off":
        effects["knocksOffItem"] = True
    if name in ("thief", "covet"):
        effects["stealsItem"] = True
    if meta.get("max_hits"):
        effects["minHits"], effects["maxHits"] = meta["min_hits"], meta["max_hits"]
    if name in WEATHER_MOVES:
        effects["weather"] = WEATHER_MOVES[name]
    if name in SPECIAL_MOVES:
        effects["special"] = SPECIAL_MOVES[name]
    elif (meta.get("ailment") or {}).get("name") == "trap":
        effects["special"] = "TRAP"
    if name in CONTACT_MOVES:
        effects["contact"] = True
    return effects


def build_move_row(move, version_group, target_gen):
    """Returns (row | None, exclusion_reason | None, stripped_effects)."""
    name = move["name"]
    if name in UNSUPPORTED_MOVES:
        return None, "engine does not support this mechanic yet (blocklist)", []
    meta = move.get("meta") or {}
    category = (meta.get("category") or {}).get("name", "unknown")
    if category not in INCLUDED_CATEGORIES and name not in WEATHER_MOVES and name not in SPECIAL_MOVES and name not in PLAIN_MOVES:
        return None, f"category '{category}' not supported", []
    generation = gen_number(move["generation"]["name"])
    if generation > min(target_gen, LAST_MOVE_GENERATION):
        return None, f"introduced in generation {generation}", []

    values = resolve_move_values(move, version_group) | GEN5_VALUES.get(name, {})
    move_type = values["type"].upper()
    if move_type not in valid_types(target_gen):
        return None, f"type {move_type} does not exist in generation {target_gen}", []
    if not values["pp"]:
        return None, "no PP value", []

    ailment, raw_ailment = map_ailment(name, meta)
    effects = build_effects(move)
    stripped = []
    if move["damage_class"]["name"] == "status" or name in NO_POWER_OF_THEIR_OWN:
        if ailment == "NONE" and not effects:
            return None, f"status move with unsupported effect ({raw_ailment})", []
        power, chance = 0, 100
    else:
        if not values["power"] and name not in SPECIAL_MOVES:
            return None, "no fixed base power", []
        power = values["power"] or 1   # 1 means that it varies, or that the damage is fixed: the engine knows
        chance = meta.get("ailment_chance") or 0
        if ailment == "NONE":
            chance = 0
            if raw_ailment not in ("none", "confusion", "trap") and name not in SPECIAL_MOVES:
                stripped.append(f"ailment '{raw_ailment}'")
        elif chance == 0:
            chance = 100

    if name in GEN5_AILMENTS:
        ailment, chance = GEN5_AILMENTS[name]

    row = {"id": move["id"], "name": name, "generation": generation, "type": move_type, "power": power,
           "accuracy": values["accuracy"], "pp": values["pp"], "priority": move.get("priority", 0),
           "ailment": ailment, "ailment_chance": chance, "recoil_divisor": recoil_divisor(meta), "category": move["damage_class"]["name"].upper(), "effects": effects}
    return row, None, stripped


def build_species_row(pokemon, target_gen):
    types = resolve_types(pokemon, target_gen)
    stats = resolve_base_stats(pokemon, target_gen)
    return {"id": pokemon["id"], "dex_number": pokemon["id"], "name": pokemon["name"],
            "generation": generation_of_dex(pokemon["id"]), "primary_type": types[0],
            "secondary_type": types[1] if len(types) > 1 else None,
            "base_hp": stats["hp"], "base_attack": stats["attack"], "base_defense": stats["defense"],
            "base_sp_attack": stats["sp_attack"], "base_sp_defense": stats["sp_defense"],
            "base_speed": stats["speed"], "abilities": resolve_abilities(pokemon, target_gen), "gender_rate": pokemon["gender_rate"], "weight": pokemon["weight"],
            "evolves": pokemon["evolves"]}


def sql_value(v):
    if v is None:
        return "NULL"
    if isinstance(v, int):
        return str(v)
    if isinstance(v, (dict, list)):
        v = json.dumps(v)
    return "'" + str(v).replace("'", "''") + "'"


def insert_statement(table, columns, rows):
    lines = [f"INSERT INTO {table} ({', '.join(columns)}) VALUES"]
    lines.append(",\n".join("  (" + ", ".join(sql_value(r[c]) for c in columns) + ")" for r in rows) + ";")
    return "\n".join(lines)


SPECIES_COLS = ["id", "dex_number", "name", "generation", "primary_type", "secondary_type", "base_hp",
                "base_attack", "base_defense", "base_sp_attack", "base_sp_defense", "base_speed", "gender_rate", "weight", "evolves", "abilities"]
MOVE_COLS = ["id", "name", "generation", "type", "power", "accuracy", "pp", "priority", "ailment",
             "ailment_chance", "recoil_divisor", "category", "effects"]


def load_seeded(migrations, before):
    """What the earlier migrations already put in the database: run them in SQLite and look."""
    con = sqlite3.connect(":memory:")
    number = lambda path: int(re.match(r"V(\d+)__", path.name).group(1))
    for path in sorted(migrations.glob("V*.sql"), key=number):
        sql = path.read_text(encoding="utf-8")
        if number(path) < before and re.search(r"(CREATE|INSERT INTO|DELETE FROM|ALTER|UPDATE).*\b(moves|learnable_move|pokemon_species)\b", sql):
            con.executescript("\n".join(l for l in sql.splitlines() if not l.startswith("SELECT setval")))

    def rows(table, columns, json_column):
        return {r[0]: dict(zip(columns, r)) | {json_column: json.loads(r[-1])}
                for r in con.execute(f"SELECT {', '.join(columns)} FROM {table}")}

    seeded = {"species": rows("pokemon_species", SPECIES_COLS, "abilities"), "moves": rows("moves", MOVE_COLS, "effects"),
              "learnable": set(con.execute("SELECT species_id, move_id, version_group FROM learnable_move"))}
    con.close()
    return seeded


def generate_sql(species_rows, move_rows, learn_rows, seeded, generated_on):
    """Only the difference from what is already seeded."""
    updates = []
    for table, key, rows in (("pokemon_species", "species", species_rows), ("moves", "moves", move_rows)):
        for row in rows:
            old = seeded[key].get(row["id"])
            if not old:
                continue
            changed = [c for c in old if old[c] != row[c]]
            if changed:
                values = ", ".join(f"{c} = {sql_value(row[c])}" for c in changed)
                updates.append(f"UPDATE {table} SET {values} WHERE id = {row['id']};   -- {row['name']}")
    new_species = [r for r in species_rows if r["id"] not in seeded["species"]]
    new_moves = [r for r in move_rows if r["id"] not in seeded["moves"]]
    new_learn = [r for r in learn_rows if (r["species_id"], r["move_id"], r["version_group"]) not in seeded["learnable"]]

    parts = [f"-- GENERATED by tools/generate_seed.py on {generated_on} from PokeAPI. Do not edit by hand.",
             "-- Only what differs from the earlier migrations.", ""]
    parts += updates
    current = {(r["species_id"], r["move_id"], r["version_group"]) for r in learn_rows}
    for species_id, move_id, group in sorted(r for r in seeded["learnable"] if r[2] == LEARNSET and r not in current):
        parts.append(f"DELETE FROM learnable_move WHERE species_id = {species_id} AND move_id = {move_id} AND version_group = {sql_value(group)};")
    for table, columns, rows in (("pokemon_species", SPECIES_COLS, new_species), ("moves", MOVE_COLS, new_moves),
                                 ("learnable_move", ["species_id", "move_id", "version_group"], new_learn)):
        if rows:
            parts += ["", insert_statement(table, columns, rows)]
    parts += ["", "-- Explicit ids were inserted, so move the serial counters past them.",
              "SELECT setval(pg_get_serial_sequence('pokemon_species', 'id'), (SELECT MAX(id) FROM pokemon_species));",
              "SELECT setval(pg_get_serial_sequence('moves', 'id'), (SELECT MAX(id) FROM moves));", ""]
    return "\n".join(parts)


# ----------------------------------------------------------------------------- network + orchestration

def fetch(path):
    CACHE_DIR.mkdir(parents=True, exist_ok=True)
    cache_file = CACHE_DIR / (path.strip("/").replace("/", "_") + ".json")
    if cache_file.exists():
        return json.loads(cache_file.read_text(encoding="utf-8"))
    url = f"{API}/{path.strip('/')}"
    last_error = None
    for attempt in range(4):
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "pokesim-seed-generator (portfolio project)"})
            with urllib.request.urlopen(request, timeout=30) as response:
                data = json.loads(response.read().decode("utf-8"))
            cache_file.write_text(json.dumps(data), encoding="utf-8")
            time.sleep(0.1)
            return data
        except (urllib.error.URLError, TimeoutError) as error:
            last_error = error
            time.sleep(2 ** attempt)
    raise RuntimeError(f"Could not fetch {url}: {last_error}")


def build_dataset(fetch_fn, dex_max, version_group, target_gen):
    pokemon_by_id = {}
    kinds = {dex: fetch_fn(f"pokemon-species/{dex}") for dex in range(1, dex_max + 1)}
    evolved_from = {(k.get("evolves_from_species") or {}).get("name") for k in kinds.values()}
    for dex in [*range(1, dex_max + 1), *(form for form, of in FORMS.items() if of <= dex_max)]:
        kind = kinds[FORMS.get(dex, dex)]
        # A form keeps PokeAPI's name for it. The usual form just has the name of the species: "giratina", not "giratina-altered".
        pokemon_by_id[dex] = fetch_fn(f"pokemon/{dex}") | {"gender_rate": kind["gender_rate"], "evolves": kind["name"] in evolved_from}
        if dex not in FORMS:
            pokemon_by_id[dex] |= {"name": kind["name"]}
        if dex % 25 == 0:
            print(f"  fetched {dex}/{dex_max} species", file=sys.stderr)

    learnsets = {dex: learnable_moves(p) | {extra[dex] for extra in (ONLY_BY_FORM, ONLY_AT_EVENTS) if dex in extra} for dex, p in pokemon_by_id.items()}
    all_move_names = sorted(set().union(*learnsets.values()))
    print(f"  {len(all_move_names)} distinct moves to resolve", file=sys.stderr)

    move_rows, excluded, stripped_log = {}, {}, {}
    for i, name in enumerate(all_move_names, 1):
        row, reason, stripped = build_move_row(fetch_fn(f"move/{name}"), version_group, target_gen)
        if row:
            move_rows[name] = row
            if stripped:
                stripped_log[name] = stripped
        else:
            excluded[name] = reason
        if i % 50 == 0:
            print(f"  resolved {i}/{len(all_move_names)} moves", file=sys.stderr)

    species_rows, learn_rows, no_moves, past_type_notes = [], [], [], []
    for dex, pokemon in pokemon_by_id.items():
        known = move_rows.keys() - UNSKETCHABLE if "sketch" in learnsets[dex] else learnsets[dex]
        kept = sorted(move_rows[m]["id"] for m in known if m in move_rows)
        if not kept:
            no_moves.append(pokemon["name"])
            continue
        row = build_species_row(pokemon, target_gen)
        current = [t["type"]["name"].upper() for t in sorted(pokemon["types"], key=lambda t: t["slot"])]
        if [row["primary_type"]] + ([row["secondary_type"]] if row["secondary_type"] else []) != current:
            past_type_notes.append(f"{pokemon['name']}: {current} -> {row['primary_type']}/{row['secondary_type']}")
        species_rows.append(row)
        learn_rows.extend({"species_id": dex, "move_id": mid, "version_group": LEARNSET} for mid in kept)

    used_ids = {r["move_id"] for r in learn_rows}
    final_moves = sorted((r for r in move_rows.values() if r["id"] in used_ids), key=lambda r: r["id"])
    report = {"species": len(species_rows), "moves": len(final_moves), "learnable": len(learn_rows),
              "excluded": excluded, "stripped": stripped_log, "no_moves": no_moves, "past_types": past_type_notes}
    return species_rows, final_moves, learn_rows, report


def format_report(report):
    lines = [f"Species seeded: {report['species']}", f"Moves seeded: {report['moves']}",
             f"Learnset rows: {report['learnable']}", "",
             f"Species excluded (no supported moves): {report['no_moves'] or 'none'}", "",
             "Species whose types were rewound to the target generation:", *[f"  {n}" for n in report["past_types"]],
             "", "Moves seeded with secondary effects STRIPPED (engine cannot model them yet):",
             *[f"  {m}: {', '.join(e)}" for m, e in sorted(report["stripped"].items())],
             "", "Moves excluded:", *[f"  {m}: {r}" for m, r in sorted(report["excluded"].items())]]
    return "\n".join(lines) + "\n"


def sanity_warnings(report):
    """A silent over-filter once cost us most of the moves; make that loud next time."""
    warnings = []
    species = max(report["species"], 1)
    if report["learnable"] / species < 12:
        warnings.append(f"only {report['learnable'] / species:.0f} moves per species on average (expected ~15-30 with the current engine scope). "
                        "Check the exclusion reasons in the report: a category name may not match the API.")
    if report["moves"] < 100:
        warnings.append(f"only {report['moves']} moves seeded (expected 120+).")
    return warnings


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--dex-max", type=int, default=649)
    parser.add_argument("--version-group", default="black-2-white-2")
    parser.add_argument("--target-gen", type=int, default=5)
    parser.add_argument("--out", type=Path, default=DEFAULT_OUT)
    parser.add_argument("--report", type=Path, default=DEFAULT_REPORT)
    args = parser.parse_args()

    print("Fetching from PokeAPI (cached in tools/.cache)...", file=sys.stderr)
    species, moves, learn, report = build_dataset(fetch, args.dex_max, args.version_group, args.target_gen)
    seeded = load_seeded(MIGRATIONS, before=int(re.match(r"V(\d+)__", args.out.name).group(1)))
    args.out.write_text(generate_sql(species, moves, learn, seeded, datetime.date.today()), encoding="utf-8")
    args.report.write_text(format_report(report), encoding="utf-8")
    print(f"Wrote {args.out}\nWrote {args.report}\n"
          f"{report['species']} species, {report['moves']} moves, {report['learnable']} learnset rows", file=sys.stderr)
    for warning in sanity_warnings(report):
        print(f"WARNING: {warning}", file=sys.stderr)


if __name__ == "__main__":
    main()
