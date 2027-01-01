# FAVUNO Player

Nativer IPTV-Player für Android-Smartphones, -Tablets und Fire TV. Dein Fernsehen. Dein Programm.

FAVUNO spielt Live-TV, Filme und Serien aus **eigenen** Quellen ab: Xtream-Codes-Zugang, M3U-Link oder lokale M3U-Datei, mit Programmführer aus XMLTV. Die App enthält keine Sender und keine Zugänge. Ein Demomodus mit erfundenen Beispieldaten funktioniert ohne Internet.

> **Entwicklungsstand.** Name und Logo sind für eine Veröffentlichung noch nicht rechtlich freigegeben.

## Installieren

1. Die neueste Datei aus dem Ordner [`apk`](apk) auf das Gerät laden (Android 8.0 oder neuer), zum Beispiel [FAVUNO-Player-1.0.7.apk](https://github.com/CyberMolch/FAVUNO/raw/main/apk/FAVUNO-Player-1.0.7.apk).
2. Datei öffnen und die Installation aus dieser Quelle einmalig erlauben.

**Aktualisieren:** neue APK einfach über die vorhandene App installieren, nicht vorher deinstallieren. Listen, Favoriten, Einstellungen und Abspielpositionen bleiben erhalten.

Selbst gebaute Debug-APKs haben dieselbe Signatur und lassen sich ebenfalls darüber installieren.

### Bedienung am Smartphone

- Im Vollbild links nach oben oder unten wischen: Helligkeit. Rechts: Lautstärke. Beides gilt danach in der ganzen App, auch bei der Senderliste mit Livebild. Beim Beenden der App kommen die Werte des Geräts zurück. Abschalten lässt sich das unter Einstellungen, Player.
- Bildformat: Das Symbol oben rechts im Vollbild bietet Original, 16:9, 4:3, 21:9, Füllen und Strecken. Die Auswahl bleibt gespeichert.
- Sender in der Senderliste oder im Multi-EPG lange drücken: Sender oder ganze Kategorie ausblenden. Verwalten unter Einstellungen, Sender ausblenden. Dort lassen sich auch Film- und Serienkategorien und alle Treffer einer Suche auf einmal umschalten.
- Mehrere Konten: Einstellungen, Konten und Listen. Jedes Konto hat eigene Favoriten, eigenen Verlauf und eigene ausgeblendete Sender.
- Die Lupe bei Filme und Serien durchsucht zuerst den jeweiligen Bereich. Groß- und Kleinschreibung, Akzente und die Reihenfolge der Wörter spielen keine Rolle.

### Fire TV

Eine APK passt für Handy, Tablet und Fire TV mit Fire OS 7 oder neuer, zum Beispiel Fire TV Stick 4K Max der 1. und 2. Generation. Geräte mit Vega OS (etwa der 4K Select) können keine Android-Apps installieren. Getestet ist die Bedienung im Android-TV-Emulator, nicht auf einem echten Stick.

1. Auf dem Stick die App „Downloader“ installieren und ihr in den Entwickleroptionen die Installation unbekannter Apps erlauben.
2. Im Downloader die Adresse der APK eingeben (Link oben) und installieren.

| Taste im Vollbild | Live-TV | Filme und Serien |
| --- | --- | --- |
| OK | Bedienelemente einblenden | Bedienelemente einblenden |
| Hoch / Runter | nächster / vorheriger Sender | Bedienelemente einblenden |
| Links / Rechts | Bedienelemente einblenden | 10 s zurück / 30 s vor |
| Play/Pause | Pause, falls der Sender es unterstützt, sonst Stopp | Pause |
| Menü | Tonspur und Untertitel | Tonspur und Untertitel |
| Zurück | Bedienelemente ausblenden, dann Vollbild verlassen | ebenso |

In der Senderliste wählt OK einen Sender, ein zweites OK öffnet das Vollbild.

## Bauen

Benötigt werden JDK 17 oder neuer und das Android SDK (Plattform 37.1, Build-Tools 37.0.0). Android Studio installiert beides beim Öffnen des Projekts. Ohne Android Studio den SDK-Pfad in `local.properties` eintragen (`sdk.dir=…`) oder `ANDROID_HOME` setzen.

| Zweck | Linux / macOS | Windows |
| --- | --- | --- |
| Debug-APK | `./gradlew assembleDebug` | `gradlew.bat assembleDebug` |
| Optimierte APK, Entwicklungssignatur | `./gradlew assemblePreview` | `gradlew.bat assemblePreview` |
| Tests | `./gradlew testDebugUnitTest` | `gradlew.bat testDebugUnitTest` |
| Lint | `./gradlew lintDebug` | `gradlew.bat lintDebug` |

APKs liegen danach unter `app/build/outputs/apk/`. Bildschirmfotos aller Ansichten in beiden Ausrichtungen erzeugt `./gradlew testDebugUnitTest -PfavunoScreenshots=/pfad/zum/ordner`.

## Updates ausliefern

1. In `app/build.gradle.kts` `versionCode` um mindestens 1 erhöhen und `versionName` anpassen. Android lehnt kleinere Nummern ab.
2. Wurde eine Entity geändert: `FavunoDatabase.VERSION` erhöhen und eine Migration in `MIGRATIONS` ergänzen. Das neue Schema landet beim Bauen in `app/schemas/` und gehört ins Repository. Der Test `SettingsAndMigrationTest` öffnet jedes frühere Schema mit der aktuellen Version und schlägt fehl, wenn die Migration fehlt.
3. Bauen, testen und die neue APK (`assemblePreview`) unter `apk/` ablegen oder als GitHub-Release anhängen.

`applicationId` (`app.favuno.player`) und Signatur dürfen sich nicht ändern, sonst ist kein Update über die bestehende Installation möglich.

### Signatur

- **Entwicklung (`debug`, `preview`):** signiert mit `signing/favuno-dev.keystore`. Der Schlüssel liegt absichtlich im Repository, damit Builds von jedem Rechner übereinander installierbar sind. Er ist damit **öffentlich**: Jeder könnte eine APK mit derselben Signatur bauen. Installiere deshalb nur APKs aus diesem Repository.
- **Produktion (`release`):** braucht einen eigenen, geheimen Schlüssel. Ohne ihn erzeugt `assembleRelease` bewusst eine unsignierte APK.

Eigenen Schlüssel erzeugen und außerhalb des Projekts sicher aufbewahren (geht er verloren, sind keine Updates mehr möglich):

```
keytool -genkeypair -v -keystore favuno-release.jks -alias favuno -keyalg RSA -keysize 4096 -validity 10000
```

Danach `keystore.properties` im Projektordner anlegen (wird von Git ignoriert):

```
storeFile=/pfad/zu/favuno-release.jks
storePassword=…
keyAlias=favuno
keyPassword=…
```

Alternativ gelten die Umgebungsvariablen `FAVUNO_KEYSTORE_FILE`, `FAVUNO_KEYSTORE_PASSWORD`, `FAVUNO_KEY_ALIAS` und `FAVUNO_KEY_PASSWORD`. Der Wechsel vom Entwicklungs- auf den Produktionsschlüssel erfordert einmalig eine Neuinstallation und damit eine neue Einrichtung. Er sollte deshalb vor der ersten Weitergabe an andere erfolgen.

## Aufbau

Kotlin, Jetpack Compose, ein Modul, schlankes Schichtenmodell.

| Ordner in `app/src/main/java/app/favuno/player` | Inhalt |
| --- | --- |
| `data` | Quellen-Repository, Room, Parser für M3U und XMLTV, Xtream-Client, Verschlüsselung, Einstellungen, Demo |
| `domain` | Kontostatus und Restlaufzeit |
| `playback` | eine gemeinsame Media3-Sitzung für Vorschau und Vollbild |
| `reminders`, `work` | Erinnerungen und Hintergrundaktualisierung |
| `ui` | Navigation, Design und Ansichten |

Versionen sind in `gradle/libs.versions.toml` fest vorgegeben: Gradle 9.9.4, Android Gradle Plugin 9.5.3, Kotlin 2.4.21, Compose BOM 2026.12.00, Media3 1.11.2, Room 2.8.5. `minSdk` 26, `targetSdk` 37.

### Entscheidungen

- **Unverschlüsselte Quellen:** `http` ist auf Netzwerkebene blockiert, bis es für eine Quelle ausdrücklich erlaubt wird. Das gilt auch für Weiterleitungen, Bilder und die Wiedergabe.
- **Zugangsdaten:** mit AES-256-GCM verschlüsselt (Google Tink, Hauptschlüssel im Android Keystore), nie in Protokollen oder Backups. Ohne „Anmeldung merken“ existieren sie nur im Arbeitsspeicher.
- **Aktualisierung:** neue Daten ersetzen alte erst nach vollständigem Import. Schlägt sie fehl, bleibt der letzte Stand.
- **Live-Wiedergabe:** endet, sobald weder Live-TV noch der Player sichtbar ist, damit keine Verbindung beim Anbieter belegt bleibt. Pause gibt es nur, wenn der Stream sie unterstützt.
- **Demo:** Sender und Sendungen sind erfunden. Echte Sendernamen und Logos aus der Designvorlage wurden nicht übernommen.
- **Jugendschutz:** gesperrte Inhalte werden schon in den Datenbankabfragen gefiltert, also auch in Suche, Verlauf und bei Direktaufrufen.

## Lizenzen

Die Lizenztexte der verwendeten Bibliotheken, Schriften und Symbole liegen in `app/src/main/assets/licenses` und sind in der App unter App-Info & Hilfe lesbar. Für den Quellcode von FAVUNO selbst ist noch keine Lizenz festgelegt.
