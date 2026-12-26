"""Проверки карты Pin. Для разбора настоящего Kotlin нужен отдельный venv."""
import importlib.util
import json
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET
from argparse import Namespace
from pathlib import Path
from unittest.mock import patch

import architecture as a
import architecture_map
import kotlin_index

PHONE = "app/src/main/java/com/sonnik/pin/"
PC = "desktop/src/main/kotlin/com/sonnik/pin/desktop/"
MERGE = PHONE + "data/TaskMerge.kt"
EDITS = PC + "Edits.kt"


class ArchitectureTests(unittest.TestCase):
    def test_overview_keeps_unconnected_files_and_escapes_paths(self):
        source = PHONE + "ui/Example&<X>.kt"
        files = {source: {"platform": "Android"}, MERGE: {"platform": "Android + Windows"},
                 EDITS: {"platform": "Windows"}}
        links = [(EDITS, n, "merge", MERGE, "KOTLIN") for n in (10, 11)]
        tracked = set(files) | {"README.md", "gradlew"}
        view = architecture_map.overview(files, links, tracked)
        self.assertEqual(view["edges"], [(8, 7, 2)])
        self.assertEqual(view["groups"][0]["paths"], [source])
        self.assertEqual(view["groups"][12]["paths"], ["gradlew"])
        svg = architecture_map.render({"overview": view, "files": files, "commit": "abc"})
        self.assertIn("Example&amp;&lt;X&gt;.kt", svg)
        self.assertEqual(len(ET.fromstring(svg).findall(".//*[@data-index]")), 3)

    def test_focus_allows_file_or_symbol_and_preserves_deletion(self):
        removed = PHONE + "ui/Old.kt"
        names = {"merge": {MERGE, EDITS}, "TaskMerge": {MERGE}}
        files = {MERGE, EDITS}
        self.assertEqual(a.focus(["TaskMerge.merge"], files, names, set()), {MERGE: {"merge"}})
        self.assertEqual(a.focus(["TaskMerge.kt", "TaskMerge.merge"], files, names, set()), {MERGE: set()})
        self.assertEqual(a.focus([], files, names, {removed, "build/x.kt", "docs/note.md"}), {removed: set()})
        with self.assertRaises(ValueError):
            a.focus(["Missing.merge"], files, names, set())

    def test_untracked_files_and_both_sides_of_rename(self):
        with tempfile.TemporaryDirectory() as folder, patch.object(a, "ROOT", Path(folder)):
            a.git("init", "--quiet")
            old = a.ROOT / MERGE
            old.parent.mkdir(parents=True)
            old.write_text("object TaskMerge", encoding="utf-8")
            a.git("add", "--", MERGE)
            a.git("-c", "user.name=Pin", "-c", "user.email=pin@example.invalid",
                  "-c", "commit.gpgsign=false", "commit", "-qm", "Проверка карты")
            new = a.ROOT / EDITS
            new.parent.mkdir(parents=True)
            old.rename(new)
            old.with_suffix(".txt").write_text("private", encoding="utf-8")
            self.assertEqual(a.inventory(), [EDITS])
            self.assertEqual(a.focus([], {EDITS}, {}, a.changes("HEAD")), {MERGE: set(), EDITS: set()})

    def test_audit_counts_unique_production_callers(self):
        test = PC.replace("/main/", "/test/") + "EditsTest.kt"
        links = [(p, line, "merge", MERGE, "KOTLIN") for line, p in enumerate([EDITS, EDITS, test])]
        files = {test: {"test": "EditsTest"}, EDITS: {}, MERGE: {}}
        self.assertEqual(a.audit(files, links), [(MERGE, 1)])

    def test_platforms_and_required_scenarios(self):
        rules = a.shared_rules((a.ROOT / "desktop/build.gradle.kts").read_text(encoding="utf-8"))
        self.assertEqual(a.platform(MERGE, rules), "Android + Windows")
        self.assertEqual(a.platform(PHONE + "ui/PlannerMotion.kt", rules), "Android + Windows")
        self.assertEqual(a.platform(PHONE + "ui/TodayScreen.kt", rules), "Android")
        self.assertEqual(a.platform(EDITS, rules), "Windows")
        self.assertEqual(a.platform(MERGE.replace("/main/", "/github/"), rules), "Android")
        required = a.regressions((a.ROOT / "docs/REGRESSIONS.md").read_text(encoding="utf-8"))
        tests = {MERGE.replace("/main/", "/test/").replace(".kt", "Test.kt"): "package com.sonnik.pin.data"}
        files = a.catalog(tests, rules, required)
        result = a.impact({MERGE: set()}, files, [])
        self.assertIn("TodayScreen", result["screens"]["Android"])
        self.assertIn("MainWindow", result["screens"]["Windows"])
        shared = files[result["tests"][0]]
        self.assertEqual(shared["platform"], "Android + Windows")
        self.assertEqual({s.split()[0] for s in shared["required"]}, {"android", "windows"})


