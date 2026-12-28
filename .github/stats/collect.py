"""Public release counters and Telegram posts. Only the standard library and gh are required."""
import csv
import json
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path
from urllib.request import urlopen

CHANNEL = "PinPlannerApp"
KINDS = (".apk", ".msi", "-portable.zip")


def releases(pages):
    assets = {}
    for page in pages:
        for release in page:
            if release["draft"] or release["prerelease"]:
                continue
            for item in release["assets"]:
                if item["state"] != "uploaded":
                    continue
                for index, suffix in enumerate(KINDS):
                    if item["name"].lower().endswith(suffix):
                        assets[str(item["id"])] = [index, item["download_count"], item["created_at"]]
    if not assets:
        raise ValueError("Нет файлов приложения в выпусках")
    return assets


def telegram(html):
    chunks = re.split(fr'data-post="{CHANNEL}/(\d+)"', html)
    result = {}
    for key, block in zip(chunks[1::2], chunks[2::2]):
        stamp = re.search(r'<time datetime="([^"]+)"', block)
        views = re.search(r'class="tgme_widget_message_views">([0-9.,]+[KMB]?)<', block)
        tag = re.search(r'github.com/Sonnik73/Pin/releases/tag/(v[0-9.]+)"', block)
        if stamp and views:
            when = datetime.fromisoformat(stamp[1]).astimezone(timezone.utc)
            result[key] = [when.strftime("%Y-%m-%dT%H:%M:%SZ"), views[1], tag[1] if tag else ""]
    if not result:
        raise ValueError("Нет данных о просмотрах Telegram")
    return result


def delta(previous, current, start):
    counts = [0, 0, 0]
    for key, (kind, value, created) in current.items():
        if key in previous:
            counts[kind] += max(0, value - previous[key][1])
        elif created >= start:
            counts[kind] += value
    return counts


def read(path):
    if not path.exists():
        return []
    with path.open(encoding="utf-8", newline="") as stream:
        return list(csv.reader(stream))[1:]


def write(path, fields, rows):
    with path.open("w", encoding="utf-8", newline="") as stream:
        writer = csv.writer(stream, lineterminator="\n")
        writer.writerow(fields)
        writer.writerows(rows)


def update(folder, now, assets, posts):
    days = folder / "daily.csv"
    log = folder / "telegram.csv"
    state = folder / "assets.json"
    rows, history = read(days), read(log)
    if rows and rows[-1][0][:10] >= now[:10]:
        print("Срез за эту дату уже записан")
        return
    totals = [sum(n for k, n, _ in assets.values() if k == i) for i in range(3)]
    changes = [""] * 3
    if rows:
        previous = json.loads(state.read_text())
        changes = delta(previous, assets, rows[-1][0])
        if set(previous) - set(assets):
            print("::warning::Из списка исчезли файлы выпусков. Проверьте полноту данных.")
    rows.append([now, *map(str, totals), *map(str, changes), "ok" if posts else "missing"])
    history.extend([now, key, *post] for key, post in posts.items())
    write(days, ["utc", "apk", "msi", "portable", "new_apk", "new_msi", "new_portable", "telegram"], rows)
    write(log, ["snapshot_utc", "post", "published_utc", "views", "release"], history)
    state.write_text(json.dumps(assets, sort_keys=True, indent=1) + "\n")
    (folder / "README.md").write_text(report(rows, history), encoding="utf-8")


def report(rows, history):
    now, apk, msi, portable, *_ = rows[-1]
    latest = {row[1]: row for row in history}
    posts = sorted(latest.values(), key=lambda row: row[2], reverse=True)
    windows = int(msi) + int(portable)
    lines = ["# Pin · скачивания и Telegram", "", f"Срез {now[:10]} в {now[11:16]} UTC", "",
             "| Всего | Android | Windows | MSI | Portable |", "|---:|---:|---:|---:|---:|",
             f"| {int(apk)+windows} | {apk} | {windows} | {msi} | {portable} |", ""]
    if rows[-1][-1] != "ok":
        lines += ["⚠️ Лента Telegram недоступна. Ниже последние известные просмотры.", ""]
    lines += ["## Последние 30 интервалов", "",
              "| Конец, UTC | Часов | Android | Windows | MSI | Portable | Всего | Посты |",
              "|---|---:|---:|---:|---:|---:|---:|---|"]
    intervals = []
    for before, after in zip(rows, rows[1:]):
        start, end = before[0], after[0]
        hours = (datetime.fromisoformat(end) - datetime.fromisoformat(start)).total_seconds() / 3600
        a, m, p = map(int, after[4:7])
        refs = " ".join(f"[{key}](https://t.me/{CHANNEL}/{key})"
                        for _, key, stamp, *_ in posts if start < stamp <= end)
        intervals.append((start, end, hours, a, m+p, m, p, refs))
    for _, end, hours, a, w, m, p, refs in intervals[-30:][::-1]:
        lines.append(f"| {end[:10]} {end[11:16]} | {hours:.1f} | {a} | {w} | {m} | {p} | {a+w} | {refs} |")
    if not intervals:
        lines += ["", "Первый срез задаёт точку отсчёта. Прирост появится со следующего среза."]
    lines += ["", "## Публикации @PinPlannerApp", "",
              "Сравниваем первый полный интервал после поста со средним за семь предыдущих полных интервалов до поста. "
              "Темп пересчитан на 24 часа. Учитываются интервалы от 20 до 28 часов. Прочерк означает нехватку данных.", "",
              "| Пост | Дата UTC | Версия | Просмотры | Android после / до | Windows после / до |",
              "|---|---|---|---:|---:|---:|"]
    for seen, key, stamp, views, tag in posts[:30]:
        prior = [r for r in intervals if r[1] <= stamp][-7:]
        following = next((r for r in intervals if r[0] >= stamp), None)
        def comparison(index):
            def rate(sample):
                if not sample or any(not 20 <= r[2] <= 28 for r in sample):
                    return "—"
                return f"{24 * sum(r[index] for r in sample) / sum(r[2] for r in sample):.1f}"
            return rate([following] if following else []) + " / " + rate(prior if len(prior) == 7 else [])
        lines.append(f"| [№{key}](https://t.me/{CHANNEL}/{key}) | {stamp[:10]} {stamp[11:16]} | {tag} | "
                     f"{views} ({seen[:10]}) | {comparison(3)} | {comparison(4)} |")
    lines += ["", "Скачивания включают повторные загрузки и автоматические проверки. GitHub не сообщает, кто пришёл из Telegram. "
              "Посты могут попадать в один период. Просмотры взяты из публичной ленты на указанную дату. "
              "Время между постом и ближайшим срезом видно в общей таблице, если сбор уже начался.",
              "", "[История скачиваний](daily.csv) · [История просмотров](telegram.csv) · "
              "[Запуски](https://github.com/Sonnik73/Pin/actions/workflows/downloads.yml)"]
    return "\n".join(lines) + "\n"


if __name__ == "__main__":
    raw = subprocess.check_output(["gh", "api", "--paginate", "--jq", ".[]",
                                   "repos/Sonnik73/Pin/releases?per_page=100"])
    assets = releases([[json.loads(line) for line in raw.splitlines()]])
    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    try:
        with urlopen(f"https://t.me/s/{CHANNEL}", timeout=20) as response:
            posts = telegram(response.read().decode())
    except (OSError, ValueError) as error:
        print(f"::warning::Telegram недоступен ({type(error).__name__})")
        posts = {}
    update(Path(sys.argv[1]), now, assets, posts)
