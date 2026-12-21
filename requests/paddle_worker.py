"""Local OCR worker. Original page images never leave this process/computer."""
import argparse
import hashlib
import json
import statistics
import time
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

CONFIG = {
    "ocr_version": "PP-OCRv5",
    "text_detection_model_name": "PP-OCRv5_mobile_det",
    "text_recognition_model_name": "cyrillic_PP-OCRv5_mobile_rec",
    "use_doc_orientation_classify": False,
    "use_doc_unwarping": False,
    "use_textline_orientation": False,
    "device": "cpu",
    "enable_mkldnn": False,
    "cpu_threads": 4,
    "text_rec_score_thresh": 0.0,
}


def reading_rows(lines):
    """Join fragments on the same baseline using their original page coordinates."""
    fragments = []
    for line in lines:
        if not line["text"].strip():
            continue
        xs, ys = zip(*line["polygon"])
        fragments.append((min(xs), (min(ys) + max(ys)) / 2, max(ys) - min(ys), line["text"]))
    if not fragments:
        return ""
    tolerance = max(2, statistics.median(item[2] for item in fragments) * 0.45)
    rows = []
    for fragment in sorted(fragments, key=lambda item: (item[1], item[0])):
        if not rows or abs(fragment[1] - statistics.mean(item[1] for item in rows[-1])) > tolerance:
            rows.append([])
        rows[-1].append(fragment)
    return "\n".join(" ".join(item[3] for item in sorted(row)) for row in rows) + "\n"


def main():
    import cv2
    import numpy as np
    from paddleocr import PaddleOCR

    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8091)
    parser.add_argument("--cache", type=Path, required=True)
    parser.add_argument("--recognition-model", default=CONFIG["text_recognition_model_name"])
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    CONFIG["text_recognition_model_name"] = args.recognition_model
    model = PaddleOCR(**CONFIG)
    config_hash = hashlib.sha256(("reading-rows-1" + json.dumps(CONFIG, sort_keys=True)).encode()).hexdigest()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass  # No document content or request paths in technical logs.

        def respond(self, status, body):
            payload = json.dumps(body, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

        def do_GET(self):
            if self.path == "/health":
                self.respond(200, {"status": "UP", "engine": "paddleocr", "config": CONFIG})
            else:
                self.respond(404, {"error": "Unknown path"})

        def do_POST(self):
            if self.path != "/recognize" or self.headers.get("Content-Type") != "image/png":
                self.respond(400, {"error": "Expected PNG at /recognize"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= 30_000_000:
                    self.respond(413, {"error": "Image too large or empty"})
                    return
                data = self.rfile.read(length)
                key = hashlib.sha256(config_hash.encode() + data).hexdigest()
                cache_file = args.cache / f"{key}.json"
                if cache_file.exists():
                    self.respond(200, json.loads(cache_file.read_text(encoding="utf-8")))
                    return
                image = cv2.imdecode(np.frombuffer(data, dtype=np.uint8), cv2.IMREAD_COLOR)
                if image is None or image.shape[0] * image.shape[1] > 25_000_000:
                    self.respond(400, {"error": "Invalid image or over 25 megapixels"})
                    return
                started = time.monotonic()
                result = next(iter(model.predict(image)))
                lines = [{"text": text, "confidence": float(score), "polygon": polygon.tolist()}
                         for text, score, polygon in zip(result["rec_texts"], result["rec_scores"], result["rec_polys"])]
                # Coordinates remain available; row grouping does not infer participants.
                body = {"engine": "paddleocr", "paddleocr_version": "3.8.0", "config": CONFIG,
                        "text": reading_rows(lines), "lines": lines, "reading_order": "reading-rows-1",
                        "seconds": round(time.monotonic() - started, 3)}
                cache_file.write_text(json.dumps(body, ensure_ascii=False), encoding="utf-8")
                self.respond(200, body)
            except (ValueError, KeyError, OSError, RuntimeError) as error:
                print(f"OCR failed: {type(error).__name__}", flush=True)
                self.respond(500, {"error": type(error).__name__})

    server = HTTPServer(("127.0.0.1", args.port), Handler)
    server.timeout = 120
    print(f"PaddleOCR ready on 127.0.0.1:{args.port}; local CPU; Russian+English", flush=True)
    server.serve_forever()


if __name__ == "__main__":
    main()
