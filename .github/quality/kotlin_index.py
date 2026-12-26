"""Индекс PSI. Kotlin разбирает синтаксис, привязка вызовов к файлам остаётся приближённой."""
import os
import re
import struct
import subprocess
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path


@dataclass
class Source:
    package: str
    errors: list = field(default_factory=list)
    imports: dict = field(default_factory=dict)
    stars: set = field(default_factory=set)
    declarations: list = field(default_factory=list)
    uses: list = field(default_factory=list)


def gradle_lib(root):
    conf = (root / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    distribution = re.search(r"/(gradle-[\d.]+)-(bin|all)\.zip", conf)
    if not distribution:
        raise ValueError("Не распознана версия Gradle")
    version, kind = distribution.groups()
    home = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle"))
    libs = list((home / "wrapper/dists" / f"{version}-{kind}").glob(f"*/{version}/lib"))
    if os.environ.get("GRADLE_HOME"):
        libs.append(Path(os.environ["GRADLE_HOME"]) / "lib")
    for lib in libs:
        if (lib / f"{version.replace('gradle-', 'gradle-core-')}.jar").is_file() and any(
                lib.glob("kotlin-compiler-embeddable-*.jar")):
            return lib
    raise ValueError("Для индекса Kotlin один раз выполните ./gradlew --version (Windows: gradlew.bat --version)")


def parse(root, files):
    paths = list(files)
    payload = bytearray(struct.pack(">I", len(files)))
    for text in files.values():
        content = text.encode("utf-8")
        payload.extend(struct.pack(">I", len(content)))
        payload.extend(content)
    java = Path(os.environ["JAVA_HOME"]) / "bin/java" if os.environ.get("JAVA_HOME") else "java"
    result = subprocess.run([java, "-Xmx1400m", "-Dfile.encoding=UTF-8", "-cp", str(gradle_lib(root) / "*"),
                             str(Path(__file__).with_name("KotlinIndex.java"))],
                            input=payload, stdout=subprocess.PIPE, check=True)
    parsed = {}
    for line in result.stdout.decode("utf-8").splitlines():
        kind, *parts = line.split("\t")
        if kind == "file":
            path = paths[int(parts[0])]
            source = parsed[path] = Source(parts[1])
        elif kind == "error":
            source.errors.append(int(parts[0]))
        elif kind == "decl":
            number, scope, symbol, name = parts
            source.declarations.append((int(number), scope, symbol, name))
        elif kind == "import":
            name, alias = parts
            if alias == "*":
                source.stars.add(name)
            else:
                source.imports[alias] = name
        elif kind in ("ref", "call"):
            number, receiver, name = parts
            source.uses.append((int(number), receiver, name, kind))
        else:
            raise ValueError(f"Неизвестная запись индекса Kotlin: {kind}")
    if parsed.keys() != files.keys():
        raise ValueError("Индекс Kotlin получен не целиком")
    return parsed


def resolve(index, items):
    names, exports = defaultdict(set), defaultdict(set)
    for path, unit in index.items():
        meta = items[path]
        meta["declarations"] = []
        if unit.errors:
            meta["partial"] = True
            meta["errorLines"] = sorted(set(unit.errors))
        if not unit.declarations:
            meta["noSymbols"] = True
        for line, scope, kind, fq in unit.declarations:
            short = fq.removeprefix(unit.package + ".")
            meta["declarations"].append((line, short))
            if "test" not in meta:
                names[fq.rsplit(".", 1)[-1]].add(path)
                if scope != "private":
                    exports[fq].add((path, kind))
                    if ".Companion." in fq:
                        exports[fq.replace(".Companion.", ".")].add((path, kind))

    platforms = {p: set(meta["platform"].split(" + ")) for p, meta in items.items()}
    links = {}
    for src, unit in index.items():
        local = {fq.rsplit(".", 1)[-1] for _, _, _, fq in unit.declarations}
        for line, owner, name, use in unit.uses:
            if not owner and name in local:
                continue
            head = owner or name
            tail = "." + name if owner else ""
            if head in unit.imports:
                candidates = [unit.imports[head] + tail]
            elif head.startswith("com.sonnik.pin."):
                candidates = [head + tail]
            else:
                candidates = [prefix + "." + head + tail for prefix in unit.stars | {unit.package}]
            # Не угадываем цель при одинаковых именах и в вариантах сборки.
            matches = {(dst, fq) for fq in candidates for dst, kind in exports.get(fq, ())
                       if (use == "call" or kind == "property") and platforms[src] <= platforms[dst]}
            if len(matches) == 1:
                dst, fq = matches.pop()
                if src != dst:
                    links[src, line, fq.rsplit(".", 1)[-1], dst] = "KOTLIN" if use == "call" else "PROPERTY"
    return names, links
