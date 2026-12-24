"""
Reads a photographed handwritten chess scoresheet with OpenCV (find and cut out the move cells) + PaddleOCR (read each cell).

    python reader.py samples/raphael-ruy-lopez.png

Pipeline
  1. Upscale small photos, then straighten the sheet (largest 4-corner outline -> top-down view).
  2. Clean: greyscale + adaptive threshold (handles uneven light and shadows).
  3. Find the table: long horizontal / vertical printed lines via morphology.
  4. Cut out every move cell (inside the lines), skip empty cells by ink count.
  5. PaddleOCR text *recognition only* on each cell (no page-wide detection: much faster).

Writes output/<name>.rows.json (rows like the Gemini reader returns) and
output/<name>.cells.png (the detected cells drawn on the sheet, to check the grid by eye).
"""
from __future__ import annotations

import json
import os
import sys
import time
from pathlib import Path

os.environ.setdefault("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK", "True")

import cv2
import numpy as np

TARGET_WIDTH = 1600          # small photos are upscaled to about this width
MIN_INK_RATIO = 0.012        # a cell with less dark ink than this is treated as blank
# OCR confidence below this marks a cell "unsure" (the player confirms it on the review screen).
UNCLEAR_BELOW = float(os.environ.get("UNCLEAR_BELOW", "0.6"))
RECOGNITION_MODEL = os.environ.get("REC_MODEL", "en_PP-OCRv5_mobile_rec")
# Intel oneDNN acceleration: much faster on CPU, but crashes some Paddle models on Windows.
USE_MKLDNN = os.environ.get("USE_MKLDNN", "1") == "1"


# ---------------------------------------------------------------- 1. load + straighten
class ReadError(Exception):
    """The image can't be decoded, or no move table was found in it."""


def load(source: str | bytes) -> np.ndarray:
    """A file path or the raw bytes of an uploaded photo."""
    if isinstance(source, (bytes, bytearray)):
        img = cv2.imdecode(np.frombuffer(source, np.uint8), cv2.IMREAD_COLOR)
    else:
        img = cv2.imread(source)
    if img is None:
        raise ReadError("The image could not be decoded (use JPG, PNG or WEBP).")
    scale = max(1.0, TARGET_WIDTH / img.shape[1])
    if scale > 1:
        img = cv2.resize(img, None, fx=scale, fy=scale, interpolation=cv2.INTER_CUBIC)
    return img


def order_corners(pts: np.ndarray) -> np.ndarray:
    s, d = pts.sum(1), np.diff(pts, axis=1).ravel()
    return np.array([pts[s.argmin()], pts[d.argmin()], pts[s.argmax()], pts[d.argmax()]], dtype=np.float32)


