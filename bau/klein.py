# SPDX-FileCopyrightText: 2026 communing
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Verkleinert die fertige App-Datei: lange Musikstücke von Linphone weg, Programmteil gepackt. klein.py <ein> <aus>, danach neu unterschreiben."""
import sys, zipfile
a, b = zipfile.ZipFile(sys.argv[1]), zipfile.ZipFile(sys.argv[2], "w", zipfile.ZIP_DEFLATED, compresslevel=9)
for i in a.infolist():
    if i.filename.startswith("META-INF/") and i.filename.rsplit(".", 1)[-1] in ("SF", "RSA", "MF") or "/sounds/linphone/rings/" in i.filename or i.filename.endswith("dont_wait_too_long.mkv"): continue
    b.writestr(zipfile.ZipInfo(i.filename), a.read(i), zipfile.ZIP_STORED if i.filename == "resources.arsc" else zipfile.ZIP_DEFLATED)
b.close()
