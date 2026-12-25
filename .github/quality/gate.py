"""Проверки после Gradle, до следующего прогона, перезаписывающего XML."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def required(stage, document):
    tests = []
    for line in document.splitlines():
        if not line.startswith('| ') or line.startswith('| Прогон '):
            continue
        scope, suite, method, _ = [s.strip() for s in line.strip('|').split('|')]
        if scope not in ('shared', 'android', 'windows', 'exchange', 'ui'):
            raise ValueError(f'Неизвестный прогон {scope}')
        if stage == scope or (scope == 'shared' and stage in ('android', 'windows')):
            tests.append(('com.sonnik.pin.' + suite, method))
    if not tests:
        raise ValueError(f'Нет сценариев для {stage}')
    return tests


def verify(stage, document, directories):
    expected = required(stage, document)
    passed = set()
    for folder in directories:
        for report in folder.glob('TEST-*.xml'):
            for test in ET.parse(report).iter('testcase'):
                if not any(test.find(key) is not None for key in ('skipped', 'failure', 'error')):
                    passed.add((test.attrib['classname'], test.attrib['name']))
    missing = set(expected) - passed
    if missing:
        raise ValueError('Не прошли обязательные тесты: ' + ', '.join(
            f'{suite}.{method}' for suite, method in sorted(missing)))
    print(f'{stage} — подтверждено {len(expected)} обязательных сценариев')


if __name__ == '__main__':
    verify(sys.argv[1], Path('docs/REGRESSIONS.md').read_text(encoding='utf-8'),
           [Path(path) for path in sys.argv[2:]])