def straighten(img: np.ndarray) -> tuple[np.ndarray, bool]:
    """Warps the sheet to a top-down view when a clear 4-corner outline is found."""
    grey = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    edges = cv2.Canny(cv2.GaussianBlur(grey, (5, 5), 0), 50, 150)
    edges = cv2.dilate(edges, np.ones((3, 3), np.uint8))
    contours, _ = cv2.findContours(edges, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    h, w = grey.shape
    for c in sorted(contours, key=cv2.contourArea, reverse=True)[:5]:
        approx = cv2.approxPolyDP(c, 0.02 * cv2.arcLength(c, True), True)
        area = cv2.contourArea(approx)
        if len(approx) == 4 and 0.4 * w * h < area < 0.97 * w * h:
            tl, tr, br, bl = order_corners(approx.reshape(4, 2).astype(np.float32))
            width = int(max(np.linalg.norm(tr - tl), np.linalg.norm(br - bl)))
            height = int(max(np.linalg.norm(bl - tl), np.linalg.norm(br - tr)))
            m = cv2.getPerspectiveTransform(np.array([tl, tr, br, bl]),
                                            np.array([[0, 0], [width, 0], [width, height], [0, height]], dtype=np.float32))
            return cv2.warpPerspective(img, m, (width, height)), True
    return img, False  # already a flat scan, or no clear outline


# ---------------------------------------------------------------- 2-3. clean + find grid
def binarize(img: np.ndarray) -> np.ndarray:
    grey = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    return cv2.adaptiveThreshold(grey, 255, cv2.ADAPTIVE_THRESH_MEAN_C, cv2.THRESH_BINARY_INV, 25, 15)


def line_positions(profile: np.ndarray, threshold: float, merge: int) -> list[int]:
    """Centres of runs where the projection profile is above threshold."""
    idx = np.where(profile > threshold)[0]
    if len(idx) == 0:
        return []
    groups, start, prev = [], idx[0], idx[0]
    for i in idx[1:]:
        if i - prev > merge:
            groups.append((start + prev) // 2)
            start = i
        prev = i
    groups.append((start + prev) // 2)
    return groups


def find_grid(binary: np.ndarray) -> tuple[list[int], list[int], np.ndarray]:
    h, w = binary.shape
    horiz = cv2.morphologyEx(binary, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_RECT, (w // 12, 1)))
    vert = cv2.morphologyEx(binary, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_RECT, (1, h // 20)))
    ys = line_positions(horiz.sum(1) / 255, w * 0.25, merge=4)
    xs = line_positions(vert.sum(0) / 255, h * 0.25, merge=4)
    return ys, xs, vert


def row_signature(vert: np.ndarray, y0: int, y1: int) -> tuple[int, ...]:
    """x positions of the vertical lines that cross this row (top to bottom)."""
    band = vert[y0 + 2:y1 - 2]
    if band.shape[0] <= 0:
        return ()
    return tuple(line_positions((band > 0).sum(0), band.shape[0] * 0.6, merge=6))


def has_lines(sig: tuple[int, ...], lines: list[int], tol: int = 12) -> bool:
    return all(any(abs(x - l) <= tol for x in sig) for l in lines)


def dominant_lines(sigs: list[tuple[int, ...]], share: float = 0.4, tol: int = 12) -> list[int]:
    """Vertical lines present in many rows: the table's real column lines (handwriting adds stray ones)."""
    clusters: list[list[int]] = []
    for sig in sigs:
        for x in sig:
            for c in clusters:
                if abs(np.mean(c) - x) <= tol:
                    c.append(x)
                    break
            else:
                clusters.append([x])
    return sorted(int(np.mean(c)) for c in clusters if len(c) >= share * len(sigs))


def table_rows(ys: list[int], vert: np.ndarray, grey: np.ndarray) -> tuple[list[tuple[int, int]], list[int]]:
    """
    The move table is the longest run of evenly spaced rows that all contain the table's column
    lines. Header boxes (event, names) and footer lines (result, signature) lack some of them.
    A shaded "WHITE / BLACK" title row inside the run is dropped.
    """
    bands = list(zip(ys[:-1], ys[1:]))
    if not bands:
        return [], []
    typical = float(np.median(np.diff(ys)))
    sigs = [row_signature(vert, y0, y1) for y0, y1 in bands]
    regular = [s for (y0, y1), s in zip(bands, sigs) if 0.7 * typical <= y1 - y0 <= 1.3 * typical]
    lines = dominant_lines(regular)
    best: list[tuple[int, int]] = []
    run: list[tuple[int, int]] = []
    for (y0, y1), sig in zip(bands, sigs):
        if 0.7 * typical <= (y1 - y0) <= 1.3 * typical and len(lines) >= 2 and has_lines(sig, lines):
            run.append((y0, y1))
        else:
            best, run = (run if len(run) > len(best) else best), []
    best = run if len(run) > len(best) else best
    if not best:
        return [], lines
    brightness = [float(np.median(grey[y0 + 3:y1 - 3])) for y0, y1 in best]
    typical_b = float(np.median(brightness))
    return [r for r, br in zip(best, brightness) if br > typical_b - 25], lines


def move_columns(xs: list[int]) -> list[tuple[str, int, int]]:
    """Wide columns hold moves, narrow ones move numbers: [num, White, Black, num, White, Black]."""
    cols = list(zip(xs[:-1], xs[1:]))
    widths = np.array([b - a for a, b in cols])
    wide = widths > 0.6 * widths.max()
    out, side = [], "white"
    for (a, b), is_wide in zip(cols, wide):
        if not is_wide:
            side = "white"           # a number column starts a new White/Black pair
            continue
        out.append((side, a, b))
        side = "black" if side == "white" else "white"
    return out


# ---------------------------------------------------------------- 4. cut cells
def skip_number_box(grey: np.ndarray, rows: list[tuple[int, int]], x0: int, x1: int) -> int:
    """Many sheets print the move number in a shaded box at the left of the White cell: start after it."""
    if not rows:
        return x0
    band = np.concatenate([grey[y0 + 4:y1 - 4, x0:x1] for y0, y1 in rows], axis=0)
    shade = band.mean(0)
    # Compare with this column's own paper (its right half), not a fixed level: photos are
    # often darker or unevenly lit, which would make plain paper look "shaded".
    paper = float(np.percentile(shade[len(shade) // 2:], 90))
    x = 0
    limit = int((x1 - x0) * 0.25)
    while x < limit and shade[x] < paper - 30:
        x += 1
    return x0 + x + 4 if x > 6 else x0


def cell_crop(img: np.ndarray, binary: np.ndarray, x0: int, y0: int, x1: int, y1: int):
    pad_y = max(2, int((y1 - y0) * 0.12))
    pad_x = max(3, int((x1 - x0) * 0.03))
    ink = binary[y0 + pad_y:y1 - pad_y, x0 + pad_x:x1 - pad_x]
    if ink.size == 0 or (ink > 0).mean() < MIN_INK_RATIO:
        return None
    # Expand a little vertically: handwriting often pokes above/below the printed line.
    grow = int((y1 - y0) * 0.15)
    crop = img[max(0, y0 - grow + pad_y):y1 + grow - pad_y, x0 + pad_x:x1 - pad_x].copy()
    # Paint over remnants of the printed grid lines so they aren't read as "1" or "l".
    g = cv2.cvtColor(crop, cv2.COLOR_BGR2GRAY)
    b = cv2.adaptiveThreshold(g, 255, cv2.ADAPTIVE_THRESH_MEAN_C, cv2.THRESH_BINARY_INV, 25, 15)
    lines = cv2.morphologyEx(b, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_RECT, (max(10, crop.shape[1] // 2), 1)))
    lines |= cv2.morphologyEx(b, cv2.MORPH_OPEN, cv2.getStructuringElement(cv2.MORPH_RECT, (1, max(10, int(crop.shape[0] * 0.8)))))
    crop[lines > 0] = 255
    return cv2.copyMakeBorder(crop, 8, 8, 12, 12, cv2.BORDER_CONSTANT, value=(255, 255, 255))


# ---------------------------------------------------------------- read a sheet
_models: dict[str, object] = {}

FULL_WIDTH = str.maketrans({"？": "?", "！": "!", "（": "(", "）": ")", "＋": "+", "＝": "=", "：": ":", "—": "-", "–": "-"})


def clean_text(text: str) -> str:
    """Full-width punctuation to ASCII; drop characters that can't appear in chess notation."""
    t = text.translate(FULL_WIDTH).strip()
    return "".join(ch for ch in t if ch.isascii() or ch == "½").strip()


def recognise(cells: list[dict], model_name: str, timings: dict) -> list[dict]:
    """Runs PaddleOCR on every cell with ink; sets "text" and "score" on those cells."""
    from paddleocr import TextRecognition
    t = time.time()
    if model_name not in _models:
        _models[model_name] = TextRecognition(model_name=model_name, enable_mkldnn=USE_MKLDNN)
    model = _models[model_name]
    timings["model_load"] = time.time() - t
    inked = [c for c in cells if c["crop"] is not None]
    t = time.time()
    results = list(model.predict(input=[c["crop"] for c in inked], batch_size=16)) if inked else []
    timings["ocr"] = time.time() - t
    for c, r in zip(inked, results):
        c["text"], c["score"] = clean_text(r["rec_text"]), float(r["rec_score"])
    return inked


def assemble(cells: list[dict]) -> tuple[list[dict], str]:
    """Cells with "number" and "side" (and "text"/"score" when read) -> numbered rows and the result."""
    by_number: dict[int, dict] = {}
    for c in cells:
        number = c["number"]
        entry = by_number.setdefault(number, {"number": number, "white": "", "black": "",
                                              "whiteUnclear": False, "blackUnclear": False,
                                              "whiteScore": None, "blackScore": None})
        if c.get("text"):
            entry[c["side"]] = c["text"]
            entry[c["side"] + "Score"] = round(c["score"], 2)
            entry[c["side"] + "Unclear"] = c["score"] < UNCLEAR_BELOW
    numbered = [by_number[n] for n in sorted(by_number)]
    # A handwritten result ("0-1", "1-0", "1/2") written across empty rows is the result, not moves.
    result = ""
    for r in numbered:
        for side in ("white", "black"):
            t = r[side].replace(" ", "").replace("—", "-").replace("–", "-").replace("O", "0")
            if t in {"0-1", "1-0", "1/2", "1/2-1/2", "½-½", "½"}:
                result = result or ("1/2-1/2" if "1/2" in t or "½" in t else t)
                r[side], r[side + "Unclear"] = "", False
    # The moves end at the first completely empty row; anything below is the result or notes.
    for i, r in enumerate(numbered):
        if not r["white"] and not r["black"]:
            numbered = numbered[:i]
            break
    return numbered, result


def read_template(img: np.ndarray, model_name: str, say) -> dict | None:
    """Exact reading of a Checkmate AI printed template (corner markers + layout QR code)."""
    import template
    t = time.time()
    found = template.locate(img)
    if found is None:
        return None
    page, layout = found
    binary = binarize(page)
    cells, debug = [], page.copy()
    for c in template.cells(layout):
        crop = cell_crop(page, binary, c["x0"], c["y0"], c["x1"], c["y1"])
        cells.append({"number": c["number"], "side": c["side"], "crop": crop})
        colour = (0, 160, 0) if crop is not None else (200, 200, 200)
        cv2.rectangle(debug, (c["x0"] + 2, c["y0"] + 2), (c["x1"] - 2, c["y1"] - 2), colour, 2)
    timings = {"opencv": time.time() - t}
    say(f"Checkmate AI template: {layout['moves']} moves, {len(layout['blocks'])} column(s), {layout['rows']} rows")
    inked = recognise(cells, model_name, timings)
    numbered, result = assemble(cells)
    return {"rows": numbered, "result": result, "timings": timings, "cells_read": len(inked), "debug": debug,
            "layout": "template"}


def read_sheet(source: str | bytes, model_name: str = RECOGNITION_MODEL, quiet: bool = False) -> dict:
    say = (lambda *a, **k: None) if quiet else print
    timings = {}
    t = time.time()
    img = load(source)
    from_template = read_template(img, model_name, say)
    if from_template is not None:
        return from_template
    img, warped = straighten(img)
    binary = binarize(img)
    ys, xs, vert = find_grid(binary)
    grey = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    rows, lines = table_rows(ys, vert, grey)
    # Columns: the table's own lines, plus the sheet's left edge when the outer border isn't detected.
    if lines and lines[0] > img.shape[1] * 0.08:
        lines = [0] + lines
    cols = move_columns(lines) if rows else []
    cols = [(side, skip_number_box(grey, rows, x0, x1), x1) for side, x0, x1 in cols]
    timings["opencv"] = time.time() - t
    say(f"sheet {'straightened' if warped else 'already flat'}; {len(ys)} horizontal / {len(xs)} vertical lines;"
          f" table has {len(rows)} rows x {len(cols)} move columns")
    if not rows or not cols:
        raise ReadError("No scoresheet move table was found in this photo.")

    # Cells in reading order: left half rows 1..N, then right half rows N+1..2N.
    halves = [cols[i:i + 2] for i in range(0, len(cols), 2)]
    cells, debug = [], img.copy()
    for h_index, half in enumerate(halves):
        for r_index, (y0, y1) in enumerate(rows):
            for side, x0, x1 in half:
                crop = cell_crop(img, binary, x0, y0, x1, y1)
                cells.append({"half": h_index, "row": r_index, "side": side, "crop": crop})
                colour = (0, 160, 0) if crop is not None else (200, 200, 200)
                cv2.rectangle(debug, (x0 + 2, y0 + 2), (x1 - 2, y1 - 2), colour, 2)

    inked = recognise(cells, model_name, timings)

    # The first table row may be the printed "WHITE / BLACK" header: drop it.
    header_rows = {c["row"] for c in inked if c["row"] == 0 and c.get("text", "").upper().strip(" .") in {"WHITE", "BLACK", "WHTE", "WITE", "BLAOK", "BUACK"}}
    row_count = len(rows) - len(header_rows)
    numbered_cells = [dict(c, number=c["half"] * row_count + (c["row"] - len(header_rows)) + 1)
                      for c in cells if c["row"] not in header_rows]
    numbered, result = assemble(numbered_cells)
    return {"rows": numbered, "result": result, "timings": timings, "cells_read": len(inked), "debug": debug,
            "layout": "grid"}


def main(path: str) -> None:
    data = read_sheet(path)
    numbered, result, timings = data["rows"], data["result"], data["timings"]
    out = Path("output")
    out.mkdir(exist_ok=True)
    name = Path(path).stem
    (out / f"{name}.rows.json").write_text(json.dumps({"result": result, "rows": numbered, "timings": timings}, indent=1))
    cv2.imwrite(str(out / f"{name}.cells.png"), data["debug"])
    for r in numbered:
        print(f"{r['number']:>3}. {r['white']:<10} ({r['whiteScore']})   {r['black']:<10} ({r['blackScore']})")
    print("result:", result or "(not found)")
    print("timings (s):", {k: round(v, 1) for k, v in timings.items()}, f"| cells read: {data['cells_read']}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "samples/raphael-ruy-lopez.png")
