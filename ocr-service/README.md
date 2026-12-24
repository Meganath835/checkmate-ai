# OCR service (scoresheet reading with OpenCV + PaddleOCR)

A local, free alternative to the Gemini scoresheet reader. Used by the app by default (`SCORESHEET_PROVIDER=paddle`): the backend sends each scanned photo here. Start it before scanning.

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
.venv/Scripts/python reader.py samples/raphael-ruy-lopez.png             # read a sheet
.venv/Scripts/python compare.py samples/raphael-ruy-lopez.png en_PP-OCRv5_mobile_rec
.venv/Scripts/python service.py                                          # run the local service
```

`reader.py` writes `output/<name>.rows.json` (rows in the same shape the Gemini reader returns) and
`output/<name>.cells.png` (detected cells drawn on the sheet). `compare.py` scores recognition models against
`samples/<name>.truth.txt` through the backend's real `MoveCorrector` (via `tools/Correct.java`; the backend must
have been compiled once with `mvn test` or `mvn compile`). Besides the first-pass numbers it simulates the review
screen: the player fixes the first move marked unclear, the game is re-checked (as the app does after every edit), and
so on. It reports the taps needed (confirm / pick a suggestion / type / delete / add) and the wrong moves that still
got through unflagged.

## Service

`service.py` is a small local HTTP service (Python standard library only) on `127.0.0.1:8090`. It loads the model once
at start-up, then reads one photo at a time.

| Request | Answer |
|---|---|
| `GET /health` | `{"status":"ok","model":"en_PP-OCRv5_mobile_rec"}` |
| `POST /read`, body = the photo bytes (JPG/PNG/WEBP, max 12 MB) | `200` `{isScoresheet, white, black, event, date, result, rows:[{number, white, black, whiteUnclear, blackUnclear}], timingsMs, model}`: the same shape the Gemini reader produces |
| errors | `400 EMPTY`, `413 TOO_LARGE`, `415 UNDECODABLE`, `422 NO_TABLE`, `500 OCR_FAILED`, `404 NOT_FOUND` |

Settings (environment): `OCR_PORT` (8090), `OCR_SERVICE_TOKEN` (if set, callers must send it in `X-OCR-Token`),
`REC_MODEL` (`en_PP-OCRv5_mobile_rec`), `UNCLEAR_BELOW` (0.6), `USE_MKLDNN` (1).
Not read yet: player names, event, date and the result. They come back empty and the player fills them in on the
review screen.

## Pipeline

1. **Upscale** small photos to ~1600 px wide; **straighten** the sheet (largest 4-corner outline to a top-down view).
2. **Clean**: greyscale + adaptive threshold (copes with uneven light).
3. **Find the move table**: long printed lines via morphology; the table is the longest run of evenly spaced rows
   crossed by the lines common to most rows (handwriting adds stray "lines"). A shaded WHITE/BLACK title row is dropped;
   wide columns are moves, a shaded number box at the left of a cell is skipped.
4. **Cut out each cell**, skip blank ones by ink count, paint over grid-line remnants.
5. **PaddleOCR recognition only** on each cell (no page-wide text detection: page OCR took 111 s).
6. The game ends at the first completely empty row; a handwritten `0-1` below it is the result, not moves.

## Checkmate AI templates (exact reading)

Sheets printed from the app's **Scoresheets** page have an ArUco marker (DICT_4X4_50, ids 0–3 clockwise from top-left)
in each corner and a QR code such as `CMAI1;P595.3,841.9;K39.0,39.0,556.3,802.9;R30;Y218.0;H17.4;M60;B1,50.0,171.3,121.3;B31,...`
(page size, marker centres, rows per column, first row top, row height, moves, then per column: first move number,
White box x, Black box x, box width; PDF points from the top-left). `template.py` finds the markers, straightens the page
from them (3 markers are enough for a flat sheet), reads the QR code and cuts out every move box exactly; `reader.py`
tries this first and falls back to the grid detection below for any other sheet.

Results (generated legal game, 72 half-moves, written in handwriting fonts with random size/slant/position, en_PP-OCRv5_mobile_rec):

| Sample | Right after correction (first pass) | Player taps to finish | Wrong moves left unflagged |
|---|---|---|---|
| Default template (60 moves, 2 columns), flat | 38/72 | 13 | 0 |
| Same, simulated phone photo (tilted, uneven light, blur) | 2/72 (one unreadable early move pauses checking) | **4** | 0 |
| Template designed and downloaded in the app (100 moves, 3 columns), phone photo, scanned through the UI | **72/72** (60 read, 11 auto-corrected, 1 to confirm, top suggestion right) | **1** | 0 |

For comparison, the photo of an ordinary printed sheet (Chess4Life, below) needs 26 taps for 40 half-moves.
`tools/make_template_sample.py` writes a game into a blank template image to make such samples.

## Day 2 results (en_PP-OCRv5_mobile_rec, UNCLEAR_BELOW 0.6)

| Sample | Read time | Right after correction (first pass) | Player taps to finish* | Wrong moves left unflagged |
|---|---|---|---|---|
| Real sheet, small scan (400×610), 40 half-moves | 2.3 s | **35/40** | 14 (9 confirm, 4 pick, 1 type) | **0** |
| Same sheet as a simulated phone photo (tilted, on a table, uneven light, blur, JPEG) | 1.8 s | 7/40 | 26 (15 confirm, 4 pick, 7 type) | **0** |
| Different layout (move-number column, one White/Black pair), 26 half-moves | 1.2 s | 23/26 | 10 (7 confirm, 2 pick, 1 type) | **0** |

\* With the review screen re-checking after every fix; "confirm" is one tap on the suggested move.
Read time is through the service with the model already loaded (it loads in ~3 s at start-up).
Gemini for comparison: 50–70 s per sheet, sometimes over 3 minutes or "busy".

What changed today:
- **Whole-game correction (beam search)** in `MoveCorrector`: the 12 most likely move sequences are kept at each step,
  so later moves can overrule an early misread. Real sheet: 16/40 → 36/40 on the first pass.
- **Safer automatic corrections.** A correction is only automatic when it swaps look-alike characters (`es`→e5,
  `NCG`→Nc6). If it has to invent a missing character (`Ne`→Ne7?) or drop a real one, the player confirms it. A move
  written without needed disambiguation (`Nd2` with two knights able to go there) offers both knights instead of
  "correcting" it into a different move. (Costs one move on the real sheet, 36 → 35, but closes two ways wrong moves
  slipped through.)
- **Photos with uneven light**: the shaded number box is now detected relative to the paper's own brightness (a
  darker photo made the whole cell look shaded, cutting off the piece letters: 1/40 → readable).
- **Confidence cut-off 0.6** (was 0.5): on the simulated photo, `g3` was read as the legal move `a3` with
  confidence 0.58. No chess rule can catch a misread that is itself legal, so this is caught by confidence instead,
  for one extra tap per sheet. Every 0.6 run above ends with 0 wrong moves.

Known limits: a photo where an early move is badly read gives a weak first pass (the simulated photo's moves 2–4), but
each fix the player makes lets the rest of the game re-check correctly. The samples are one real sheet plus two made
from it or typed in a handwriting font; real phone photos of other sheets are the next test.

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
  `Nas` for Ng5) puts the board in the wrong position, so every later move is judged against it. Fixed on
  Day 2: choose the whole game at once (beam search over the likely moves at each step), so later moves can overrule
  an early wrong guess.
- **Image quality matters**: this sample is far smaller than a phone photo (3000+ px). Real photos should read better.
- Windows note: Intel oneDNN acceleration crashes PaddleOCR's text *detection* model, but works for the
  *recognition* model used here (`USE_MKLDNN=0` turns it off if needed).

**Verdict: go**, with the Day 2 corrector upgrade as the first task; re-measure on real phone photos.
