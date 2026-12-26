"""Общий вид Pin. Один блок на файл, вызовы между группами считаются по карте Kotlin."""
from collections import Counter
from html import escape
from pathlib import Path


# (столбец, ряд) — платформы и логические части. Это не отдельные модули Gradle.
COLUMNS = (
    ("Android", "Android", ":app  /  APK", "#55e5bd"),
    ("Android + Windows", "Общий код", "Kotlin  /  два модуля", "#62bdff"),
    ("Windows", "Windows", ":desktop  /  MSI + Portable", "#ba9dff"),
)
GROUPS = (
    (("Экраны Android", "Compose, навигация, ввод"),
     ("Общий интерфейс", "Темы, компоненты, анимации"),
     ("Окна Windows", "Compose Desktop, календарь, редактор")),
    (("Службы телефона", "Виджеты, напоминания, Крепость"),
     ("Логика планировщика", "Задачи, повторы, привычки, даты"),
     ("Службы Windows", "Запуск, уведомления, обновления")),
    (("Хранилище Android", "Room, синхронизация, Google Диск"),
     ("Данные и обмен", "Правки, конфликты, Markdown, Pin.zip"),
     ("Хранилище Windows", "Файлы, изменения, пароли")),
    (("Тесты Android", "Экраны, Room, провайдер и виджеты"),
     ("Общие тесты", "Запускаются на обеих платформах"),
     ("Тесты Windows", "Окна, уведомления, Portable")),
)
SUPPORT = ("Сборка Gradle", "Ресурсы Android", "Ресурсы Windows", "Проверки и CI", "Документация", "Витрина F-Droid")
WINDOWS_DATA = set("Edits PeopleFiles PinData SecretStore SharedFilePassword Store".split())
WINDOWS_SERVICES = set("Alerts Main MemoryTrim Portable Prefs Quit Services TaskPrinter Updater WindowsAppId".split())


def group(path, meta):
    if "test" in meta:
        return 3
    name = Path(path).stem
    if meta["platform"] == "Windows":
        if name in WINDOWS_DATA:
            return 2
        return 1 if name in WINDOWS_SERVICES else 0
    if "/ui/" in path or name in {"MainActivity", "PinApp"}:
        return 0
    return 2 if "/data/" in path or "/sync/" in path else 1


def support_group(path):
    if path.startswith("gradle") or path.endswith(".gradle.kts") or path in (".gitignore", "app/proguard-rules.pro"):
        return 0
    for prefix, index in (("app/", 1), ("desktop/", 2), (".github/", 3), ("fastlane/", 5)):
        if path.startswith(prefix):
            return index
    return 4


def overview(files, links, tracked):
    groups = []
    for row, labels in enumerate(GROUPS):
        for col, (title, subtitle) in enumerate(labels):
            groups.append({"name": title, "hint": subtitle, "paths": []})
    for name in SUPPORT:
        groups.append({"name": name, "paths": []})
    membership = {}
    for path, meta in files.items():
        col = next(i for i, c in enumerate(COLUMNS) if c[0] == meta["platform"])
        index = 3 * group(path, meta) + col
        groups[index]["paths"].append(path)
        membership[path] = index
    for path in sorted(set(tracked) - files.keys()):
        groups[12 + support_group(path)]["paths"].append(path)
    counts = Counter((membership[s], membership[d]) for s, _, _, d, _ in links)
    return {"groups": groups, "edges": [(s, d, n) for (s, d), n in sorted(counts.items())]}


