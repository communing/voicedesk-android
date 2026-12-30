#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 communing
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Weck-Test im Emulator: Wird die App im Tiefschlaf wach, startet der Dienst, hat sie Netz, und wie lange dauert es?

Spielt den Server: eigener Schlüssel (VAPID, RFC 8292), verschlüsselter Inhalt (RFC 8291), dringend. Kein Firebase-Projekt."""
import base64, json, os, re, statistics, subprocess, sys, time
from urllib.parse import urlsplit

import jwt, requests
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives.serialization import Encoding, PublicFormat

APP = "app.voicedesk.probe"
b64 = lambda raw: base64.urlsafe_b64encode(raw).rstrip(b"=").decode()
raw = lambda text: base64.urlsafe_b64decode(text + "=" * (-len(text) % 4))
point = lambda key: key.public_key().public_bytes(Encoding.X962, PublicFormat.UncompressedPoint)
SERVER = ec.generate_private_key(ec.SECP256R1())


def adb(*args, check=True):
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check, timeout=120).stdout


def seal(plain, p256dh, auth):
    mine, salt = ec.generate_private_key(ec.SECP256R1()), os.urandom(16)
    hkdf = lambda s, k, info, n: HKDF(hashes.SHA256(), n, s, info).derive(k)
    shared = mine.exchange(ec.ECDH(), ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), raw(p256dh)))
    key = hkdf(raw(auth), shared, b"WebPush: info\x00" + raw(p256dh) + point(mine), 32)
    body = AESGCM(hkdf(salt, key, b"Content-Encoding: aes128gcm\x00", 16)).encrypt(hkdf(salt, key, b"Content-Encoding: nonce\x00", 12), plain + b"\x02", None)
    return salt + (4096).to_bytes(4, "big") + b"\x41" + point(mine) + body


def push(url, p256dh, auth, text):
    parts = urlsplit(url)
    token = jwt.encode({"aud": f"{parts.scheme}://{parts.netloc}", "exp": int(time.time()) + 3600, "sub": "https://example.org"}, SERVER, algorithm="ES256")
    return requests.post(url, data=seal(text.encode(), p256dh, auth), timeout=20, headers={
        "Authorization": f"vapid t={token}, k={b64(point(SERVER))}", "Content-Encoding": "aes128gcm", "TTL": "30", "Urgency": "high"})


def wait(pattern, seconds):
    end = time.time() + seconds
    while time.time() < end:
        found = re.search(pattern, adb("logcat", "-d", "-s", "VDAPP:V"))
        if found:
            return found
        time.sleep(.3)
    return None


def main():
    adb("logcat", "-c")
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS", check=False)
    found = None
    for attempt in range(6):                 # frisch gestartete Google-Dienste brauchen etwas
        adb("shell", "am", "start", "-n", f"{APP}/app.voicedesk.phone.WakeTestActivity", "--es", "vapid", b64(point(SERVER)))
        found = wait(r"TEST-ADRESSE (\S+) (\S+) (\S+)", 25)
        if found:
            break
    if not found:
        print(adb("logcat", "-d", "-s", "VDAPP:V", "UP-FCMD:V", "C2mRequests:V", "GCM:V", "AndroidRuntime:E")[-6000:])
        sys.exit("Keine Weck-Adresse bekommen")
    url, key, auth = found.groups()
    print("Weck-Adresse bei", urlsplit(url).netloc)
    results = []
    for state in ("offen", "Bildschirm aus", "Tiefschlaf", "Tiefschlaf und selten benutzt"):
        for turn in range(3):
            if state == "offen":
                adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
            else:
                adb("shell", "input", "keyevent", "KEYCODE_HOME"); adb("shell", "input", "keyevent", "KEYCODE_SLEEP")
                adb("shell", "am", "kill", APP)
            if state.startswith("Tiefschlaf"):
                adb("shell", "dumpsys", "battery", "unplug"); adb("shell", "dumpsys", "deviceidle", "enable")
                print("  ", adb("shell", "dumpsys", "deviceidle", "force-idle").strip())
            if "selten" in state:
                adb("shell", "am", "set-standby-bucket", APP, "restricted" if turn == 2 else "rare")
            time.sleep(3)
            name = f"{len(results)}x"
            offset = time.time() * 1000 - int(adb("shell", "date", "+%s%3N").strip())
            sent = time.time() * 1000
            status = push(url, key, auth, name).status_code
            service = wait(rf"TEST-DIENST {name} (\d+)", 30)
            net = wait(rf"TEST-NETZ {name} (\w+) (\d+)", 10) if service else None
            took = round(int(service.group(1)) + offset - sent) if service else None
            results.append((state, status, took, net and net.group(1)))
            print(f"{state}: Status {status}, wach nach {took} ms, Netz {net and net.group(1)}", flush=True)
            adb("shell", "dumpsys", "deviceidle", "unforce"); adb("shell", "dumpsys", "battery", "reset")
    print(adb("logcat", "-d", "-s", "VDAPP:W", "AndroidRuntime:E")[-3000:])
    good = [r for r in results if r[2] is not None and r[3] == "true"]
    print(json.dumps(results, ensure_ascii=False))
    print(f"{len(good)} von {len(results)} wach mit Netz, im Mittel {statistics.median([r[2] for r in good]) if good else '-'} ms")
    sys.exit(0 if len(good) == len(results) else 1)


main()
