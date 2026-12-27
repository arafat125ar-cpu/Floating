package com.arafat125ar.floating

object Languages {
    data class Lang(val code: String, val name: String)

    const val AUTO = "auto"

    val all: List<Lang> = listOf(
        Lang(AUTO, "Auto (Detect)"),
        Lang("en", "English"),
        Lang("bn", "Bangla"),
        Lang("hi", "Hindi"),
        Lang("ur", "Urdu"),
        Lang("ar", "Arabic"),
        Lang("es", "Spanish"),
        Lang("fr", "French"),
        Lang("de", "German"),
        Lang("zh-CN", "Chinese (Simplified)"),
        Lang("ja", "Japanese"),
        Lang("ko", "Korean"),
        Lang("ru", "Russian"),
        Lang("pt", "Portuguese"),
        Lang("id", "Indonesian"),
        Lang("tr", "Turkish"),
        Lang("vi", "Vietnamese"),
        Lang("th", "Thai"),
        Lang("it", "Italian"),
        Lang("nl", "Dutch"),
        Lang("ms", "Malay"),
        Lang("ta", "Tamil")
    )

    val source: List<Lang> = all
    val target: List<Lang> = all.filter { it.code != AUTO }

    fun name(code: String): String =
        all.firstOrNull { it.code == code }?.name ?: code

    fun normalizeSource(code: String?): String {
        val c = code?.trim().orEmpty()
        return if (all.any { it.code == c }) c else AUTO
    }

    fun normalizeTarget(code: String?): String {
        val c = code?.trim().orEmpty()
        return if (target.any { it.code == c }) c else "bn"
    }

    fun fallbackTargetDifferentFrom(source: String): String {
        return target.firstOrNull { it.code != source }?.code ?: "bn"
    }
}
