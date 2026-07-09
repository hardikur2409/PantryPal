#!/usr/bin/env python3
"""
PantryPal barcode scanner companion script.

Runs on a Raspberry Pi (or any machine) with a camera attached. Continuously
watches the camera feed for barcodes and POSTs each new scan to the
PantryPal dashboard's REST API (POST /api/pantry), which handles the actual
product lookup (Open Food Facts) and expiry tracking on the Java side.

Two camera backends are supported:
  - USB webcam via OpenCV (default) -- works on a Pi, a laptop, anywhere.
  - Official Raspberry Pi Camera Module via picamera2 (--picamera flag).

Usage:
    python3 scanner.py --api-url http://localhost:8080
    python3 scanner.py --api-url http://192.168.1.42:8080 --picamera
"""
import argparse
import sys
import time

import requests
from pyzbar import pyzbar


def decode_and_report(frame, last_seen, debounce_seconds, api_url, quantity):
    """Decode any barcodes in `frame`, POSTing new ones (respecting debounce)."""
    barcodes = pyzbar.decode(frame)
    now = time.time()

    for barcode in barcodes:
        code = barcode.data.decode("utf-8")
        last = last_seen.get(code, 0)
        if now - last < debounce_seconds:
            continue  # same item scanned again too soon -- ignore
        last_seen[code] = now
        add_item(api_url, code, quantity)


def add_item(api_url, barcode, quantity):
    payload = {"barcode": barcode, "quantity": str(quantity)}
    try:
        resp = requests.post(f"{api_url}/api/pantry", json=payload, timeout=5)
        if resp.status_code == 201:
            item = resp.json()
            print(f"✅ Added: {item.get('name', barcode)}  (barcode {barcode})")
        else:
            print(f"⚠️  {barcode}: server responded {resp.status_code} - {resp.text}")
    except requests.RequestException as e:
        print(f"⚠️  {barcode}: could not reach PantryPal server ({e})")


def run_with_opencv(api_url, camera_index, debounce_seconds, quantity):
    import cv2

    cap = cv2.VideoCapture(camera_index)
    if not cap.isOpened():
        print(f"ERROR: could not open camera index {camera_index}", file=sys.stderr)
        sys.exit(1)

    last_seen = {}
    print(f"Scanning with USB webcam (index {camera_index})... POSTing to {api_url}")
    print("Press Ctrl+C to stop.")
    try:
        while True:
            ok, frame = cap.read()
            if not ok:
                time.sleep(0.1)
                continue
            decode_and_report(frame, last_seen, debounce_seconds, api_url, quantity)
            time.sleep(0.05)  # keep CPU usage reasonable on a Pi
    except KeyboardInterrupt:
        print("\nStopped.")
    finally:
        cap.release()


def run_with_picamera(api_url, debounce_seconds, quantity):
    from picamera2 import Picamera2

    picam2 = Picamera2()
    config = picam2.create_preview_configuration(main={"format": "RGB888", "size": (640, 480)})
    picam2.configure(config)
    picam2.start()
    time.sleep(1)  # let auto-exposure settle

    last_seen = {}
    print(f"Scanning with Raspberry Pi Camera Module... POSTing to {api_url}")
    print("Press Ctrl+C to stop.")
    try:
        while True:
            frame = picam2.capture_array()
            decode_and_report(frame, last_seen, debounce_seconds, api_url, quantity)
            time.sleep(0.05)
    except KeyboardInterrupt:
        print("\nStopped.")
    finally:
        picam2.stop()


def main():
    parser = argparse.ArgumentParser(description="PantryPal barcode scanner")
    parser.add_argument("--api-url", default="http://localhost:8080",
                         help="Base URL of the PantryPal server (e.g. http://192.168.1.42:8080)")
    parser.add_argument("--camera", type=int, default=0,
                         help="OpenCV camera index for USB webcams (default 0)")
    parser.add_argument("--picamera", action="store_true",
                         help="Use the official Raspberry Pi Camera Module via picamera2 instead of OpenCV")
    parser.add_argument("--debounce", type=float, default=5.0,
                         help="Seconds to wait before re-adding the same barcode (default 5)")
    parser.add_argument("--quantity", type=int, default=1,
                         help="Quantity to add per scan (default 1)")
    args = parser.parse_args()

    if args.picamera:
        run_with_picamera(args.api_url, args.debounce, args.quantity)
    else:
        run_with_opencv(args.api_url, args.camera, args.debounce, args.quantity)


if __name__ == "__main__":
    main()
