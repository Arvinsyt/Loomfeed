package com.arvinsyt.loomfeed.core.model

import java.util.Locale

data class Folder(
    val id: Long = 0L,
    val name: String,
    val createdAtEpochMillis: Long,
) {
    val normalizedName: String
        get() = normalizeName(name)

    companion object {
        fun normalizeName(rawName: String): String =
            rawName.trim().lowercase(Locale.ROOT)
    }
}
