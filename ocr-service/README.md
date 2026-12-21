# OCR service (scoresheet reading with OpenCV + PaddleOCR)

A local, free alternative to the Gemini scoresheet reader. Work in progress: Day 1 of 5.

## Setup (Windows, Python 3.13)

```bash
cd ocr-service
python -m venv .venv
.venv/Scripts/python -m pip install -r requirements.txt
```

Models (about 100 MB) download on first run to `%USERPROFILE%\.paddlex\official_models`.
Set `PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK=True` to skip the slow connectivity check after that.

## Try it

```bash
.venv/Scripts/python feasibility.py samples/raphael-ruy-lopez.png        # read a sheet
.venv/Scripts/python compare.py samples/raphael-ruy-lopez.png PP-OCRv6_medium_rec en_PP-OCRv5_mobile_rec
```

`feasibility.py` writes `output/<name>.rows.json` (rows in the same shape the Gemini reader returns) and
`output/<name>.cells.png` (detected cells drawn on the sheet). `compare.py` scores recognition models against
`samples/<name>.truth.txt` through the backend's real `MoveCorrector` (via `tools/Correct.java`; the backend must
have been compiled once with `mvn test` or `mvn compile`).

## Pipeline

1. **Upscale** small photos to ~1600 px wide; **straighten** the sheet (largest 4-corner outline to a top-down view).
2. **Clean**: greyscale + adaptive threshold (copes with uneven light).
3. **Find the move table**: long printed lines via morphology; the table is the longest run of evenly spaced rows
   crossed by the lines common to most rows (handwriting adds stray "lines"). A shaded WHITE/BLACK title row is dropped;
   wide columns are moves, a shaded number box at the left of a cell is skipped.
4. **Cut out each cell**, skip blank ones by ink count, paint over grid-line remnants.
5. **PaddleOCR recognition only** on each cell (no page-wide text detection: page OCR took 111 s).
6. The game ends at the first completely empty row; a handwritten `0-1` below it is the result, not moves.

## Day 1 results (sample: 400×610 px scan of a real handwritten sheet, 40 half-moves)

| Recognition model | OCR time | Raw reads right | Right after chess-rule correction | To check by player | Wrong but accepted |
|---|---|---|---|---|---|
| PP-OCRv6_medium_rec | 13–68 s | 18/40 | **21/40** | 20 | 1 |
| en_PP-OCRv5_mobile_rec | **1–2 s** | 16/40 | 16/40 | 30 | 0 |
| latin_PP-OCRv5_mobile_rec | 1–2 s | 16/40 | 9/40 | 34 | 0 |
| PP-OCRv5_mobile_rec | 1–2 s | 9/40 | 1/40 | 40 | 0 |
| PP-OCRv5_server_rec | 543 s | 13/40 | 15/40 | 35 | 0 |

Findings:
- **Grid detection works**: 25 rows × 4 move columns found exactly, header/footer rows excluded, number boxes skipped.
- **Most OCR errors are look-alikes** the corrector can fix: `es`→e5, `B65`→Bb5, `Nads`→Nxd5, `Qxds`→Qxd5, `C3`→c3.
  Added to `MoveCorrector` today: lowercase `s` for 5, `a/e/r/X/*` for a hand-written capture `x`, bracketed notes
  like `(ep)` ignored. With these, moves 1–18 are 17/18 right automatically.
- **Main remaining problem: the domino effect.** The corrector decides move by move; one wrong guess (move 19,
  `Nas` for Ng5) puts the board in the wrong position, so every later move is judged against it. Fix planned for
  Day 2: choose the whole game at once (beam search over the likely moves at each step), so later moves can overrule
  an early wrong guess.
- **Image quality matters**: this sample is far smaller than a phone photo (3000+ px). Real photos should read better.
- Windows note: Intel oneDNN acceleration crashes PaddleOCR's text *detection* model, but works for the
  *recognition* model used here (`USE_MKLDNN=0` turns it off if needed).

**Verdict: go**, with the Day 2 corrector upgrade as the first task; re-measure on real phone photos.
