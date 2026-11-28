# BauPhoto – Android-App: Fotos/Videos automatisch nach Baustelle in OneDrive ablegen

## Context
Ein kleines Team soll auf Baustellen Fotos und Videos aufnehmen, ohne manuell zu sortieren. Die App ordnet jede Aufnahme per GPS dem Ordner der nächstgelegenen Baustelle in einem **geteilten privaten OneDrive-Ordner** zu. Keine Baustelle in der Nähe → neuer Ordner (benannt nach Adresse). Mehrere Kandidaten → App fragt nach. Auf Baustellen ist oft kein Netz → alles muss offline funktionieren und später hochladen.

Projektordner `c:\Users\flori\OneDrive\Desktop\BauPhoto` ist leer – Neubau.

## Entscheidungen (mit Nutzer abgestimmt)
- Plattform: **nur Android** → native **Kotlin + Jetpack Compose** (meine Wahl)
- Cloud: **privates OneDrive, geteilter Ordner** → Microsoft Graph API, Login via **MSAL** (persönliche Microsoft-Konten)
- Nutzer: kleines Team, gemeinsame Ablage
- Zuordnung: **`_baustelle.json` in jedem Baustellen-Ordner** (kein eigener Server)
- Neuer Ordnername: **Adresse aus GPS** (Reverse Geocoding), vor Anlegen umbenennbar
- Radius: **pro Baustelle einstellbar**, Standard 150 m
- **Offline-fähig**: lokale Warteschlange, Upload sobald Netz

## Approaches (betrachtet)
1. **Infodatei pro Ordner** ✅ gewählt – kein Server, Daten sichtbar in OneDrive, keine Schreibkonflikte zwischen Kollegen.
2. SharePoint-Liste – braucht M365 Business, entfällt.
3. Eigener Server – zu viel Betrieb für kleines Team.

## Datenmodell
Cloud-Struktur:
```
<Geteilter Root-Ordner>/
  Hauptstr 12, München/
    _baustelle.json   {"id","name","lat","lon","radiusM":150,"address","createdBy","createdAt"}
    2026-11-28_14-03-22_florian.jpg
    2026-11-28_14-05-10_florian.mp4
```
Lokal (Room-DB):
- `Site` (Cache aller Baustellen + `pendingCreate`-Flag für offline angelegte)
- `MediaItem` (lokaler Pfad, lat/lon, Genauigkeit, Zeit, `siteId`, Status: WAITING_FOR_SITE / QUEUED / UPLOADING / DONE / FAILED)

## Ablauf
1. **Aufnahme** (CameraX, Foto + Video) → Standort-Fix zum Zeitpunkt der Aufnahme (FusedLocationProvider). Genauigkeit > 50 m → Hinweis.
2. **Zuordnung** (`SiteMatcher`, rein lokal gegen Cache): alle Sites mit `distance ≤ radiusM` (`Location.distanceBetween`)
   - 1 Treffer → automatisch
   - 0 Treffer → Dialog „Neue Baustelle anlegen“: Name vorbelegt mit Adresse (Android `Geocoder`; offline Fallback „Baustelle <Datum> <lat,lon>“), Radius einstellbar → `Site` mit `pendingCreate`
   - ≥2 Treffer → Auswahl-Dialog (nach Entfernung sortiert, + „Neue Baustelle“)
3. **Upload** (WorkManager, Constraint: Netzwerk; optional „nur WLAN“ für Videos):
   - pending Sites zuerst: Ordner anlegen + `_baustelle.json` schreiben
   - Medien: < 4 MB simple PUT, sonst **Upload-Session** (Chunks à 320 KiB-Vielfache, fortsetzbar) – wichtig für Videos
   - `conflictBehavior=rename`
4. **Sync** der Baustellenliste: beim App-Start + Pull-to-refresh: Kinder des Root-Ordners lesen, je `_baustelle.json` laden → Cache aktualisieren.

## Einrichtung / Geteilter Ordner
- Azure App-Registrierung (Nutzer muss einmalig machen, Anleitung im README): „Personal Microsoft accounts“, Redirect-URI für Android, Scopes `Files.ReadWrite.All offline_access`.
- Ersteinrichtung in der App: Root-Ordner wählen – eigener Ordner (Besitzer) oder Eintrag aus „Mit mir geteilt“ bzw. als Verknüpfung in „Meine Dateien“ (`remoteItem` → `driveId` + `itemId` speichern). Alle Graph-Aufrufe laufen dann über `/drives/{driveId}/items/{itemId}`.

## Projektstruktur (geplant)
```
app/src/main/java/.../bauphoto/
  auth/AuthManager.kt          MSAL Login/Token
  graph/GraphClient.kt         Ordner listen/anlegen, JSON lesen/schreiben, Upload (simple + session)
  data/AppDatabase.kt, Site.kt, MediaItem.kt, Dao's
  location/LocationProvider.kt, Geocoding.kt
  domain/SiteMatcher.kt        reine Logik, unit-getestet
  sync/SiteSyncWorker.kt, UploadWorker.kt
  ui/ CameraScreen, SiteChoiceDialog, NewSiteDialog, QueueScreen, SettingsScreen (Root-Ordner, Name, nur-WLAN)
```
Design-Doc wird zu Beginn der Umsetzung unter `docs/superpowers/specs/2026-11-28-bauphoto-design.md` abgelegt; danach Implementierungsplan (writing-plans).

## Meine Calls (bitte prüfen)
- Dateiname: `JJJJ-MM-TT_HH-MM-SS_<Nutzerkürzel>.<ext>`
- Standard-Radius 150 m; Überlappung zweier Baustellen wird beim Anlegen nur angezeigt, nicht verhindert
- Fotos verlassen die App nicht in die Galerie (nur App-Speicher, nach erfolgreichem Upload optional löschen)
- Kein Login-freier Modus; jeder im Team braucht ein Microsoft-Konto mit Schreibzugriff auf den geteilten Ordner

## Verification
- Unit-Tests: `SiteMatcher` (0/1/n Treffer, Radiusgrenzen), Dateinamen, Chunk-Berechnung → `./gradlew test`
- Instrumentiert/manuell auf Gerät oder Emulator (Fake-GPS via Emulator-Location):
  1. Foto an neuem Ort → Dialog mit Adresse → Ordner + `_baustelle.json` erscheinen in OneDrive
  2. Zweites Foto am selben Ort → automatisch in diesen Ordner
  3. Ort zwischen zwei überlappenden Baustellen → Auswahl-Dialog
  4. Flugmodus: Foto + Video aufnehmen, neue Baustelle anlegen → Warteschlange; Netz an → alles hochgeladen
  5. Video > 50 MB → Upload über Session, Abbruch/Neustart setzt fort
  6. Zweites Konto (Teammitglied) sieht nach Sync die neue Baustelle
