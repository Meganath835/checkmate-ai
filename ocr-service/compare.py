"""
Scores recognition models on a sample sheet against its answer key, through the app's real
chess-rule corrector (backend MoveCorrector, run via tools/Correct.java).

    python compare.py samples/raphael-ruy-lopez.png PP-OCRv6_medium_rec en_PP-OCRv5_mobile_rec ...

Two views:
  first pass  - what the review screen shows straight after the scan.
  with player - simulates the review screen: the player fixes the first move marked unclear,
                the game is re-checked (as the app does after every edit), and so on until
                nothing is marked unclear. Counts how much the player had to do and what
                wrong moves still got through without being flagged.
"""
import sys
from pathlib import Path
import subprocess

import reader as f

CLASSPATH = Path("output/_cp.txt").read_text().strip()


def norm(m: str) -> str:
    return m.replace("0", "O").replace("+", "").replace("#", "").strip()


def correct(plies: list[tuple[str, bool]]) -> list[tuple[str, str, str, list[str]]]:
    tsv = Path("output/_plies.tsv")
    tsv.write_text("".join(f"{t}\t{1 if u else 0}\n" for t, u in plies), encoding="utf-8")
    out = subprocess.run(["java", "-cp", CLASSPATH, "tools/Correct.java", str(tsv)],
                         capture_output=True, text=True, encoding="utf-8", check=True).stdout
    rows = []
    for line in out.splitlines():
        if line:
            status, san, read, cands = (line.split("\t") + ["", "", ""])[:4]
            rows.append((status, san, read, [c for c in cands.split(",") if c]))
    return rows


def silent_wrong(checked, truth) -> int:
    return sum(1 for i, c in enumerate(checked)
               if c[0] in ("OK", "CORRECTED") and (i >= len(truth) or norm(c[1]) != norm(truth[i])))


def with_player(plies, truth):
    """Fix the first unclear move with the right answer, re-check, repeat."""
    entries = list(plies)
    actions = {"confirm": 0, "pick": 0, "type": 0, "delete": 0, "add": 0}
    for _ in range(len(truth) + len(plies) + 5):
        checked = correct(entries)
        i = next((k for k, c in enumerate(checked) if c[0] in ("UNCLEAR", "UNCHECKED")), None)
        if i is None:
            break
        if i >= len(truth):                       # something read after the game ended
            entries.pop(i)
            actions["delete"] += 1
            continue
        status, san, _, cands = checked[i]
        if norm(san) == norm(truth[i]):
            actions["confirm"] += 1              # top suggestion was right: one tap
        elif any(norm(c) == norm(truth[i]) for c in cands):
            actions["pick"] += 1                 # right move among the suggestions
        else:
            actions["type"] += 1                 # player drags or types it
        entries[i] = (truth[i], False)
    else:
        checked = correct(entries)
    actions["add"] = max(0, len(truth) - len(checked))
    return actions, silent_wrong(checked, truth)


def main(image: str, models: list[str]) -> None:
    truth = [l.strip() for l in Path(image).with_suffix(".truth.txt").read_text().splitlines()
             if l.strip() and not l.startswith("#")]
    n = len(truth)
    print(f"{'model':<24}{'secs':>6}{'raw right':>11}{'final right':>13}{'to check':>10}{'WRONG but accepted':>20}"
          f"   | with player: confirm/pick/type/delete/add, WRONG left")
    for name in models:
        data = f.read_sheet(image, name, quiet=True)
        plies = []
        for r in data["rows"]:
            plies += [(r["white"], r["whiteUnclear"]), (r["black"], r["blackUnclear"])]
        while plies and not plies[-1][0].strip():
            plies.pop()
        checked = correct(plies)
        raw = sum(1 for i, t in enumerate(truth) if i < len(plies) and norm(plies[i][0]) == norm(t))
        final = sum(1 for i, t in enumerate(truth) if i < len(checked) and norm(checked[i][1]) == norm(t))
        to_check = sum(1 for c in checked if c[0] in ("UNCLEAR", "UNCHECKED"))
        actions, left = with_player(plies, truth)
        secs = data["timings"]["ocr"]
        a = actions
        print(f"{name:<24}{secs:>6.1f}{raw:>7}/{n}{final:>9}/{n}{to_check:>10}{silent_wrong(checked, truth):>20}"
              f"   | {a['confirm']}/{a['pick']}/{a['type']}/{a['delete']}/{a['add']}, {left}")
        detail = Path(f"output/compare_{Path(image).stem}_{name}.txt")
        detail.write_text("\n".join(f"{i + 1:>3} {truth[i] if i < n else '-':<8} read={c[2]!r:<14} {c[0]:<10} -> {c[1]:<7} {c[3]}"
                                    for i, c in enumerate(checked)), encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