def render(data):
    """Автономный SVG и тот же рисунок внутри интерактивного отчёта."""
    groups = data["overview"]["groups"]
    counts = {(s, d): n for s, d, n in data["overview"]["edges"]}
    totals = [len(g["paths"]) for g in groups]
    # Число рядов растёт вместе с исходниками. На схеме нет усечения списка.
    height = 152 + max(0, (max(totals[:12]) + 23) // 24 - 3) * 17
    pitch = height + 58
    base = 193 + 4 * pitch
    canvas = base + 151
    bg, white, dim = "#09121e", "#eef6ff", "#adc1d4"
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" width="1520" height="{canvas}" viewBox="0 0 1520 {canvas}" '
           'font-family="Arial, sans-serif" role="group" aria-label="Архитектура Pin">',
           '<title>Pin · Архитектура проекта</title>',
           '<defs><pattern id="dots" width="20" height="20" patternUnits="userSpaceOnUse">'
           '<circle cx="2" cy="2" r="0.9" fill="#203044"/></pattern></defs>']

    def label(x, y, value, size=17, fill=white, bold=False, align="start"):
        weight = 700 if bold else 400
        out.append(f'<text x="{x}" y="{y}" text-anchor="{align}" font-size="{size}" '
                   f'font-weight="{weight}" fill="{fill}">{escape(str(value))}</text>')

    def box(x, y, w, h, color, radius=0, border="none"):
        out.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{radius}" '
                   f'fill="{color}" stroke="{border}"/>')

    def point(index):
        return 50 + index % 3 * 510, 193 + index // 3 * pitch

    box(0, 0, 1520, canvas, bg)
    box(0, 122, 1520, base - 124, "url(#dots)")
    box(50, 37, 16, 16, "#ff786b", 8)
    label(80, 57, "Pin", 37, white, True)
    label(157, 56, "Архитектура проекта", 32)
    label(1470, 53, f'{sum(totals)} файлов   /   {len(data["files"])} Kotlin   /   {data["commit"]}', 20, white, True, "end")
    label(50, 94, "Слева и справа — код платформ. В центре — общие исходники, которые Gradle подключает в обе сборки.", 18, dim)
    box(50, 119, 1420, 1, "#293f54")
    for col, (_, title, desc, color) in enumerate(COLUMNS):
        x, _ = point(col)
        box(x, 146, 5, 23, color, 2)
        label(x + 16, 165, title, 23, color, True)
        label(x + 400, 165, desc, 16, dim, False, "end")

    def arrow(src, dst, start, end, direction, curve=False):
        if not counts.get((src, dst)):
            return
        x, y = start
        u, v = end
        cx, cy = (x + u) / 2, (y + v) / 2
        path = f'M{x},{y} ' + (f'C{cx},{y} {cx},{v} {u},{v}' if curve else f'L{u},{v}')
        color = COLUMNS[src % 3][3]
        dash = ' stroke-dasharray="5 5"' if src >= 9 else ""
        dx, dy = direction
        a, b = u - 10 * dx, v - 10 * dy
        out.append(f'<g data-source="{src}" data-target="{dst}"><title>{groups[src]["name"]} → '
                   f'{groups[dst]["name"]} · {counts[src, dst]}</title>'
                   f'<path d="{path}" stroke="{color}" stroke-width="2" fill="none"{dash}/>'
                   f'<path d="M{u},{v} L{a+5*dy},{b+5*dx} L{a-5*dy},{b-5*dx} Z" fill="{color}"/>')
        box(cx - 21, cy - 11, 42, 22, bg, 6)
        label(cx, cy + 6, counts[src, dst], 16, color, True, "middle")
        out.append('</g>')

    # Обзор показывает горизонтальные связи с общим кодом, соседние слои
    # и прямые обращения к engine. Полный список, включая обратные, есть в HTML.
    for left, right in ((0, 1), (2, 1), (3, 4), (5, 4), (6, 7), (8, 7),
                        (0, 4), (2, 4), (6, 4), (8, 4)):
        x, y = point(left)
        u, v = point(right)
        dx = 1 if x < u else -1
        delta = 0 if y == v else (1 if y < v else -1)
        arrow(left, right, (x + 200 + dx * 200, y + height // 2 + delta * 43),
              (u + 200 - dx * 202, v + height // 2 - delta * 43), (dx, 0), bool(delta))
    for src, dst in ((0, 3), (1, 4), (2, 5), (3, 6), (4, 7), (7, 4), (5, 8), (9, 6), (10, 7), (11, 8)):
        x, y = point(src)
        _, v = point(dst)
        cx = x + (140 if src == 4 else 260 if src == 7 else 200)
        if y < v:
            arrow(src, dst, (cx, y + height), (cx, v - 2), (0, 1))
        else:
            arrow(src, dst, (cx, y), (cx, v + height + 2), (0, -1))

    for index, group_info in enumerate(groups):
        title = group_info["name"]
        out.append(f'<g data-group="{index}" tabindex="0" role="button" aria-label="{title}, '
                   f'файлов {totals[index]}"><title>{title}</title>')
        if index < 12:
            x, y = point(index)
            color = COLUMNS[index % 3][3]
            box(x, y, 400, height, ("#10282c", "#10243b", "#201e38")[index % 3], 15, "#3d5067")
            label(x + 19, y + 34, title, 22, white, True)
            label(x + 380, y + 35, totals[index], 24, color, True, "end")
            label(x + 19, y + 61, group_info["hint"], 17, dim)
            for i, path in enumerate(group_info["paths"]):
                meta = data["files"][path]
                incomplete = meta.get("partial") or meta.get("noSymbols")
                out.append(f'<g data-index="{i}"><title>{escape(path)}</title>')
                box(x + 20 + i % 24 * 15, y + 83 + i // 24 * 17, 11, 12,
                    "#ffc377" if incomplete else color, 2)
                out.append('</g>')
        else:
            x = 50 + (index - 12) * 240
            box(x, base + 12, 220, 57, "#152333", 10, "#344b60")
            label(x + 13, base + 47, title, 17)
            label(x + 206, base + 47, totals[index], 18, "#c8def0", True, "end")
        out.append('</g>')
    label(50, base - 7, "Остальные файлы репозитория", 19, white, True)
    box(50, base + 104, 11, 12, "#62bdff", 2)
    label(72, base + 116, "Один файл Kotlin", 16, dim)
    box(256, base + 104, 11, 12, "#ffc377", 2)
    label(278, base + 116, "Проверить вручную", 16, dim)
    label(1470, base + 116, "Стрелки показывают основные направления вызовов. Числа на них — найденные связи.", 16, dim, False, "end")
    out.append('</svg>')
    return "".join(out)
