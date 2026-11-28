package de.bauphoto.domain

const val SMALL_UPLOAD_LIMIT = 4L * 1024 * 1024
const val CHUNK_SIZE = 10L * 320 * 1024

/** Byte ranges (inclusive) still to upload, starting at [fromOffset]. */
fun uploadChunks(totalBytes: Long, fromOffset: Long = 0, chunkSize: Long = CHUNK_SIZE): List<LongRange> {
    val out = mutableListOf<LongRange>()
    var start = fromOffset
    while (start < totalBytes) {
        val end = minOf(start + chunkSize, totalBytes) - 1
        out += start..end
        start = end + 1
    }
    return out
}
