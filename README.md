# VoiceDesk für Android

Telefon-App für Anlagen mit VoiceDesk: Das Handy klingelt als Nebenstelle, auch gesperrt. Kunden eines Betriebs öffnen mit dessen QR-Code eine Auswahl zum Anrufen und Schreiben. Die App kennt keinen Server, Adresse und Zugang kommen beim Verbinden.

*Phone app for VoiceDesk systems. Your mobile rings as an extension, even when locked. Customers of a business scan its QR code to call or write. The app knows no server; address and access come from the code. English summary of the license: AGPL-3.0-or-later, see below.*

## Selbst bauen

Nötig sind Docker und ein eigener Schlüssel zum Unterschreiben:

```bash
keytool -genkeypair -keystore mein.jks -alias app -keyalg RSA -keysize 4096 -validity 10000
echo 'das Passwort' > mein.pass
bau/bauen.sh mein.jks mein.pass        # → ausgabe/VoiceDesk-<Nummer>.apk
```

Zu jeder veröffentlichten Fassung gehört ein Tag `v<Nummer>`. Android nimmt Updates nur mit demselben Schlüssel an: Wer eine selbst gebaute Fassung installieren will, entfernt vorher die andere.

- `app/` die App, `app/src/debug/` nur für die automatische Prüfung
- `bau/` Baukasten samt allen Schritten bis zur fertigen Datei
- `pruefung/wecken.py` prüft im Emulator, ob die App im Tiefschlaf wach wird
- Bilder-Test: `gradle :app:testDebugUnitTest`

## Lizenz

Copyright © 2026 communing

Dieses Programm ist freie Software: Sie können es unter den Bedingungen der GNU Affero General Public License, wie von der Free Software Foundation veröffentlicht, weitergeben und ändern, entweder gemäß Version 3 der Lizenz oder (nach Ihrer Wahl) jeder späteren Version. Es wird in der Hoffnung verbreitet, dass es nützlich ist, aber **ohne jede Gewährleistung**. Der vollständige Text steht in [LICENSE](LICENSE).

*This program is free software: you can redistribute it and/or modify it under the terms of the GNU Affero General Public License, version 3 or (at your option) any later version. It is distributed WITHOUT ANY WARRANTY. See [LICENSE](LICENSE).*

Der Telefonteil ist das [Linphone SDK](https://github.com/BelledonneCommunications/linphone-sdk/tree/5.5.52), © Belledonne Communications, GNU AGPLv3. Alle weiteren Bausteine stehen mit ihren Lizenzen in [THIRD_PARTY.txt](THIRD_PARTY.txt).

Die Lizenz gilt für den Quelltext. Name und Symbol „VoiceDesk“ gehören nicht dazu: Eigene Fassungen bekommen bitte einen eigenen Namen, ein eigenes Symbol und eine eigene Kennung. Diese App ist kein Angebot von Belledonne Communications und wird von dort nicht unterstützt.

## Beiträge

In dieses Repository gehören keine Schlüssel, Passwörter, Server-Adressen oder Kundendaten.
