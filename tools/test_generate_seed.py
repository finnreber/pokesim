"""
Tests for the seed generator. Fixtures are small hand-made dicts shaped like PokeAPI responses,
so the rewind-to-Gen-3 logic is checked without the network. The end-to-end test loads the generated
SQL into SQLite against the real V1 schema, so a malformed INSERT fails here and not on deploy.
"""
import sqlite3
import unittest
from pathlib import Path

import generate_seed as g

MIGRATIONS = Path(__file__).resolve().parent.parent / "src/main/resources/db/migration"
NOTHING_SEEDED = {"species": {}, "moves": {}, "learnable": set()}
FRLG = "firered-leafgreen"   # rewinding is easiest to see from the oldest supported game
B2W2 = "black-2-white-2"


def named(name):
    return {"name": name}


def type_slots(*names):
    return [{"slot": i + 1, "type": named(n)} for i, n in enumerate(names)]


def ability(name, number, slot=1):
    return {"slot": slot, "is_hidden": slot == 3, "ability": {"name": name, "url": f"https://pokeapi.co/api/v2/ability/{number}/"}}


def pokemon(pid, name, types, moves, past_types=None, abilities=None, past_abilities=()):
    stats = [{"base_stat": 50, "stat": named(s)} for s in
             ("hp", "attack", "defense", "special-attack", "special-defense", "speed")]
    return {"id": pid, "name": name, "types": type_slots(*types), "stats": stats,
            "past_types": past_types or [], "weight": 60, "abilities": abilities or [ability("static", 9)], "past_abilities": list(past_abilities),
            "moves": [{"move": named(m), "version_group_details": [
                {"version_group": named(FRLG), "move_learn_method": named(method)}]} for m, method in moves]}


def move(mid, name, mtype, power, accuracy, pp, damage_class, category, ailment="none", chance=0,
         drain=0, generation="generation-i", past_values=None, flinch=0, priority=0, stats=(), stat_chance=0,
         target="selected-pokemon", healing=0, crit=0):
    return {"id": mid, "name": name, "type": named(mtype), "power": power, "accuracy": accuracy, "pp": pp,
            "priority": priority, "damage_class": named(damage_class), "generation": named(generation),
            "past_values": past_values or [], "target": named(target),
            "stat_changes": [{"stat": named(s), "change": c} for s, c in stats],
            "meta": {"category": named(category), "ailment": named(ailment), "ailment_chance": chance,
                     "drain": drain, "flinch_chance": flinch, "crit_rate": crit,
                     "stat_chance": stat_chance, "healing": healing}}


class SpeciesRewindTest(unittest.TestCase):
    def test_current_types_used_when_nothing_changed(self):
        p = pokemon(25, "pikachu", ["electric"], [])
        self.assertEqual(["ELECTRIC"], g.resolve_types(p, 3))

    def test_fairy_change_after_target_gen_is_rewound(self):
        # Clefairy was Normal through Gen 5, Fairy afterwards.
        p = pokemon(35, "clefairy", ["fairy"], [],
                    past_types=[{"generation": named("generation-v"), "types": type_slots("normal")}])
        self.assertEqual(["NORMAL"], g.resolve_types(p, 3))

    def test_change_before_target_gen_is_ignored(self):
        # Magnemite became Electric/Steel in Gen 2, so Gen 3 already has Steel.
        p = pokemon(81, "magnemite", ["electric", "steel"], [],
                    past_types=[{"generation": named("generation-i"), "types": type_slots("electric")}])
        self.assertEqual(["ELECTRIC", "STEEL"], g.resolve_types(p, 3))

    def test_slot_order_is_preserved(self):
        p = pokemon(6, "charizard", ["fire", "flying"], [])
        p["types"].reverse()   # API order must not matter, slot does
        self.assertEqual(["FIRE", "FLYING"], g.resolve_types(p, 3))


