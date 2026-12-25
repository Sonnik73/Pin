"""Разрешить один повтор только для известных сбоев среды в отчётах Gradle."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def transient(stage, problem):
    if stage == 'ui':
        return 'CalledFromWrongThreadException' in problem
    if stage == 'load':
        return 'Failed to fetch maven artifact' in problem and any(
            key in problem for key in ('429', 'Too Many Requests', 'timed out'))
    return False


def retry(stage, folders):
    problems = []
    for folder in folders:
        for report in folder.glob('TEST-*.xml'):
            for test in ET.parse(report).iter('testcase'):
                for element in test:
                    if element.tag in ('failure', 'error'):
                        problems.append(element.attrib.get('message', '') + '\n' + (element.text or ''))
    return bool(problems) and all(transient(stage, problem) for problem in problems)


if __name__ == '__main__':
    sys.exit(0 if retry(sys.argv[1], [Path(f) for f in sys.argv[2:]]) else 1)
