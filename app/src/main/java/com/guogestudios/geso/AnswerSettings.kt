package com.guogestudios.geso

import android.content.SharedPreferences

internal enum class AnswerPart(val title: String, val key: String) {
    BANK("题库名称", "show_bank"),
    TAGS("题库标签", "show_tags"),
    SCORE("匹配度", "show_match_score"),
    TYPE("题型", "show_question_type"),
    QUESTION("题干", "show_question"),
    OPTIONS("选项", "show_options"),
    ANSWER("答案", "show_answer")
}

internal enum class AnswerMode(val title: String) {
    FULL("完整"), COMPACT("摘要"), ON_TAP("点击揭晓")
}

internal data class AnswerSettings(
    val order: List<AnswerPart> = AnswerPart.entries,
    val hidden: Set<AnswerPart> = emptySet(),
    val mode: AnswerMode = AnswerMode.FULL,
    val showDuration: Boolean = true,
    val compact: Boolean = false,
    val outlined: Boolean = false,
    val largeText: Boolean = false,
    val highlight: Boolean = true,
    val theme: String = "跟随系统",
    val autoCheck: Boolean = true
) {
    fun move(part: AnswerPart, delta: Int): AnswerSettings {
        val from = order.indexOf(part)
        val to = from + delta
        if (to !in order.indices) return this
        return copy(order = order.toMutableList().apply { removeAt(from); add(to, part) })
    }

    fun save(prefs: SharedPreferences) {
        val editor = prefs.edit()
            .putString("answer_order", order.joinToString(",") { it.name })
            .putString("answer_mode", mode.name)
            .putBoolean("show_duration", showDuration)
            .putBoolean("compact_cards", compact)
            .putBoolean("outlined_cards", outlined)
            .putBoolean("large_text", largeText)
            .putBoolean("highlight_options", highlight)
            .putString("theme", theme)
            .putBoolean("auto_check", autoCheck)
        AnswerPart.entries.forEach { editor.putBoolean(it.key, it !in hidden) }
        editor.apply()
    }

    companion object {
        fun load(prefs: SharedPreferences): AnswerSettings {
            val savedOrder = prefs.getString("answer_order", "").orEmpty().split(',')
            val order = (savedOrder.mapNotNull { name -> AnswerPart.entries.find { it.name == name } }
                + AnswerPart.entries).distinct()
            val legacyMode = if (prefs.getBoolean("expanded_answers", true)) AnswerMode.FULL else AnswerMode.COMPACT
            return AnswerSettings(
                order = order,
                hidden = AnswerPart.entries.filterNot { prefs.getBoolean(it.key, true) }.toSet(),
                mode = AnswerMode.entries.find { it.name == prefs.getString("answer_mode", null) } ?: legacyMode,
                showDuration = prefs.getBoolean("show_duration", true),
                compact = prefs.getBoolean("compact_cards", false),
                outlined = prefs.getBoolean("outlined_cards", false),
                largeText = prefs.getBoolean("large_text", false),
                highlight = prefs.getBoolean("highlight_options", true),
                theme = prefs.getString("theme", "跟随系统") ?: "跟随系统",
                autoCheck = prefs.getBoolean("auto_check", true)
            )
        }
    }
}