class BaseStatsTest(unittest.TestCase):
    def test_a_later_change_is_rewound(self):
        p = pokemon(25, "pikachu", ["electric"], []) | {"past_stats": [
            {"generation": named("generation-i"), "stats": [{"base_stat": 1, "stat": named("special")}]},
            {"generation": named("generation-v"), "stats": [{"base_stat": 30, "stat": named("defense")}]}]}
        self.assertEqual((30, 50), (g.resolve_base_stats(p, 5)["defense"], g.resolve_base_stats(p, 5)["speed"]))
        self.assertEqual(50, g.resolve_base_stats(p, 6)["defense"])


class AbilityTest(unittest.TestCase):
    def resolve(self, abilities, past=()):
        return g.resolve_abilities(pokemon(1, "x", ["normal"], [], abilities=abilities, past_abilities=past), 3)

    @staticmethod
    def past(generation, *entries):
        return {"generation": named(generation), "abilities": [{"slot": s, "ability": a and a["ability"]} for s, a in entries]}

    def test_the_hidden_one_comes_last_and_only_once(self):
        self.assertEqual(["INTIMIDATE", "FLASH_FIRE", "STENCH"],
                         self.resolve([ability("intimidate", 22), ability("flash-fire", 18, 2), ability("stench", 1, 3)]))
        self.assertEqual(["STENCH"], self.resolve([ability("stench", 1), ability("stench", 1, 3)]))

    def test_a_slot_that_was_empty_or_different_is_rewound(self):
        self.assertEqual(["KEEN_EYE"], self.resolve([ability("keen-eye", 51), ability("tangled-feet", 77, 2)],
                                                    [self.past("generation-iii", (2, None))]))
        self.assertEqual(["LEVITATE"], self.resolve([ability("cursed-body", 130)],
                                                    [self.past("generation-vi", (1, ability("levitate", 26)))]))

    def test_contact_is_marked(self):
        self.assertEqual({"contact": True}, g.build_effects(move(33, "tackle", "normal", 40, 100, 35, "physical", "damage")))
        self.assertEqual({}, g.build_effects(move(89, "earthquake", "ground", 100, 100, 10, "physical", "damage")))


class LearnsetTest(unittest.TestCase):
    def test_only_gen_3_to_5_games(self):
        p = pokemon(1, "a", ["normal"], [("tackle", "level-up"), ("toxic", "machine"), ("charm", "egg")])
        p["moves"].append({"move": named("surf"), "version_group_details": [
            {"version_group": named("red-blue"), "move_learn_method": named("machine")}]})
        self.assertEqual({"tackle", "toxic", "charm"}, g.learnable_moves(p))


class MoveRewindTest(unittest.TestCase):
    def test_thunderbolt_gets_its_gen3_power(self):
        tb = move(85, "thunderbolt", "electric", 90, 100, 15, "special", "damage-ailment", "paralysis", 10,
                  past_values=[{"power": 95, "accuracy": None, "pp": None, "type": None,
                                "version_group": named("black-2-white-2")}])
        self.assertEqual(95, g.resolve_move_values(tb, FRLG)["power"])

    def test_changes_before_target_do_not_apply(self):
        m = move(1, "m", "normal", 90, 100, 15, "physical", "damage",
                 past_values=[{"power": 40, "accuracy": None, "pp": None, "type": None,
                               "version_group": named("red-blue")}])
        self.assertEqual(90, g.resolve_move_values(m, FRLG)["power"])

    def test_earliest_later_entry_wins_per_field(self):
        m = move(1, "m", "normal", 100, 100, 10, "physical", "damage", past_values=[
            {"power": 70, "accuracy": None, "pp": None, "type": None, "version_group": named("x-y")},
            {"power": 50, "accuracy": 95, "pp": None, "type": None, "version_group": named("black-white")}])
        values = g.resolve_move_values(m, FRLG)
        self.assertEqual(50, values["power"])      # black-white is earlier than x-y
        self.assertEqual(95, values["accuracy"])

    def test_type_is_rewound(self):
        m = move(1, "m", "fairy", 40, 100, 10, "special", "damage",
                 past_values=[{"power": None, "accuracy": None, "pp": None, "type": named("normal"),
                               "version_group": named("black-2-white-2")}])
        self.assertEqual("normal", g.resolve_move_values(m, FRLG)["type"])