@unittest.skipUnless(importlib.util.find_spec("graphify"), "Для интеграции нужен venv карты")
class ArchitectureIntegration(unittest.TestCase):
    def test_supplement_finds_qualified_calls_and_skips_noise(self):
        files = {
            MERGE: "package com.sonnik.pin.data\nobject TaskMerge {\n fun merge() = Unit\n}\nprivate fun internalHelper() = 1",
            EDITS: '''package com.sonnik.pin.data
                fun merge() = Unit
                // TaskMerge.merge()
                /* TaskMerge.merge()
                */
                val message = "TaskMerge.merge()"
                fun edit() = TaskMerge.merge()
                fun change() = com.sonnik.pin.data.TaskMerge.merge()
                fun other() = merge()
                fun skip() = something.merge()
                val unrelated = internalHelper()
            ''',
            PHONE + "Other.kt": "fun skip() = merge()",
        }
        files[PHONE + "Invalid.kt"] = "object Incomplete { fun open("
        files[PHONE + "Empty.kt"] = "// no declarations"
        files[PHONE + "Props.kt"] = "package demo\ninternal val example by lazy { 123 }"
        files[PHONE + "Uses.kt"] = "package demo\nval message = \"Value $example\""
        index = kotlin_index.parse(a.ROOT, files)
        raw = {"nodes": [{"id": 1, "label": ".merge()", "source_file": MERGE}],
               "edges": [{"relation": "calls", "source_file": EDITS, "target": 1,
                          "source_location": "L7", "confidence": "EXTRACTED"}]}
        rules = {"main": ["com/sonnik/pin/data/TaskMerge.kt"]}
        items = a.catalog(files, rules, {})
        _, psi = kotlin_index.resolve(index, items)
        links = a.dependencies(raw, psi, items)
        self.assertEqual([link for link in links if link[3] == MERGE], [
            (EDITS, 7, "merge", MERGE, "KOTLIN"), (EDITS, 8, "merge", MERGE, "KOTLIN")])
        self.assertIn((PHONE + "Uses.kt", 2, "example", PHONE + "Props.kt", "PROPERTY"), links)
        self.assertTrue(items[PHONE + "Invalid.kt"]["partial"])
        self.assertTrue(items[PHONE + "Empty.kt"]["noSymbols"])
        self.assertFalse(a.recovered(items[PHONE + "Invalid.kt"]))

    def test_repository_map_and_kotlin_call_sites(self):
        targets = ["TaskMerge.merge", "TaskMerge.edited", "TaskMerge.resolve",
                   "taskRowMotion", "CompletionTick", "TaskTitle", "MotionChoices"]
        with tempfile.TemporaryDirectory() as folder, patch.object(a, "OUTPUT", Path(folder)), \
                patch("builtins.print"):
            a.generate(Namespace(targets=targets, base="HEAD"))
            model = json.loads((a.OUTPUT / "map.json").read_text(encoding="utf-8"))
            html = (a.OUTPUT / "index.html").read_text(encoding="utf-8")
            svg = (a.OUTPUT / "overview.svg").read_text(encoding="utf-8")
            self.assertIn(svg, html)
            self.assertNotIn("/*DATA*/", html)
            self.assertIn("TaskMerge.kt", (a.OUTPUT / "report.md").read_text(encoding="utf-8"))

        files = model["files"]
        view = model["overview"]
        listed = [p for g in view["groups"] for p in g["paths"]]
        self.assertCountEqual(listed, a.tracked_files() | set(files))
        self.assertEqual(sum(n for _, _, n in view["edges"]), len(model["links"]))
        self.assertEqual(len(ET.fromstring(svg).findall(".//*[@data-index]")), len(files))
        self.assertEqual(set(files), set(a.inventory()))
        self.assertFalse(a.BY_STEM.keys() - {Path(p).stem for p in files})
        for area in a.AREAS:
            for platform in ("Android", "Windows"):
                for screen in getattr(area, platform.lower()).split():
                    self.assertTrue(any(Path(p).stem == screen and platform in meta["platform"]
                                        for p, meta in files.items()), (area.name, platform, screen))
        review = model["review"]
        self.assertEqual({s.split()[0] for t in review["tests"] for s in files[t]["required"]},
                         set(a.STAGES))
        # Сверка на текущих строках двух платформ, без жёсткой привязки к их номерам.
        sources = {p: (a.ROOT / p).read_text(encoding="utf-8") for p in files if "test" not in files[p]}
        self.assertFalse([p for p,f in files.items() if f.get("partial") or f.get("noSymbols")])
        for caller, symbol, dst in (("Lang", "enParts", "En"),
                                     ("Prefs", "desktopTypography", "DesktopTypography"),
                                     ("Editor", "fieldTextStyle", "DesktopTypography"),
                                     ("EditorFields", "PeopleChoice", "PeoplePicker"),
                                     ("Editor", "PersonPickerDialog", "PeoplePicker"),
                                     ("PinData", "merge", "TaskMerge")):
            self.assertTrue(any(Path(s).stem == caller and n == symbol and Path(d).stem == dst
                                and proof in ("PROPERTY", "KOTLIN")
                                for s, _, n, d, proof in model["links"]), (caller, symbol))

        actual = {(s, line, name, dst) for s, line, name, dst, _ in review["calls"] if s in sources}
        for target in targets:
            _, _, name = target.rpartition(".")
            dst, = [p for p, symbols in model["selected"].items() if name in symbols]
            pattern = re.compile(r"\b" + re.escape(target) + r"\s*\(")
            expected = {(p, i, name, dst) for p, text in sources.items() if p != dst
                        for i, line in enumerate(text.splitlines(), 1) if pattern.search(line)}
            self.assertTrue(expected, target)
            self.assertFalse(expected - actual, target)
