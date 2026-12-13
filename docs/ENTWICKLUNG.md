# BauPhoto – Entwicklung & Betreuung

Android-App für Baustellen-Fotos und -Videos. Jede Aufnahme wird per GPS automatisch dem Ordner der
nächstgelegenen Baustelle in einem gemeinsamen OneDrive-Ordner zugeordnet:

- **eine Baustelle in Reichweite** → automatisch dort ablegen
- **keine** → neuen Ordner anlegen (Name = Adresse, vorher änderbar)
- **mehrere** → die App fragt nach

Ohne Netz wird alles lokal gespeichert und später hochgeladen.

## Wie die Ablage aussieht

```
<Gemeinsamer Hauptordner>/
  Hauptstr 12, München/
    _baustelle.json        ← Standort + Radius dieser Baustelle (nicht löschen)
    2026-11-28_14-03-22_florian.jpg
    2026-11-28_14-05-10_florian.mp4
```

Ordner dürfen in OneDrive umbenannt werden. Den Radius einer Baustelle kannst du ändern, indem du
`radiusM` in ihrer `_baustelle.json` anpasst. Ordner ohne `_baustelle.json` ignoriert die App.

## Einmalige Einrichtung

### 1. App bei Microsoft registrieren (Azure-Portal)

1. <https://portal.azure.com> → **App-Registrierungen** → **Neue Registrierung**
2. Name: `BauPhoto`. Unterstützte Kontotypen: **Nur persönliche Microsoft-Konten**.
3. Nach dem Anlegen die **Anwendungs-ID (Client-ID)** kopieren.
4. **Authentifizierung** → **Plattform hinzufügen** → **Android**
   - Paketname: `de.bauphoto`
   - Signaturhash: wird so erzeugt (Debug-Schlüssel, Passwort `android`):
     ```
     keytool -exportcert -alias androiddebugkey -keystore %USERPROFILE%\.android\debug.keystore | openssl sha1 -binary | openssl base64
     ```
   - Das Portal zeigt danach eine **Umleitungs-URI** `msauth://de.bauphoto/<hash>` an.
   - Für die Release-Version eine **zweite** Android-Plattform mit dem Hash des Release-Schlüssels anlegen
     (siehe „Release-APK für das Team“).
5. **API-Berechtigungen** → **Berechtigung hinzufügen** → Microsoft Graph → Delegiert → `Files.ReadWrite.All`.
   (`User.Read` wird nicht gebraucht und kann entfernt werden.) **Kein Client-Secret anlegen** – die App braucht keins.

### 2. Werte in die App eintragen

Pro Build-Typ gibt es eine eigene Konfiguration, weil Debug- und Release-Version mit verschiedenen Schlüsseln signiert sind:

- `app/src/debug/res/raw/auth_config.json` und `app/src/release/res/raw/auth_config.json`
  - `client_id` → deine Client-ID
  - `redirect_uri` → die Umleitungs-URI aus dem Portal (**URL-kodiert**, also `+` → `%2B`, `/` → `%2F`, `=` → `%3D`)
- `app/build.gradle.kts` → `manifestPlaceholders["msalRedirectPath"]` je Build-Typ: `"/<hash>"`
  (**nicht** kodiert, genau wie `keytool` ihn ausgibt).

### 3. Gemeinsamen Ordner anlegen und teilen

1. Eine Person legt im eigenen OneDrive einen Ordner an, z.B. `Baustellen`.
2. Freigeben → Personen einladen → **Bearbeiten erlauben**.
3. Kollegen öffnen die Einladung. Empfohlen: in OneDrive (Web) bei „Geteilt“ den Ordner
   **„Zu ‚Meine Dateien‘ hinzufügen“** – dann erscheint er in der App sicher in der Ordnerliste.

### 4. In der App

**Einstellungen** → *Mit Microsoft anmelden* → Name prüfen → Hauptordner antippen. Fertig.

## Bauen

Voraussetzungen: Android Studio (bringt das nötige JDK mit), Android SDK 37.

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew assembleDebug        # APK
./gradlew testDebugUnitTest    # Unit-Tests
```

Weil das Projekt in OneDrive liegt, landen Build-Ausgaben unter `%LOCALAPPDATA%\BauPhotoBuild\`
(OneDrive sperrt sonst Dateien im `build`-Ordner). Die APK liegt dort unter
`app\outputs\apk\debug\app-debug.apk`.

## Release-APK für das Team

Die Release-Version ist mit einem eigenen Schlüssel signiert und mit R8 verkleinert.

- Schlüssel: `release.jks`, Passwörter in `keystore.properties` – beide **nicht in Git**.
  **Sicher aufbewahren** (z.B. Passwort-Manager + Kopie auf USB-Stick). Ohne diesen Schlüssel kann keine
  Update-Version mehr gebaut werden, die sich über die installierte App installieren lässt.
- Hash des Release-Schlüssels (für Azure, zweite Android-Plattform): `ogqzPXzFe5otD5QpWe6CtioKCag=`
- Bauen: `./gradlew assembleRelease` → `%LOCALAPPDATA%\BauPhotoBuild\app\outputs\apk\release\app-release.apk`
- Verteilen: APK per Link oder USB weitergeben; auf dem Handy „Installation aus unbekannten Quellen“ für die
  Datei-App erlauben. Für Updates `versionCode` in `app/build.gradle.kts` erhöhen.
- Neue Version veröffentlichen: `versionCode`/`versionName` erhöhen, `CHANGELOG.md` ergänzen, auf `main` mergen,
  dann `gh release create vX.Y BauPhoto-X.Y.apk --title "BauPhoto X.Y" --notes-file <Abschnitt aus CHANGELOG>`.
- Teammitglieder brauchen **kein Azure-Konto** – nur ein Microsoft-Konto und Zugriff auf den geteilten Ordner.

Datenschutzhinweise fürs Team: [PRIVACY.md](../PRIVACY.md)
