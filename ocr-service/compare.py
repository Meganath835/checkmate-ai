"""
Scores recognition models on a sample sheet against its answer key, through the app's real
chess-rule corrector (backend MoveCorrector, run via tools/Correct.java).

    python compare.py samples/raphael-ruy-lopez.png PP-OCRv6_medium_rec en_PP-OCRv5_mobile_rec ...
"""
import os
import subprocess
import sys
from pathlib import Path

import feasibility as f

CLASSPATH = Path("output/_cp.txt").read_text().strip()


def norm(m: str) -> str:
    return m.replace("0", "O").replace("+", "").replace("#", "").strip()


def correct(plies: list[tuple[str, bool]]) -> list[tuple[str, str, str]]:
    tsv = Path("output/_plies.tsv")
    tsv.write_text("".join(f"{t}\t{1 if u else 0}\n" for t, u in plies), encoding="utf-8")
    out = subprocess.run(["java", "-cp", CLASSPATH, "tools/Correct.java", str(tsv)],
                         capture_output=True, text=True, encoding="utf-8", check=True).stdout
    return [tuple((line.split("\t") + ["", ""])[:3]) for line in out.splitlines() if line]


def main(image: str, models: list[str]) -> None:
    truth = [l.strip() for l in Path(image).with_suffix(".truth.txt").read_text().splitlines()
             if l.strip() and not l.startswith("#")]
    print(f"{'model':<24}{'secs':>6}{'raw right':>11}{'final right':>13}{'to check':>10}{'WRONG but accepted':>20}")
    for name in models:
        data = f.read_sheet(image, name, quiet=True)
        plies = []
        for r in data["rows"]:
            plies += [(r["white"], r["whiteUnclear"]), (r["black"], r["blackUnclear"])]
        checked = correct(plies)
        n = len(truth)
        raw = sum(1 for i, t in enumerate(truth) if i < len(plies) and norm(plies[i][0]) == norm(t))
        final = sum(1 for i, t in enumerate(truth) if i < len(checked) and norm(checked[i][1]) == norm(t))
        to_check = sum(1 for c in checked if c[0] in ("UNCLEAR", "UNCHECKED"))
        silent = sum(1 for i, c in enumerate(checked) if c[0] in ("OK", "CORRECTED") and i < n and norm(c[1]) != norm(truth[i]))
        secs = data["timings"]["ocr"]
        print(f"{name:<24}{secs:>6.1f}{raw:>7}/{n}{final:>9}/{n}{to_check:>10}{silent:>20}")
        detail = Path(f"output/compare_{name}.txt")
        detail.write_text("\n".join(f"{i + 1:>3} {truth[i] if i < n else '-':<8} read={c[2]!r:<14} {c[0]:<10} -> {c[1]}"
                                    for i, c in enumerate(checked)), encoding="utf-8")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2:])
