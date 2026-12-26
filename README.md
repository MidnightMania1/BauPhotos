<p align="center">
  <img src="docs/images/logo.png" alt="BauPhoto Logo" width="128">
</p>

<h1 align="center">BauPhoto</h1>

<p align="center">Fotos und Videos von der Baustelle – automatisch im richtigen OneDrive-Ordner.</p>

<p align="center">
  <a href="https://github.com/MidnightMania1/BauPhotos/releases/latest"><img src="https://img.shields.io/github/v/release/MidnightMania1/BauPhotos?label=Version" alt="Aktuelle Version"></a>
  <img src="https://img.shields.io/badge/Android-8%2B-3DDC84?logo=android&logoColor=white" alt="Android 8+">
  <a href="https://github.com/MidnightMania1/BauPhotos/releases/latest"><img src="https://img.shields.io/github/downloads/MidnightMania1/BauPhotos/total?label=Downloads" alt="Downloads"></a>
</p>

<p align="center"><a href="https://github.com/MidnightMania1/BauPhotos/releases/latest"><b>⬇ Aktuelle Version herunterladen</b></a></p>

---

## Was die App macht

- **Automatisch sortiert:** Du machst ein Foto oder Video – die App erkennt per GPS, auf welcher Baustelle du stehst,
  und legt die Aufnahme in deren Ordner im gemeinsamen OneDrive ab.
- **Neue Baustelle:** Ist in der Nähe noch keine Baustelle bekannt, schlägt die App einen neuen Ordner vor –
  benannt nach der Adresse. Den Namen kannst du vorher ändern.
- **Nachfrage bei Unklarheit:** Liegen mehrere Baustellen nah beieinander, fragt die App, welche gemeint ist.
- **Auch ohne Netz:** Aufnahmen werden auf dem Handy gesammelt und hochgeladen, sobald wieder Internet da ist.
- **Eigener Text im Dateinamen (optional):** z.B. „Bewehrung Decke OG“.
- **Baustellen-Übersicht:** alle Baustellen suchen, sortieren, bearbeiten, Fotos ansehen und Bilder aus der Galerie hochladen.

## Was du brauchst

- Ein Android-Handy (ab Android 8)
- Ein **Microsoft-Konto** (z.B. eine Outlook- oder Hotmail-Adresse – kostenlos)
- Eine **Einladung zum gemeinsamen Baustellen-Ordner** in OneDrive (bekommst du von deinem Ansprechpartner)

## Installieren

