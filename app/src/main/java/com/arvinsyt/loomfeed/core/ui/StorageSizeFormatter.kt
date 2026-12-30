package com.arvinsyt.loomfeed.core.ui

import java.util.Locale

fun formatStorageSizeBytes(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    if (safeBytes < 1_024L) {
        return "$safeBytes B"
    }
    val kib = safeBytes / 1_024.0
    if (kib < 1_024.0) {
        return String.format(Locale.US, "%.1f KB", kib)
    }
    val mib = kib / 1_024.0
    if (mib < 1_024.0) {
        return String.format(Locale.US, "%.1f MB", mib)
    }
    val gib = mib / 1_024.0
    return String.format(Locale.US, "%.2f GB", gib)
}
