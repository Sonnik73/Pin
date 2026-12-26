"""Локальная карта Pin. Запуск и ограничения описаны в docs/ARCHITECTURE.md."""
import argparse
import json
import re
import subprocess
import sys
import time
from collections import defaultdict
from fnmatch import fnmatchcase
from pathlib import Path

import architecture_map
import gate
from architecture_areas import AREAS

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = ROOT / "build/architecture"
SOURCE = re.compile(r"(?:app/src/(?:main|test|fdroid|github)|desktop/src/(?:main|test))/(?:java|kotlin)/.+\.kt$")
STAGES = ("android", "windows", "ui", "exchange")


def git(*args):
    return subprocess.check_output(["git", *args], cwd=ROOT).decode("utf-8")


def paths(*args):
    return set(git(*args).rstrip("\0").split("\0")) - {""}


def inventory():
    files = paths("ls-files", "-z", "-co", "--exclude-standard", "--", "app/src", "desktop/src")
    return sorted(p for p in files if SOURCE.fullmatch(p) and (ROOT / p).is_file()
                  and (ROOT / p).resolve() == ROOT / p)


def tracked_files():
    return paths("ls-files", "-z", "--cached") - paths("ls-files", "-z", "--deleted")


def changes(base):
    rev = git("rev-parse", "--verify", "--end-of-options", base + "^{commit}").strip()
    # Сохраняем обе стороны переименования, включая удалённые исходники.
    diff = paths("diff", "--no-renames", "--name-only", "-z", rev, "--")
    return diff | paths("ls-files", "-z", "--others", "--exclude-standard")


def shared_rules(gradle):
    result = {}
    for kind, task in (("main", "sharedSources"), ("test", "sharedTestSources")):
        block = gradle.split("val " + task + " =", 1)[-1].split("into(", 1)[0]
        patterns = re.findall(r'"(com/sonnik/[^"]+)"', block)
        if not patterns or "val " + task + " =" not in gradle:
            raise ValueError(f"Проверьте правила {task} в desktop/build.gradle.kts")
        result[kind] = patterns
    return result


def platform(path, rules):
    if path.startswith("desktop/"):
        return "Windows"
    for kind, patterns in rules.items():
        prefix = f"app/src/{kind}/java/"
        if path.startswith(prefix) and any(fnmatchcase(path[len(prefix):], p) for p in patterns):
            return "Android + Windows"
    return "Android"


