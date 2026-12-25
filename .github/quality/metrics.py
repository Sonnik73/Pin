"""Сводка проверки обоих приложений. Только стандартная библиотека Python."""
import json
import sys
from pathlib import Path


def load_timings(path, category):
    values = {}
    for line in path.read_text(encoding='utf-8').splitlines():
        name, raw, limit = line.split('\t')
        value = int(raw)
        if not name or name in values or not 0 <= value <= int(limit):
            raise ValueError(f'{path}: {line}')
        values[name] = value
    expected = ('старт', 'правка') if category == 'Хранилище' else ('Календарь', 'Поиск', 'Pin.zip')
    for operation in expected:
        if not any(operation in key for key in values):
            raise ValueError(f'{path}: нет замера «{operation}»')
    return {f'{category} · {key}, мс': value for key, value in values.items()}


def load_reports(folder):
    metrics = {}
    for category, name in [('Android', 'android'), ('Windows', 'windows'), ('Хранилище', 'store')]:
        metrics.update(load_timings(folder / (name + '.tsv'), category))
    return metrics


def read_json(path):
    return json.loads(path.read_text(encoding='utf-8'))


def measurements(root):
    phone = read_json(root / 'android.json')
    pc = read_json(root / 'windows/windows.json')
    values = {
        'Android · запуск после обновления, мс': phone['start_ms'],
        'Android · PSS, КиБ': phone['pss_kib'],
        'Portable · запуск до готовности окна и профиля, мс': pc['start_ms'],
        'Portable · рабочий набор, КиБ': pc['working_set_kib'],
    }
    for kind, file in [('APK', 'android/apk'), ('MSI', 'windows/msi'), ('Portable ZIP', 'windows/zip')]:
        values[f'{kind}, байт'] = int((root / (file + '.bytes')).read_text().strip())
    for name, value in values.items():
        if type(value) is not int or value <= 0:
            raise ValueError(f'Некорректный замер {name} = {value}')
    values.update(load_reports(root / 'load'))
    return values


def compare(current, previous):
    rows = ['| Показатель | Сейчас | Раньше | Изменение |', '|---|---:|---:|---:|']
    for name, value in current.items():
        old = previous.get(name)
        change = '—'
        if old is not None and old > 0:
            delta = (value - old) / old
            change = f'{delta:+.1%}'
            # Одна виртуальная машина — один замер. Шум в десятки мс не считаем замедлением.
            if delta >= 0.25 and (not name.endswith(', мс') or value - old >= 100):
                change += ' ⚠️'
        rows.append(f'| {name} | {value} | {old if old is not None else "—"} | {change} |')
    return '\n'.join(rows)


def previous_release(release):
    # Для выпуска без отчёта известны только размеры опубликованных пакетов.
    version = release['tagName'].removeprefix('v')
    names = {f'Pin-{version}.apk': 'APK', f'Pin-{version}.msi': 'MSI',
             f'Pin-{version}-Portable.zip': 'Portable ZIP'}
    return dict(version=version, values={
        names[a['name']] + ', байт': a['size'] for a in release['assets'] if a['name'] in names})


def report(root, baseline, version, commit):
    values = measurements(root)
    current = dict(version=version, sha=commit, values=values)
    (root / 'metrics.json').write_text(json.dumps(current, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'## Pin {version} · {commit[:8]}')
    if (baseline / 'metrics.json').exists():
        old = read_json(baseline / 'metrics.json')
        print(f"\nСравнение с Pin {old['version']} · {old['sha'][:8]}.")
    elif (baseline / 'release.json').exists():
        old = previous_release(read_json(baseline / 'release.json'))
        if old['version'] == '1.36':
            old = read_json(Path(__file__).with_name('baseline-1.36.json'))
            print(f"\nСравнение с [Pin 1.36]({old['sources'][0]}). Для запуска и памяти это первый замер.")
        else:
            print(f"\nУ Pin {old['version']} доступны только размеры файлов.")
    else:
        old = {'values': {}}
        print('\nНет предыдущего отчёта. Это первый замер.')
    print('\nРост от 25 % отмечен ⚠️, для времени учитываем разницу от 100 мс. Это повод повторить замер.')
    print('\n' + compare(values, old['values']))


if __name__ == '__main__':
    if sys.argv[1] == 'load':
        print(f'Проверено замеров под нагрузкой — {len(load_reports(Path(sys.argv[2])))}')
    else:
        report(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3], sys.argv[4])