class MoveRowTest(unittest.TestCase):
    def row(self, m):
        return g.build_move_row(m, B2W2, 5)

    def test_secondary_status_effect_kept(self):
        r, reason, stripped = self.row(move(85, "thunderbolt", "electric", 95, 100, 15, "special",
                                            "damage-ailment", "paralysis", 10))
        self.assertIsNone(reason)
        self.assertEqual(("PARALYSIS", 10), (r["ailment"], r["ailment_chance"]))
        self.assertEqual([], stripped)

    def test_toxic_is_badly_poisoned_not_plain_poison(self):
        r, _, _ = self.row(move(92, "toxic", "poison", None, 90, 10, "status", "ailment", "poison"))
        self.assertEqual(("BADLY_POISONED", 0, 100), (r["ailment"], r["power"], r["ailment_chance"]))

    def test_unsupported_ailment_on_status_move_is_excluded(self):
        r, reason, _ = self.row(move(281, "odd-status", "normal", None, None, 10, "status", "ailment", "heal-block"))
        self.assertIsNone(r)
        self.assertIn("unsupported effect", reason)

    def test_unsupported_secondary_ailment_is_stripped_and_reported(self):
        r, _, stripped = self.row(move(161, "odd-attack", "normal", 80, 100, 10, "special", "damage-ailment", "unknown", 20))
        self.assertEqual("NONE", r["ailment"])
        self.assertIn("ailment 'unknown'", stripped)

    def effects(self, *args, **kwargs):
        r, reason, stripped = self.row(move(*args, **kwargs))
        self.assertIsNone(reason)
        self.assertEqual([], stripped)
        return r["effects"]

    def test_secondary_effects_of_damaging_moves(self):
        self.assertEqual({"statChanges": [{"stat": "SP_DEFENSE", "stages": -1}], "statChance": 10},
                         self.effects(94, "psychic", "psychic", 90, 100, 10, "special", "damage-lower",
                                      stats=[("special-defense", -1)], stat_chance=10))
        self.assertEqual({"statChanges": [{"stat": "ATTACK", "stages": 1}], "statChance": 10, "onUser": True, "contact": True},
                         self.effects(232, "metal-claw", "steel", 50, 95, 35, "physical", "damage-raise",
                                      stats=[("attack", 1)], stat_chance=10))
        self.assertEqual({"flinchChance": 30, "contact": True}, self.effects(44, "bite", "dark", 60, 100, 25, "physical", "damage", flinch=30))
        self.assertEqual({"critStage": 1, "contact": True}, self.effects(163, "slash", "normal", 70, 100, 20, "physical", "damage", crit=1))
        self.assertEqual({"drainPercent": 50}, self.effects(71, "absorb", "grass", 20, 100, 20, "special", "damage-heal", drain=50))
        self.assertEqual({"confusionChance": 10}, self.effects(93, "confusion", "psychic", 50, 100, 25, "special",
                                                               "damage-ailment", "confusion", 10))

    def test_effects_of_status_moves_always_happen(self):
        self.assertEqual({"statChanges": [{"stat": "ATTACK", "stages": 2}], "statChance": 100, "onUser": True},
                         self.effects(14, "swords-dance", "normal", None, None, 20, "status", "net-good-stats",
                                      stats=[("attack", 2)], target="user"))
        self.assertEqual({"confusionChance": 100}, self.effects(48, "supersonic", "normal", None, 55, 20, "status", "ailment", "confusion"))
        self.assertEqual({"healPercent": 50}, self.effects(105, "recover", "normal", None, None, 20, "status", "heal",
                                                           healing=50, target="user"))

    def test_weather_protect_and_trapping(self):
        rain, _, _ = self.row(move(240, "rain-dance", "water", None, None, 5, "status", "whole-field-effect"))
        self.assertEqual({"weather": "RAIN"}, rain["effects"])
        protect, _, _ = self.row(move(182, "protect", "normal", None, None, 10, "status", "unique", priority=4))
        self.assertEqual((4, {"special": "PROTECT"}), (protect["priority"], protect["effects"]))
        spin, _, stripped = self.row(move(83, "fire-spin", "fire", 15, 70, 15, "special", "damage-ailment", "trap", 100))
        self.assertEqual(({"special": "TRAP"}, []), (spin["effects"], stripped))

    def test_hidden_power_and_counter(self):
        r, _, _ = self.row(move(237, "hidden-power", "normal", 1, 100, 15, "special", "damage"))
        self.assertEqual(("DARK", 70), (r["type"], r["power"]))
        r, _, _ = self.row(move(68, "counter", "fighting", None, 100, 20, "physical", "damage", priority=-5))
        self.assertEqual((0, -5, {"special": "COUNTER"}), (r["power"], r["priority"], r["effects"]))

    def test_gen5_effects_replace_todays(self):
        crunch = self.effects(242, "crunch", "dark", 80, 100, 15, "physical", "damage-lower", stats=[("defense", -1)], stat_chance=20)
        self.assertEqual([{"stat": "DEFENSE", "stages": -1}], crunch["statChanges"])
        shot = self.effects(81, "string-shot", "bug", None, 95, 40, "status", "net-good-stats", stats=[("speed", -2)])
        self.assertEqual([{"stat": "SPEED", "stages": -1}], shot["statChanges"])
        fang, _, _ = self.row(move(305, "poison-fang", "poison", 50, 100, 15, "physical", "damage-ailment", "poison", 50))
        self.assertEqual(("BADLY_POISONED", 30, "PHYSICAL"), (fang["ailment"], fang["ailment_chance"], fang["category"]))
        self.assertEqual({"special": "FREE_USER", "contact": True}, self.effects(229, "rapid-spin", "normal", 20, 100, 40, "physical", "damage-raise",
                                          stats=[("speed", 1)], stat_chance=100))

    def test_recoil_divisor_from_drain(self):
        r, _, _ = self.row(move(38, "double-edge", "normal", 120, 100, 15, "physical", "damage", drain=-33))
        self.assertEqual(3, r["recoil_divisor"])
        r, _, _ = self.row(move(36, "take-down", "normal", 90, 85, 20, "physical", "damage", drain=-25))
        self.assertEqual(4, r["recoil_divisor"])

    def test_exclusions(self):
        cases = [move(1, "odd-grip", "normal", None, 100, 5, "physical", "damage"),          # no fixed power
                 move(2, "struggle", "normal", 50, None, 1, "physical", "damage"),           # blocklist
                 move(3, "odd-room", "psychic", None, None, 5, "status", "whole-field-effect"),   # category
                 move(4, "moonblast", "fairy", 95, 100, 15, "special", "damage", generation="generation-vi")]
        for m in cases:
            self.assertIsNone(self.row(m)[0], m["name"])

    def test_moves_the_engine_knows_by_name(self):
        toss, _, _ = self.row(move(69, "seismic-toss", "fighting", None, 100, 20, "physical", "damage"))
        self.assertEqual((1, {"special": "LEVEL_DAMAGE", "contact": True}), (toss["power"], toss["effects"]))
        self.assertEqual({"special": "STOCKPILE"}, self.effects(254, "stockpile", "normal", None, None, 20, "status", "unique",
                                                                stats=[("defense", 1)], target="user"))

    def test_shell_smash_is_nothing_but_stat_changes(self):
        smash = self.effects(504, "shell-smash", "normal", None, None, 15, "status", "unique", stats=[("attack", 2), ("defense", -1)], target="user")
        self.assertEqual((True, 2), (smash["onUser"], len(smash["statChanges"])))

    def test_fairy_typed_move_that_was_not_rewound_is_excluded(self):
        r, reason, _ = self.row(move(5, "odd", "fairy", 40, 100, 10, "special", "damage"))
        self.assertIsNone(r)
        self.assertIn("does not exist", reason)


