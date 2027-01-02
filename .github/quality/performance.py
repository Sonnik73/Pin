"""Кадры и отклик. Контрольные замеры не блокируют сборку при отсутствии прибора."""
import csv
import math
import re
import statistics
import sys
import xml.etree.ElementTree as ET


def samples(label, values):
    ordered = sorted(values)
    if not ordered or ordered[0] < 0:
        raise ValueError(f'Нет данных для {label}')
    return {
        label + ' · медиана, мс': round(statistics.median(ordered), 2),
        label + ' · P95, мс': round(ordered[math.ceil(0.95 * len(ordered)) - 1], 2),
    }


def windows(root):
    path = root / 'windows/search-frames.tsv'
    with path.open(encoding='utf-8-sig') as source:
        rows = list(csv.DictReader(source, delimiter='\t'))
    result = {}
    for op, label, size in [('scroll', 'прокрутка', 60), ('result', 'отклик поиска', 5)]:
        group = [r for r in rows if r['operation'] == op]
        if sorted(int(r['iteration']) for r in group) != list(range(size)):
            raise ValueError(f'Неполная серия Windows {label}')
        times = [int(r['ns']) / 1e6 for r in group]
        result.update(samples(f'Windows · {label}', times))
    return result


def android_frames(text):
    # Несколько окон могут повторять одни и те же события. Незавершённый кадр
    # с LONG_MAX вместо времени завершения не входит в распределение.
    used = set()
    for block in text.split('---PROFILEDATA---')[1::2]:
        for row in csv.DictReader(block.strip().splitlines()):
            if row['Flags'] != '0':
                continue
            start, end = int(row['IntendedVsync']), int(row['FrameCompleted'])
            if not (0 < start < end and end - start < 60_000_000_000) or (start, end) in used:
                continue
            used.add((start, end))
            yield (end - start) / 1e6


def list_state(path):
    rows, anchors, count = [], {}, None
    for node in ET.parse(path).iter('node'):
        title = node.get('text', '')
        if re.fullmatch(r'Found: \d+', title):
            count = title
        if title.lower().startswith('scroll'):
            rows.append(title.lower())
        if title in ('Buy milk', 'Call John', 'Plan the trip', 'Read the report'):
            bounds = re.fullmatch(r'\[\d+,(\d+)\]\[\d+,(\d+)\]', node.get('bounds', ''))
            if bounds:
                anchors[title] = (int(bounds[1]), int(bounds[2]))
    return count, rows, anchors


def scroll_signature(path, prefix):
    count, start, before = list_state(path / (prefix + 'list.xml'))
    end_count, end, after = list_state(path / (prefix + 'moved.xml'))
    # Если ADB ввёл одинаковые префиксы, число видимых строк само по себе
    # не доказывает прокрутку. Ищем сдвиг целой строки хотя бы на её высоту.
    shifted = any(bottom > top and top - after[title][0] >= bottom - top
                  for title, (top, bottom) in before.items() if title in after)
    def numbered(rows):
        return {s for s in rows if re.fullmatch(r'scrollrow\d+', s)}
    first, last = numbered(start), numbered(end)
    if any(not re.fullmatch(r'scrollrow\d+', s) for s in start + end):
        print(f'::warning::В серии {prefix}list.xml есть неполные названия задач от ADB', file=sys.stderr)
    if (not count or (end_count and count != end_count) or not start or not end
            or not (shifted or (first and last and first != last))):
        raise ValueError('Перемещение списка Android не подтверждено')
    return count, tuple(start), tuple(before)


def android(path, prefix=''):
    def read(name):
        return (path / (prefix + name)).read_text(encoding='utf-8', errors='replace')

    signature = scroll_signature(path, prefix)
    pairs = re.search(r'search_ms=([0-9, ]+)', read('search.txt'))
    trials = re.findall(r'(\d+),(\d+)', pairs[1]) if pairs else []
    if len(trials) != 5:
        raise ValueError('Неполная серия поиска Android')
    result = {}
    for i, label in enumerate(['нет совпадений', 'одна задача']):
        result[f'Android · отклик поиска ({label}) · медиана, мс'] = statistics.median(int(p[i]) for p in trials)
    cold = path / (prefix + 'cold-start.txt')
    if cold.exists():
        result.update(launch_time(cold, 'холодный запуск'))
    frames = []
    for i in range(1, 6):
        group = list(android_frames(read(f'scroll-{i}.txt')))
        if not group:
            raise ValueError(f'Нет завершённых кадров, прокрутка {i}')
        frames.extend(group)
    result.update(samples('Android · прокрутка', frames))
    return signature, result


def launch_time(path, label):
    elapsed = re.search(r'^TotalTime:\s*(\d+)', path.read_text(), re.M)
    return {f'Android · {label}, мс': int(elapsed[1])} if elapsed and int(elapsed[1]) > 0 else {}


def optional(read, *args):
    try:
        return read(*args)
    except (OSError, ValueError, KeyError, TypeError, ET.ParseError, csv.Error) as error:
        print(f'::warning::Пропущен диагностический замер {read.__name__} ({error})', file=sys.stderr)
        return None
