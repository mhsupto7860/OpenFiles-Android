package com.supto.manager

/**
 * Validates a single file/folder name before it is used as a SAF child name.
 * ZIP entry paths must be split and validated with [safeZipEntrySegments].
 */
internal fun isSafeItemName(name: String): Boolean =
    name.isNotBlank() &&
        name != "." &&
        name != ".." &&
        !name.startsWith(".supto_trash_") &&
        name.none { it == '/' || it == '\\' || it.code < 32 || it.code == 127 }

/**
 * Converts a ZIP entry path into safe path components.
 * Backslashes are normalized to slashes, but absolute paths, drive-prefixed paths,
 * empty interior components, traversal components and reserved Trash names are rejected.
 */
internal fun safeZipEntrySegments(entryName: String): List<String> {
    val normalized = entryName.replace('\\', '/')
    require(normalized.isNotEmpty()) { "Empty ZIP entry name" }
    require(!normalized.startsWith('/')) { "Absolute ZIP paths are not allowed" }
    require(!Regex("^[A-Za-z]:").containsMatchIn(normalized)) { "Drive-prefixed ZIP paths are not allowed" }

    val withoutTrailingSlash = normalized.removeSuffix("/")
    val parts = withoutTrailingSlash.split('/')
    require(parts.isNotEmpty() && parts.none { it.isEmpty() }) { "Malformed ZIP path" }
    require(parts.all(::isSafeItemName)) { "Unsafe ZIP entry name" }
    return parts
}

/**
 * Decodes the internal Trash marker. New markers use a double underscore separator,
 * making original names with underscores or numeric prefixes unambiguous. Older
 * single-separator markers remain readable for compatibility.
 */
internal fun parseTrashOriginalName(storedName: String?): String? {
    val value = storedName?.takeIf { it.startsWith(".supto_trash_") } ?: return null
    val payload = value.removePrefix(".supto_trash_")
    val current = Regex("^\\d+(?:_\\d+)?__(.+)$").matchEntire(payload)
    if (current != null) return current.groupValues[1].takeIf { it.isNotBlank() }

    val firstSeparator = payload.indexOf('_')
    if (firstSeparator <= 0 || payload.substring(0, firstSeparator).toLongOrNull() == null) return null
    val remainder = payload.substring(firstSeparator + 1)
    if (remainder.isBlank()) return null

    val secondSeparator = remainder.indexOf('_')
    val legacyName = if (
        secondSeparator > 0 && remainder.substring(0, secondSeparator).toLongOrNull() != null
    ) remainder.substring(secondSeparator + 1) else remainder
    return legacyName.takeIf { it.isNotBlank() }
}
