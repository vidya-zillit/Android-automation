#!/usr/bin/env python3
"""
Turns the failed cases of a run into Gradle --tests arguments, to re-run only those.

    python3 tools/failed-tests.py [results dir …]          # default: build/test-results/test
    tools/run-android-kit.sh rerun $(python3 tools/failed-tests.py build/kit-runs/payroll-xml)

JUnit XML names a case by its @DisplayName ("AEC-06 · …"), so the method is found from the test source. Each class
that has a failed case also gets its SEED (method `seed`) and SWEEP (`sweep`) added when it has them: the cases
need the SEED's rights / data, and the SWEEP puts them back. Cases that depend on an earlier case of the same class
(e.g. Expense Cards AEC-07 needs AEC-06) need that one too: add it by hand (see RUNBOOK-android.md, "Dependencies").
"""
import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'src', 'test', 'java')


def methods_by_display(fqcn):
    path = os.path.join(SRC, *fqcn.split('.')) + '.java'
    try:
        src = open(path, encoding='utf-8').read()
    except OSError:
        return {}, set()
    out = {}
    # @DisplayName("…") then (other annotations) then "void name("
    for m in re.finditer(r'@DisplayName\("((?:[^"\\]|\\.)*)"\)\s*(?:@\w+(?:\([^)]*\))?\s*)*(?:public\s+|protected\s+)?void\s+(\w+)\s*\(', src):
        out[m.group(1).replace('\\"', '"').replace('\\\\', '\\')] = m.group(2)
    names = set(re.findall(r'void\s+(\w+)\s*\(\s*\)', src))
    return out, names


def main(dirs):
    dirs = dirs or [os.path.join(ROOT, 'build', 'test-results', 'test')]
    failed = {}
    for d in dirs:
        for f in sorted(glob.glob(os.path.join(d, 'TEST-*.xml'))):
            for tc in ET.parse(f).getroot().iter('testcase'):
                if tc.find('failure') is None and tc.find('error') is None:
                    continue
                failed.setdefault(tc.get('classname'), []).append(tc.get('name'))
    args = []
    for cls, shown in failed.items():
        by, names = methods_by_display(cls)
        picked = []
        if 'seed' in names:
            picked.append('seed')
        for s in shown:
            meth = by.get(s) or next((v for k, v in by.items() if k.split(' · ')[0] == s.split(' · ')[0]), None)
            if meth and meth not in picked:
                picked.append(meth)
            elif not meth:
                print(f'# not found in {cls}: {s}', file=sys.stderr)
        if 'sweep' in names and 'sweep' not in picked:
            picked.append('sweep')
        args += [f'--tests {cls}.{m}' for m in picked]
    print(' '.join(args))


if __name__ == '__main__':
    main(sys.argv[1:])