1. Öffne auf dem Handy die [Download-Seite](https://github.com/MidnightMania1/BauPhotos/releases/latest) und tippe unter „Assets“ auf die `.apk`-Datei.
2. Android fragt, ob die App aus dieser Quelle installiert werden darf → **Zulassen** (einmalig für den Browser bzw. die Datei-App).
3. **Installieren** antippen.

## Erster Start

1. **Berechtigungen erlauben:** Kamera, Mikrofon (Ton bei Videos) und Standort.
   Beim Standort unbedingt **„Genau“** wählen – mit „Ungefähr“ kann die App Baustellen nicht sicher unterscheiden.
2. Unter **Einstellungen** → **Mit Microsoft anmelden** und den Zugriff auf deine Dateien bestätigen.
3. **Deinen Namen prüfen** – er erscheint als Kürzel im Dateinamen.
4. Den **Baustellen-Hauptordner** in der Liste antippen. Fertig – die App wechselt zur Kamera.

> **Ordner fehlt in der Liste?** Öffne OneDrive im Browser → **Geteilt** → beim Baustellen-Ordner
> **„Zu ‚Meine Dateien‘ hinzufügen“**. Danach in der App **Ordnerliste aktualisieren**.

## Im Alltag

**Aufnahme** – oben zwischen *Foto* und *Video* wählen, dann auf den Auslöser tippen (bei Video nochmal zum Stoppen).
Danach erscheint kurz, in welchem Ordner die Aufnahme gelandet ist.

- **Blitz** (Knopf oben rechts): *Aus → Automatisch → An → Dauerlicht* – Dauerlicht leuchtet wie eine Taschenlampe,
  z.B. für Schächte. Bei Video gibt es nur *Aus* und *Dauerlicht*. Die Einstellung bleibt gespeichert.
- **Zoomen:** mit zwei Fingern auf dem Bild. **Scharfstellen:** auf die gewünschte Stelle tippen.
- Bei **Video** läuft oben die Aufnahmezeit mit (z.B. „● 00:42“).

Je nach Situation fragt die App nach:

| Dialog | Bedeutung |
|---|---|
| **Neue Baustelle anlegen** | Hier ist noch keine Baustelle bekannt. Name prüfen, Radius einstellen, *Anlegen*. |
| **Welche Baustelle?** | Mehrere Baustellen sind in der Nähe – die richtige antippen. |
| **Kein GPS – Baustelle wählen** | Der Standort war nicht verfügbar – Baustelle aus der Liste wählen. |
| **Text zum Dateinamen** | Nur wenn in den Einstellungen eingeschaltet. Leer lassen oder *Ohne Text* geht auch. |

*Später* schließt einen Dialog – die Aufnahme bleibt gespeichert und kann unter *Uploads* zugeordnet werden.

**Uploads** – zeigt alles, was noch nicht hochgeladen ist. Einträge mit *Wartet auf Baustelle* oder *Fehler*
antippen, um sie (neu) zuzuordnen. **Jetzt hochladen** startet den Upload sofort.

**Baustellen** – alle Baustellen-Ordner mit Adresse, Radius und wer sie wann angelegt hat.
- **Suchen:** ein Teil des Namens oder der Adresse reicht (z.B. „haupt“ findet „Hauptstr 12“).
- **Sortieren:** nach Name, Erstelldatum oder zuletzt benutzt.
- **Neue Baustelle:** an deinem aktuellen Standort oder an einer eingegebenen Adresse anlegen.
- **Baustelle antippen:** Fotos und Videos ansehen (zum Vergrößern mit zwei Fingern ziehen),
  *Bearbeiten* (Name, Radius, Standort auf aktuelle Position) und *Bilder hochladen* aus der Galerie.
- **Aktualisieren** (Pfeil oben rechts) holt Baustellen, die Kollegen angelegt haben.

**Einstellungen**
- *Videos nur über WLAN hochladen* – spart mobiles Datenvolumen; Fotos gehen trotzdem sofort raus.
- *Nach jeder Aufnahme Text für den Dateinamen abfragen* – für eine kurze Beschreibung im Dateinamen.

## So sieht die Ablage aus

```
Baustellen/
  Hauptstr 12, München/
    _baustelle.json                         ← Standort der Baustelle – bitte nicht löschen
    2026-11-28_14-03_florian.jpg
    2026-11-28_14-05_florian_Bewehrung Decke OG.jpg
    2026-11-28_14-07_florian.mp4
```

- Dateiname: `Datum_Uhrzeit_Name` und optional dein Text.
- Baustellen-Ordner dürfen in OneDrive umbenannt werden.
- Ordner **ohne** `_baustelle.json` ignoriert die App.

## Häufige Fragen

**Ein Foto ist im falschen Ordner gelandet.**
Einfach in OneDrive in den richtigen Ordner verschieben. Passiert es öfter, war der GPS-Empfang schlecht
(z.B. im Gebäude) – kurz draußen warten, bis der Standort genau ist.

**Unter *Uploads* steht „Bitte in den Einstellungen neu anmelden“.**
Einstellungen → Abmelden → wieder anmelden. Danach *Jetzt hochladen*.

**Unter *Uploads* steht „Keine Schreibrechte“.**
Du hast nur Leserechte auf den Baustellen-Ordner. Bitte deinen Ansprechpartner, dich mit **Bearbeiten erlauben** einzuladen.

**Die Uploads hängen.**
Prüfe die Internetverbindung. Ist *Videos nur über WLAN* an, warten Videos auf ein WLAN.

**Was passiert beim Deinstallieren?**
Noch nicht hochgeladene Aufnahmen gehen verloren. Vorher unter *Uploads* alles hochladen (*Jetzt hochladen*).

## Datenschutz

Welche Daten die App verarbeitet: [PRIVACY.md](PRIVACY.md)

## Änderungen

Was in welcher Version neu ist: [CHANGELOG.md](CHANGELOG.md)

**Update:** Neue Version einfach über die alte installieren – Aufnahmen und Einstellungen bleiben erhalten.

---

<sub>Für Entwickler und Betreuer: [docs/ENTWICKLUNG.md](docs/ENTWICKLUNG.md)</sub>
