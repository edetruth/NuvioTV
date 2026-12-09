"""Changed-lines coverage report for sportslive (#1128): python3 changed-lines-coverage.py <base-ref> <jacoco.xml>... (several XMLs = test shards: a line counts as covered if any shard covered it).
Prints one line `CHANGED-LINES COVERAGE: p% (covered/total executable changed lines)` plus uncovered file:line.
A report, never a gate: always exits 0."""
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

base, xml_paths = sys.argv[1], sys.argv[2:]
diff = subprocess.run(["git", "diff", "-U0", f"{base}...HEAD", "--", "app/src/main/java"], capture_output=True, text=True).stdout
changed, cur = {}, None
for l in diff.splitlines():
    if l.startswith("+++ b/"):
        cur = l[6:]
    elif l.startswith("@@") and cur and "/sportslive/" in cur:
        m = re.search(r"\+(\d+)(?:,(\d+))?", l)
        s, n = int(m[1]), int(m[2]) if m[2] is not None else 1
        changed.setdefault(cur, set()).update(range(s, s + n))
hit = {}
for xml_path in xml_paths:
    for pkg in ET.parse(xml_path).getroot().iter("package"):
        for sf in pkg.iter("sourcefile"):
            h = hit.setdefault(f"{pkg.get('name')}/{sf.get('name')}", {})
            for x in sf.iter("line"):
                h[int(x.get("nr"))] = h.get(int(x.get("nr")), False) or int(x.get("ci")) > 0
tot = cov = 0
miss = []
for path, lines in changed.items():
    h = next((v for k, v in hit.items() if path.endswith(k)), {})
    for n in sorted(lines):
        if n in h:
            tot += 1
            cov += h[n]
            if not h[n]:
                miss.append(f"{path.split('/')[-1]}:{n}")
print(f"CHANGED-LINES COVERAGE: {round(100 * cov / tot) if tot else 100}% ({cov}/{tot} executable changed sportslive lines)")
if miss:
    print("uncovered: " + ", ".join(miss[:40]))
