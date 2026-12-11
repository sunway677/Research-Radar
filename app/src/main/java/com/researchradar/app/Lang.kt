package com.researchradar.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

enum class Language(val code: String) {
    SYSTEM("system"), ZH("zh"), EN("en");

    companion object {
        fun of(code: String) = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

/** The interface language. Held in Compose state so every screen redraws when it changes. */
object Lang {
    var choice by mutableStateOf(Language.SYSTEM)

    val isChinese: Boolean
        get() = when (choice) {
            Language.ZH -> true
            Language.EN -> false
            Language.SYSTEM -> Locale.getDefault().language == "zh"
        }
}

/** Picks the Chinese or English text for the current interface language. */
fun tr(zh: String, en: String): String = if (Lang.isChinese) zh else en
