# Running PantryPal on a Raspberry Pi with a camera

This folder contains everything needed to turn PantryPal into an
always-on smart pantry station: a camera watches for barcodes and adds
items automatically, with no manual typing.

## 1. Choose your camera

- **USB webcam** — simplest, works out of the box with OpenCV. This is the
  default mode.
- **Official Raspberry Pi Camera Module** — needs the `--picamera` flag and
  the `picamera2` library (pre-installed on Raspberry Pi OS Bookworm+).

## 2. Install system dependencies

```bash
sudo apt update
sudo apt install -y python3-pip libzbar0
# Only needed if using the Camera Module and picamera2 isn't already present:
sudo apt install -y python3-picamera2
```

## 3. Install Python dependencies

```bash
cd pantrypal/raspberry-pi
pip install --break-system-packages -r requirements.txt
```

## 4. Run PantryPal (the Java server)

From the project root, on the Pi (requires JDK 26 for aarch64) or on any
machine on the same network:

```bash
mvn clean package
java --enable-preview -jar target/pantrypal.jar 8080
```

Note the IP address of whichever machine runs this (`hostname -I` on the
Pi) — the scanner script needs to reach it.

## 5. Run the scanner

```bash
# USB webcam, server running on the same Pi:
python3 scanner.py --api-url http://localhost:8080

# Pi Camera Module:
python3 scanner.py --api-url http://localhost:8080 --picamera

# Scanner on the Pi, Java server running on another machine on the LAN:
python3 scanner.py --api-url http://192.168.1.42:8080 --picamera
```

Point the camera at a barcode. Within a second or two you should see:

```
✅ Added: Susu UHT  (barcode 0001)
```

...and the item appears live on the dashboard at `http://<server-ip>:8080/`.

By default, re-scanning the *same* barcode within 5 seconds is ignored
(`--debounce`), so holding a product in front of the camera for a moment
doesn't add ten duplicate entries.

## 6. (Optional) Run both automatically on boot

Copy the two service files into systemd and enable them, so the whole
station comes up automatically when the Pi powers on — handy for the
demo video, and for actual daily use:

```bash
sudo cp systemd/pantrypal.service /etc/systemd/system/
sudo cp systemd/pantrypal-scanner.service /etc/systemd/system/

# adjust the paths inside both files if your project isn't in
# /home/pi/pantrypal

sudo systemctl daemon-reload
sudo systemctl enable --now pantrypal.service
sudo systemctl enable --now pantrypal-scanner.service

# check status / logs:
systemctl status pantrypal.service
journalctl -u pantrypal-scanner.service -f
```

## Troubleshooting

| Symptom | Likely cause |
|---|---|
| `could not open camera index 0` | Wrong `--camera` index, or webcam not connected. Try `ls /dev/video*` to see available devices. |
| `ModuleNotFoundError: picamera2` | Install via `apt`, not `pip` -- `sudo apt install python3-picamera2`. |
| Scans decode but nothing shows on dashboard | Check `--api-url` matches where the Java server is actually listening; confirm with `curl http://<ip>:8080/api/pantry`. |
| Barcode not detected at all | Improve lighting, hold the barcode flatter/closer, or increase camera resolution in the script. |
