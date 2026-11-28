package de.bauphoto.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")

fun mediaFileName(time: LocalDateTime, userTag: String, ext: String): String =
    "${FILE_TIME.format(time)}_$userTag.$ext"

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
