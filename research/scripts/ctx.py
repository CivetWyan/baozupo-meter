"""Print text around each match of a regex in the given files: ctx.py PATTERN BEFORE AFTER FILE..."""
import re, sys
pat, before, after = re.compile(sys.argv[1]), int(sys.argv[2]), int(sys.argv[3])
for f in sys.argv[4:]:
    s = open(f, encoding='utf-8', errors='replace').read()
    for m in pat.finditer(s):
        print(f'== {f} @{m.start()}')
        print(s[max(0, m.start()-before):m.end()+after].replace('\n', ' '))
        print()