class EndToEndTest(unittest.TestCase):
    def setUp(self):
        mons = [pokemon(1, "pikachu", ["electric"], [("thunderbolt", "machine"), ("toxic", "machine")]),
                pokemon(2, "clefairy", ["fairy"], [("thunderbolt", "machine"), ("psychic", "machine")],
                        past_types=[{"generation": named("generation-v"), "types": type_slots("normal")}]),
                pokemon(3, "ditto-like", ["normal"], [("struggle", "level-up")]),   # only unsupported moves
                pokemon(4, "farfetchd", ["normal", "flying"], [("psychic", "machine")])]
        moves = [move(85, "thunderbolt", "electric", 90, 100, 15, "special", "damage-ailment", "paralysis", 10,
                      past_values=[{"power": 95, "accuracy": None, "pp": None, "type": None,
                                    "version_group": named("black-2-white-2")}]),
                 move(92, "toxic", "poison", None, 90, 10, "status", "ailment", "poison"),
                 move(94, "psychic", "psychic", 90, 100, 10, "special", "damage-lower", stats=[("special-defense", -1)], stat_chance=10),
                 move(165, "struggle", "normal", 50, None, 1, "physical", "damage"),
                 move(166, "sketch", "normal", None, None, 1, "status", "unique")]
        self.db = {f"pokemon/{p['id']}": p for p in mons} | {
            f"pokemon-species/{p['id']}": {"name": p["name"], "gender_rate": 4, "evolves_from_species": named("pikachu") if p["id"] == 2 else None}
            for p in mons} | {f"move/{m['name']}": m for m in moves}

    def test_dataset_and_sql_load_into_a_real_database(self):
        species, moves, learn, report = g.build_dataset(lambda path: self.db[path], 4, FRLG, 3)

        self.assertEqual(["pikachu", "clefairy", "farfetchd"], [s["name"] for s in species])
        self.assertEqual([True, False, False], [s["evolves"] for s in species])   # the test Clefairy evolves from Pikachu
        self.assertEqual(["ditto-like"], report["no_moves"])
        self.assertEqual("NORMAL", species[1]["primary_type"])        # Clefairy rewound
        self.assertEqual(95, next(m for m in moves if m["name"] == "thunderbolt")["power"])
        self.assertNotIn("struggle", [m["name"] for m in moves])

        con = sqlite3.connect(":memory:")
        for migration in ("V1__reference_data.sql", "V6__move_effects.sql", "V8__species_abilities.sql", "V16__gen5_rules.sql",
                          "V19__gender_and_weight.sql", "V21__evolves.sql"):
            con.executescript((MIGRATIONS / migration).read_text(encoding="utf-8"))
        con.executescript(self.for_sqlite(g.generate_sql(species, moves, learn, NOTHING_SEEDED, "2026-01-01")))
        self.assertEqual(3, con.execute("SELECT COUNT(*) FROM pokemon_species").fetchone()[0])
        self.assertEqual(3, con.execute("SELECT COUNT(*) FROM moves").fetchone()[0])
        self.assertEqual(5, con.execute("SELECT COUNT(*) FROM learnable_move").fetchone()[0])

    def test_a_pokemon_with_sketch_learns_everything(self):
        self.db["pokemon/3"] = pokemon(3, "smeargle", ["normal"], [("sketch", "level-up")])
        self.db["pokemon-species/3"] = {"name": "smeargle", "gender_rate": 4}
        _, moves, learn, _ = g.build_dataset(lambda path: self.db[path], 4, FRLG, 3)
        self.assertEqual({m["id"] for m in moves}, {row["move_id"] for row in learn if row["species_id"] == 3})

    @staticmethod
    def for_sqlite(sql):
        return "\n".join(l for l in sql.splitlines() if not l.startswith("SELECT setval"))

    def test_only_the_difference_is_generated(self):
        species, moves, learn, _ = g.build_dataset(lambda path: self.db[path], 4, FRLG, 3)
        psychic = next(m for m in moves if m["name"] == "psychic")
        seeded = {"species": {s["id"]: dict(s) for s in species}, "learnable": {(1, 85, g.LEARNSET), (2, 85, g.LEARNSET), (2, 94, g.LEARNSET), (4, 94, g.LEARNSET)},
                  "moves": {m["id"]: m | {"effects": {}} for m in moves if m["name"] != "toxic"}}
        sql = g.generate_sql(species, moves, learn, seeded, "2026-01-01")
        self.assertNotIn("INSERT INTO pokemon_species", sql)
        self.assertNotIn("UPDATE pokemon_species", sql)
        self.assertEqual(1, sql.count("UPDATE moves"))                 # psychic has effects, thunderbolt has none
        self.assertIn("(92, 'toxic'", sql)
        self.assertIn("(1, 92, 'gen-5')", sql)
        self.assertNotIn("(2, 94, 'gen-5')", sql)

        seeded["moves"][psychic["id"]] = psychic | {"power": 1}
        self.assertIn("UPDATE moves SET power = 90 WHERE id = 94;", g.generate_sql(species, moves, learn, seeded, "2026-01-01"))

    def test_committed_migrations_load_and_match(self):
        seeded = g.load_seeded(MIGRATIONS, before=24)
        self.assertEqual((667, 556), (len(seeded["species"]), len(seeded["moves"])))
        self.assertEqual({"gen-5"}, {group for _, _, group in seeded["learnable"]})
        self.assertEqual(555, sum(1 for dex, _, _ in seeded["learnable"] if dex == 235))   # Smeargle knows all but Chatter
        species = {s["name"]: s for s in seeded["species"].values()}
        self.assertEqual((10001, 180), (species["deoxys-attack"]["id"], species["deoxys-attack"]["base_attack"]))
        self.assertEqual(("ELECTRIC", "WATER"), (species["rotom-wash"]["primary_type"], species["rotom-wash"]["secondary_type"]))
        self.assertEqual((True, False), (species["scyther"]["evolves"], species["scizor"]["evolves"]))
        self.assertEqual("PHYSICAL", next(m for m in seeded["moves"].values() if m["name"] == "fire-punch")["category"])

    def test_quotes_in_names_are_escaped(self):
        self.assertEqual("'farfetch''d'", g.sql_value("farfetch'd"))
        self.assertEqual("NULL", g.sql_value(None))
        self.assertEqual("42", g.sql_value(42))


