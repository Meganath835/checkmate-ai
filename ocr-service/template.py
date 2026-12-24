"""
Reads Checkmate AI's own printable scoresheets exactly.

Those sheets have an ArUco marker in each corner (DICT_4X4_50, ids 0-3 clockwise from top-left)
and a QR code that describes the layout, e.g.

    CMAI1;P595.3,841.9;K39.0,39.0,556.3,802.9;R30;Y218.0;H17.4;M60;B1,50.0,171.3,121.3;B31,...

P = page size, K = marker centres (left x, top y, right x, bottom y), R = rows per block,
Y = top of the first row, H = row height, M = number of moves, B = per block: first move number,
White box x, Black box x, box width. All in PDF points from the top-left corner (see the backend's
TemplateLayout).

The markers give the exact page position even in a tilted photo; the QR code says where every
move box is. Any other sheet falls back to the general grid detection in reader.py.
"""
from __future__ import annotations

import cv2
import numpy as np

SCALE = 3.0                                   # pixels per PDF point in the straightened page
# Version 1 marker centres and QR position, used to find the QR code before it has been read.
V1_PAGE = (595.3, 841.9)
V1_MARKERS = (39.0, 39.0, 556.3, 802.9)
V1_QR = (471.3, 28.0, 62.0)                   # x, y, size

_detector = cv2.aruco.ArucoDetector(cv2.aruco.getPredefinedDictionary(cv2.aruco.DICT_4X4_50),
                                    cv2.aruco.DetectorParameters())


def marker_centres(img: np.ndarray) -> dict[int, np.ndarray]:
    grey = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
    corners, ids, _ = _detector.detectMarkers(grey)
    if ids is None:
        return {}
    found = {}
    for c, i in zip(corners, ids.ravel()):
        if int(i) in (0, 1, 2, 3):
            found[int(i)] = c.reshape(4, 2).mean(0)
    return found


def page_points(markers: tuple[float, float, float, float]) -> dict[int, tuple[float, float]]:
    left, top, right, bottom = markers
    return {0: (left, top), 1: (right, top), 2: (right, bottom), 3: (left, bottom)}


def warp(img: np.ndarray, found: dict[int, np.ndarray], page: tuple[float, float],
         markers: tuple[float, float, float, float]) -> np.ndarray | None:
    """Straightened page at SCALE px/pt. Four markers: perspective; three: affine (flat sheets)."""
    target = page_points(markers)
    ids = sorted(found)
    src = np.array([found[i] for i in ids], dtype=np.float32)
    dst = np.array([[target[i][0] * SCALE, target[i][1] * SCALE] for i in ids], dtype=np.float32)
    size = (int(page[0] * SCALE), int(page[1] * SCALE))
    if len(ids) == 4:
        return cv2.warpPerspective(img, cv2.getPerspectiveTransform(src, dst), size, borderValue=(255, 255, 255))
    if len(ids) == 3:
        return cv2.warpAffine(img, cv2.getAffineTransform(src, dst), size, borderValue=(255, 255, 255))
    return None


def read_qr(page: np.ndarray) -> str | None:
    x, y, s = V1_QR
    pad = 18
    x0, y0 = int((x - pad) * SCALE), int(max(0, y - pad) * SCALE)
    x1, y1 = int((x + s + pad) * SCALE), int((y + s + pad) * SCALE)
    crop = page[y0:y1, x0:x1]
    qr = cv2.QRCodeDetector()
    for candidate in (crop, cv2.resize(crop, None, fx=1.5, fy=1.5), page):
        text, _, _ = qr.detectAndDecode(candidate)
        if text and text.startswith("CMAI1;"):
            return text
    return None


def parse(payload: str) -> dict:
    """The QR text as numbers. Raises ValueError for anything malformed."""
    parts = payload.split(";")
    if parts[0] != "CMAI1":
        raise ValueError("not a Checkmate AI template")
    out: dict = {"blocks": []}
    for p in parts[1:]:
        key, value = p[0], p[1:]
        nums = [float(v) for v in value.split(",")]
        if key == "P":
            out["page"] = (nums[0], nums[1])
        elif key == "K":
            out["markers"] = tuple(nums[:4])
        elif key == "R":
            out["rows"] = int(nums[0])
        elif key == "Y":
            out["top"] = nums[0]
        elif key == "H":
            out["row_h"] = nums[0]
        elif key == "M":
            out["moves"] = int(nums[0])
        elif key == "B":
            out["blocks"].append({"start": int(nums[0]), "white_x": nums[1], "black_x": nums[2], "w": nums[3]})
    for k in ("page", "markers", "rows", "top", "row_h", "moves"):
        if k not in out:
            raise ValueError(f"QR code is missing {k}")
    if not out["blocks"] or out["rows"] <= 0 or out["rows"] > 200:
        raise ValueError("QR code has no usable move table")
    return out


def locate(img: np.ndarray) -> tuple[np.ndarray, dict] | None:
    """(straightened page, layout) for a Checkmate AI template photo, else None."""
    found = marker_centres(img)
    if len(found) < 3:
        return None
    page = warp(img, found, V1_PAGE, V1_MARKERS)
    if page is None:
        return None
    payload = read_qr(page)
    if payload is None:
        # The QR code may be too small in the original photo: try reading it there too.
        text, _, _ = cv2.QRCodeDetector().detectAndDecode(img)
        payload = text if text and text.startswith("CMAI1;") else None
    if payload is None:
        return None
    try:
        layout = parse(payload)
    except (ValueError, IndexError):
        return None
    if layout["page"] != V1_PAGE or layout["markers"] != V1_MARKERS:
        page = warp(img, found, layout["page"], layout["markers"])
    return page, layout


def cells(layout: dict) -> list[dict]:
    """Every move box in pixels of the straightened page: {number, side, x0, y0, x1, y1}."""
    out = []
    for b in layout["blocks"]:
        for r in range(layout["rows"]):
            number = b["start"] + r
            if number > layout["moves"]:
                break
            y0 = (layout["top"] + r * layout["row_h"]) * SCALE
            y1 = y0 + layout["row_h"] * SCALE
            for side, x in (("white", b["white_x"]), ("black", b["black_x"])):
                out.append({"number": number, "side": side,
                            "x0": int(x * SCALE), "y0": int(y0), "x1": int((x + b["w"]) * SCALE), "y1": int(y1)})
    return out
