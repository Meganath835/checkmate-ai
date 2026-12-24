"""
Local scoresheet OCR service for the Checkmate AI backend.

    .venv/Scripts/python service.py            # listens on http://127.0.0.1:8090

  GET  /health  -> {"status": "ok", "model": ...}
  POST /read    body: the photo's bytes (JPG/PNG/WEBP)
                -> {"isScoresheet", "white", "black", "event", "date", "result",
                    "rows": [{"number", "white", "black", "whiteUnclear", "blackUnclear"}], "timingsMs", "model", "layout"}
                   422 {"code": "NO_TABLE"} when no move table is found, 415 when the image can't be decoded.

Binds to loopback only. If OCR_SERVICE_TOKEN is set, every request must send it in X-OCR-Token.
Photos are processed in memory and never written to disk.
"""
from __future__ import annotations

import hmac
import json
import logging
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

os.environ.setdefault("PADDLE_PDX_DISABLE_MODEL_SOURCE_CHECK", "True")

import reader  # noqa: E402  (after the environment setting above)

HOST = "127.0.0.1"
PORT = int(os.environ.get("OCR_PORT", "8090"))
TOKEN = os.environ.get("OCR_SERVICE_TOKEN", "")
MAX_BYTES = 12 * 1024 * 1024

log = logging.getLogger("ocr-service")
# PaddleOCR predictors are not thread-safe: one read at a time (each takes a few seconds).
_lock = threading.Lock()


def read_photo(data: bytes) -> dict:
    with _lock:
        result = reader.read_sheet(data, quiet=True)
    rows = [{k: r[k] for k in ("number", "white", "black", "whiteUnclear", "blackUnclear")} for r in result["rows"]]
    return {
        "isScoresheet": bool(rows),
        # Header fields (names, event, date) are not read yet: the player fills them in on the review screen.
        "white": "", "black": "", "event": "", "date": "",
        "result": result["result"],
        "rows": rows,
        "timingsMs": {k: round(v * 1000) for k, v in result["timings"].items()},
        "model": reader.RECOGNITION_MODEL,
        # "template": a Checkmate AI printed sheet read box by box; "grid": any other sheet.
        "layout": result.get("layout", "grid"),
    }


class Handler(BaseHTTPRequestHandler):
    server_version = "CheckmateOCR/1.0"

    def _send(self, status: int, body: dict) -> None:
        raw = json.dumps(body).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def _authorised(self) -> bool:
        if not TOKEN:
            return True
        return hmac.compare_digest(self.headers.get("X-OCR-Token", ""), TOKEN)

    def do_GET(self) -> None:  # noqa: N802
        if not self._authorised():
            return self._send(401, {"code": "UNAUTHORIZED", "message": "Missing or wrong X-OCR-Token"})
        if self.path == "/health":
            return self._send(200, {"status": "ok", "model": reader.RECOGNITION_MODEL})
        self._send(404, {"code": "NOT_FOUND", "message": "Unknown path"})

    def do_POST(self) -> None:  # noqa: N802
        if not self._authorised():
            return self._send(401, {"code": "UNAUTHORIZED", "message": "Missing or wrong X-OCR-Token"})
        if self.path != "/read":
            return self._send(404, {"code": "NOT_FOUND", "message": "Unknown path"})
        length = int(self.headers.get("Content-Length") or 0)
        if length <= 0:
            return self._send(400, {"code": "EMPTY", "message": "Send the photo as the request body"})
        if length > MAX_BYTES:
            return self._send(413, {"code": "TOO_LARGE", "message": "Photo larger than 12 MB"})
        data = self.rfile.read(length)
        started = time.time()
        try:
            body = read_photo(data)
        except reader.ReadError as e:
            status, code = (415, "UNDECODABLE") if "decoded" in str(e) else (422, "NO_TABLE")
            return self._send(status, {"code": code, "message": str(e)})
        except Exception:  # never leak internals to the caller
            log.exception("OCR failed")
            return self._send(500, {"code": "OCR_FAILED", "message": "The OCR service failed to read this photo"})
        log.info("read %d bytes in %.1fs: %d rows", len(data), time.time() - started, len(body["rows"]))
        self._send(200, body)

    def log_message(self, fmt: str, *args) -> None:  # route access logs through logging
        log.debug(fmt, *args)


def warm_up() -> None:
    """Loads the recognition model once, so the first real request is fast."""
    from paddleocr import TextRecognition
    reader._models[reader.RECOGNITION_MODEL] = TextRecognition(
        model_name=reader.RECOGNITION_MODEL, enable_mkldnn=reader.USE_MKLDNN)


def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    t = time.time()
    warm_up()
    log.info("model %s loaded in %.1fs", reader.RECOGNITION_MODEL, time.time() - t)
    server = ThreadingHTTPServer((HOST, PORT), Handler)
    log.info("listening on http://%s:%d%s", HOST, PORT, " (token required)" if TOKEN else "")
    server.serve_forever()


if __name__ == "__main__":
    main()