class SanityWarningTest(unittest.TestCase):
    def test_overfiltering_is_flagged(self):
        report = {"species": 147, "moves": 77, "learnable": 1457}
        self.assertEqual(2, len(g.sanity_warnings(report)))

    def test_healthy_run_has_no_warnings(self):
        self.assertEqual([], g.sanity_warnings({"species": 147, "moves": 140, "learnable": 5000}))


FIXTURES = Path(__file__).resolve().parent / "fixtures"


@unittest.skipUnless((FIXTURES / "move_thunderbolt.json").exists(), "copy real responses into tools/fixtures/ first")
class RealApiContractTest(unittest.TestCase):
    """Runs against REAL PokeAPI responses (copied from tools/.cache), not our assumptions about them."""

    @staticmethod
    def load(name):
        import json
        return json.loads((FIXTURES / name).read_text(encoding="utf-8"))

    def test_thunderbolt_from_real_response(self):
        row, reason, _ = g.build_move_row(self.load("move_thunderbolt.json"), FRLG, 3)
        self.assertIsNone(reason)
        self.assertEqual(("ELECTRIC", 95, "PARALYSIS", 10), (row["type"], row["power"], row["ailment"], row["ailment_chance"]))

    def test_clefairy_from_real_response(self):
        self.assertEqual(["NORMAL"], g.resolve_types(self.load("pokemon_35.json"), 3))


if __name__ == "__main__":
    unittest.main()
