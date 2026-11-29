package de.bauphoto.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm")
const val MAX_NOTE_LENGTH = 60

/** `2026-11-28_14-03_florian[_note].jpg`; same-minute duplicates get " 1" from OneDrive's rename. */
fun mediaFileName(time: LocalDateTime, userTag: String, ext: String, note: String? = null): String =
    addNote("${FILE_TIME.format(time)}_$userTag.$ext", note)

/** Inserts `_<sanitized note>` before the extension; blank notes leave the name unchanged. */
fun addNote(fileName: String, note: String?): String {
    val n = note?.let { sanitizeFileNote(it) }.orEmpty()
    if (n.isEmpty()) return fileName
    val dot = fileName.lastIndexOf('.')
    return if (dot < 0) "${fileName}_$n" else "${fileName.substring(0, dot)}_$n${fileName.substring(dot)}"
}

/** User text for a file name: `/` → `-`, drops `" * : < > ? \ |` and control chars, single spaces, no trailing dots, max 60 chars. */
fun sanitizeFileNote(raw: String): String =
    raw.replace('/', '-')
        .replace(Regex("""["*:<>?\\|\p{Cntrl}]"""), " ")
        .replace(Regex("""\s+"""), " ")
        .trim()
        .take(MAX_NOTE_LENGTH)
        .trimEnd('.', ' ')
        .trim()

fun userTag(displayName: String): String {
    val t = displayName.trim().lowercase(Locale.ROOT)
        .replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
        .replace(Regex("""\s+"""), "-")
        .replace(Regex("[^a-z0-9-]"), "")
        .trim('-')
    return t.ifEmpty { "user" }
}

/** Makes a name safe for OneDrive: `/` → `-`, drops `" * : < > ? \ |`, trims spaces and trailing dots. */
fun sanitizeFolderName(raw: String): String {
    val cleaned = raw.replace('/', '-')
        .replace(Regex("""["*:<>?\\|]"""), "")
        .trim()
        .trimEnd('.', ' ')
        .trim()
    return cleaned.ifEmpty { "Baustelle" }
}

fun fallbackSiteName(date: LocalDate, p: GeoPoint): String =
    String.format(Locale.ROOT, "Baustelle %s %.5f,%.5f", date.toString(), p.lat, p.lon)