# Дополнение к разбору Kotlin. Сохраняем номера строк, отбрасываем комментарии и литералы.
NON_CODE = re.compile(r'//[^\n]*|/\*.*?\*/|""".*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'', re.S)
DECL = re.compile(r'\b(?:fun\s+(?:<[^>]+>\s+)?(?:[\w.<>?]+\.)?|(?:object|class|interface)\s+)(\w+)')
CALL = re.compile(r'\b(?:([A-Z]\w*)\s*\.\s*)?(\w+)\s*(?=\()')


def declarations(files):
    code = {}
    names = defaultdict(set)
    public = defaultdict(set)
    for path, source in files.items():
        code[path] = NON_CODE.sub(lambda m: " " + "\n" * m[0].count("\n"), source)
        if "/src/test/" in path:
            continue
        depth = 0
        for line in code[path].splitlines():
            for name in DECL.findall(line):
                names[name].add(path)
                if depth == 0 and not re.search(r"\bprivate\b", line):
                    public[name].add(path)
            depth += line.count("{") - line.count("}")
    return code, names, public


def dependencies(raw, code, names, public, catalog):
    # Один и тот же вызов должен оставаться одной строкой. Импорт вызовом не считается.
    nodes = {n["id"]: n for n in raw["nodes"]}
    links = {}
    for edge in raw["edges"]:
        if edge["relation"] not in ("calls", "indirect_call"):
            continue
        target = nodes.get(edge["target"], {})
        src = str(edge.get("source_file")).replace("\\", "/")
        dst = str(target.get("source_file")).replace("\\", "/")
        line = str(edge.get("source_location") or "").lstrip("L")
        if src in code and dst in code and src != dst and line.isdigit() and "/src/test/" not in dst:
            name = target["label"].removesuffix("()").split(".")[-1]
            links[src, int(line), name, dst] = edge["confidence"]

    for src, text in code.items():
        local = set(DECL.findall(text))
        for number, line in enumerate(text.splitlines(), 1):
            for m in CALL.finditer(line):
                owner, name = m.groups()
                if not owner and (name in local or line[:m.start()].rstrip().endswith(".")):
                    continue
                choices = public.get(owner or name, set())
                if len(choices) != 1:
                    continue
                dst = next(iter(choices))
                if dst == src or (owner and dst not in names.get(name, ())):
                    continue
                key = src, number, name, dst
                if key not in links:
                    links[key] = "TEXT"
    # Код Android не может вызвать реализацию Windows, а общий исходник — код только телефона.
    platforms = {p: set(meta["platform"].split(" + ")) for p, meta in catalog.items()}
    return sorted((*key, evidence) for key, evidence in links.items()
                  if platforms[key[0]] <= platforms[key[3]])


def regressions(document):
    required = defaultdict(list)
    for stage in STAGES:
        for cls, method in gate.required(stage, document):
            required[cls].append(f"{stage} · {method}")
    return required


def catalog(files, rules, required):
    result = {}
    for path, source in files.items():
        entry = {"platform": platform(path, rules), "lines": len(source.splitlines())}
        if "/src/test/" in path:
            package = re.search(r"(?m)^package\s+([\w.]+)", source)
            cls = (package[1] + "." if package else "") + Path(path).stem
            entry["test"] = cls
            entry["required"] = required.get(cls, [])
        result[path] = entry
    return result


BY_STEM = defaultdict(list)
SCREENS = set()
for area in AREAS:
    for stem in set(" ".join(area[1:]).split()):
        BY_STEM[stem].append(area)
    SCREENS.update(area.android.split() + area.windows.split())


def focus(items, files, names, changed):
    selected = {}
    whole = {p for p in changed if SOURCE.fullmatch(p)} if not items else set()
    for item in items:
        key = item.replace("\\", "/").removeprefix("./")
        if key in files or key in changed and SOURCE.fullmatch(key):
            whole.add(key)
            continue
        if key.endswith(".kt"):
            matches = [p for p in files if Path(p).name == key]
            if not matches:
                raise ValueError(f"Файл не найден: {item}")
            whole.update(matches)
            continue
        owner, _, name = key.rpartition(".")
        matches = names.get(name, set())
        if owner:
            matches = matches & names.get(owner, set())
        if not matches:
            raise ValueError(f"Символ не найден: {item}. Укажите путь к .kt")
        for path in matches:
            selected.setdefault(path, set()).add(name)
    for path in whole:
        selected[path] = set()
    return selected


def impact(selected, catalog, links):
    incoming = [(s, line, name, d, proof) for s, line, name, d, proof in links
                if d in selected and (not selected[d] or name in selected[d])]
    targets = set(selected)
    areas = {a for p in targets for a in BY_STEM.get(Path(p).stem, ())}
    tests = {name for a in areas for name in a.tests.split()}
    tests.update(Path(p).stem + "Test" for p in targets)
    callers = {s for s, *_ in incoming}
    suites = sorted(p for p, f in catalog.items() if "test" in f and p.endswith("Test.kt") and
                    (p in targets or p in callers or Path(p).stem in tests))
    screens = {"Android": set(), "Windows": set()}
    for a in areas:
        screens["Android"].update(a.android.split())
        screens["Windows"].update(a.windows.split())
    for p in targets | callers:
        if "/src/test/" in p:
            continue
        if Path(p).stem in SCREENS:
            for key, screens_for_platform in screens.items():
                if key in catalog.get(p, {}).get("platform", ""):
                    screens_for_platform.add(Path(p).stem)
    return {"areas": sorted(a.name for a in areas), "screens": {k: sorted(v) for k, v in screens.items()},
            "tests": suites, "calls": incoming}


def annotate(items, links, nodes):
    incoming = defaultdict(list)
    for link in links:
        incoming[link[3]].append(link)
    symbols = set()
    for node in nodes:
        path = str(node.get("source_file")).replace("\\", "/")
        if path in items:
            if node.get("partial_extraction"):
                items[path]["partial"] = True
            if node["label"] != Path(path).name:
                symbols.add(path)
    for path, item in items.items():
        if path not in symbols:
            item["noSymbols"] = True
        related = impact({path: set()}, items, incoming[path])
        del related["calls"]
        item.update(related)


def audit(catalog, links):
    users = defaultdict(set)
    for src, _, _, dst, _ in links:
        if "test" not in catalog[src] and "test" not in catalog[dst]:
            users[dst].add(src)
    return sorted(((p, len(deps)) for p, deps in users.items()), key=lambda pair: (-pair[1], pair[0]))


def report(data):
    files, review = data["files"], data["review"]
    partial = sum(1 for f in files.values() if f.get("partial"))
    empty = sum(1 for f in files.values() if f.get("noSymbols"))
    lines = ["# Карта Pin · " + data["commit"], "",
             f'Исходников и тестовых файлов — {len(files)}. Межфайловых связей — {len(data["links"])}.',
             f"Частичный разбор Kotlin — {partial}. Файлов без распознанных символов — {empty}.",
             "Карта ориентировочная. Сверьте места вызова с исходниками и выполните обязательные проверки.", ""]
    if data["selected"]:
        lines += ["## Изменения и связанные экраны", ""]
        if review["areas"]:
            lines += [", ".join(review["areas"]), ""]
        for p, symbols in data["selected"].items():
            lines.append(f'- `{p}` · {files.get(p, {}).get("platform", "файл удалён")} ' + ", ".join(symbols))
        for system, screens in review["screens"].items():
            lines.append(f'- {system} · ' + (", ".join(screens) or "уточнить вручную"))
        lines += ["", "## Прямые вызовы и кандидаты", ""]
        for is_test, label in ((False, "Приложение"), (True, "Тесты")):
            calls = [l for l in review["calls"] if ("test" in files[l[0]]) == is_test]
            if calls:
                lines += [f"### {label} · {len(calls)}", ""]
                for src, line, name, dst, proof in calls:
                    lines.append(f'- `{src}:{line}` → `{Path(dst).name} · {name}` ({proof})')
                lines.append("")
        if not review["calls"]:
            lines.append("Нет сведений о вызывающих файлах. Проверьте использования вручную.")
        lines += ["", "## Рекомендованные тесты", ""]
        for path in review["tests"]:
            test = files[path]
            lines.append(f'- {test["platform"]} · `{test["test"]}`')
            lines.extend(f'  - {check}' for check in test["required"])
        if not review["tests"]:
            lines.append("Связанные тесты не определены. Проверьте реестр регрессий и добавьте сценарий.")
    else:
        lines += ["Нет выбранных Kotlin-файлов. Показан обзор проекта."]
    lines += ["", "## Кандидаты для ревью", "",
              "Сначала проверьте границы ответственности. Много обращений само по себе не означает дефект.", ""]
    for path, count in data["audit"][:12]:
        lines.append(f'- `{path}` · {count} обращающихся файлов · {files[path]["lines"]} строк')
    if partial or empty:
        lines += ["", "## Проверьте вручную", ""]
        for path, item in files.items():
            if item.get("partial") or item.get("noSymbols"):
                reason = "нет символов" if item.get("noSymbols") else "частичный разбор"
                lines.append(f'- `{path}` · {reason}')
    lines += ["", "EXTRACTED — связь из разбора кода. INFERRED — предположение Graphify. "
              "TEXT — дополнительное совпадение в исходнике. Возможны пропуски и ложные совпадения.", ""]
    return "\n".join(s.rstrip() for s in lines)


def generate(args):
    from graphify.extract import extract
    files = {p: (ROOT / p).read_text(encoding="utf-8") for p in inventory()}
    if not files:
        raise ValueError("Исходники Pin не найдены")
    rules = shared_rules((ROOT / "desktop/build.gradle.kts").read_text(encoding="utf-8"))
    required = regressions((ROOT / "docs/REGRESSIONS.md").read_text(encoding="utf-8"))
    code, names, public = declarations(files)
    selected = focus(args.targets, files, names, changes(args.base))
    OUTPUT.mkdir(parents=True, exist_ok=True)
    raw = extract([ROOT / p for p in files], root=ROOT, cache_root=OUTPUT, parallel=False)
    if raw.get("failed_sources") or raw.get("skipped_sources"):
        raise ValueError("Graphify пропустил файлы. Проверьте вывод анализатора.")
    items = catalog(files, rules, required)
    links = dependencies(raw, code, names, public, items)
    annotate(items, links, raw["nodes"])
    data = {"commit": git("rev-parse", "--short", "HEAD").strip(), "files": items, "links": links,
            "selected": {p: sorted(s) for p, s in sorted(selected.items())},
            "review": impact(selected, items, links), "audit": audit(items, links)}
    data["overview"] = architecture_map.overview(items, links, tracked_files())
    svg = architecture_map.render(data)
    summary = report(data)
    packed = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
    template = Path(__file__).with_name("architecture.html").read_text(encoding="utf-8")
    page = template.replace("/*DATA*/", packed.replace("<", "\\u003c"))
    outputs = {"map.json": packed, "report.md": summary, "overview.svg": svg,
               "index.html": page.replace("<!--OVERVIEW-->", svg, 1)}
    for path, content in outputs.items():
        temp = OUTPUT / (path + ".tmp")
        temp.write_text(content, encoding="utf-8")
        temp.replace(OUTPUT / path)
    print(summary if args.targets else summary.splitlines()[2])
    print("Карта и отчёт — build/architecture/index.html и report.md", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("targets", nargs="*", help="Путь, имя файла .kt или символ, например TaskMerge.merge")
    parser.add_argument("--base", default="HEAD", help="Сравнить рабочее дерево с ревизией Git")
    parser.add_argument("--watch", action="store_true", help="Следить за изменениями исходников")
    args = parser.parse_args()
    if not args.watch:
        generate(args)
        return
    previous = None
    while True:
        try:
            inputs = [*inventory(), "desktop/build.gradle.kts", "docs/REGRESSIONS.md"]
            stamp = git("rev-parse", "HEAD"), tracked_files(), [(p, (ROOT / p).stat().st_mtime_ns) for p in inputs]
            if stamp != previous:
                generate(args)
                previous = stamp
        except FileNotFoundError as error:
            # Редактор может атомарно заменить файл между обходом и чтением.
            print(f"{error} · Повтор через 3 секунды", file=sys.stderr)
        time.sleep(3)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
    except (ImportError, ValueError, subprocess.CalledProcessError) as error:
        sys.exit(f"{error} · См. docs/ARCHITECTURE.md")
