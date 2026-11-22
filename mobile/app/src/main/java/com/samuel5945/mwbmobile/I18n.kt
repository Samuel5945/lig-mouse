package com.samuel5945.mwbmobile

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 应用内双语（中文/English）。pref: "system"（跟随系统）/ "zh" / "en"。
 * 所有 UI 文案经 t(中文, English) 取值——读 pref 的地方会订阅变化，切换即时生效。
 */
object I18n {
    var pref by mutableStateOf("system")

    fun isEn(): Boolean = when (pref) {
        "en" -> true
        "zh" -> false
        else -> Locale.getDefault().language != "zh"
    }

    fun t(zh: String, en: String): String = if (isEn()) en else zh
}

/** 双语文案简写。 */
fun t(zh: String, en: String): String = I18n.t(zh, en)
