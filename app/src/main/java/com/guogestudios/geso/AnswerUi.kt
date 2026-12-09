package com.guogestudios.geso

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SearchDuration(ms: Double) {
    Text("本次搜索 ${"%.2f".format(ms)} ms", Modifier.padding(vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium)
}

@Composable
internal fun AnswerCard(hit: SearchHit, settings: AnswerSettings) {
    val visible = settings.order.filterNot { it in settings.hidden }.filter {
        when (it) {
            AnswerPart.TAGS -> hit.tags.isNotEmpty()
            AnswerPart.OPTIONS -> hit.question.options.isNotEmpty()
            else -> true
        }
    }
    if (visible.isEmpty()) return
    var revealed by rememberSaveable(hit.question, hit.bankName) { mutableStateOf(false) }
    val content: @Composable ColumnScope.() -> Unit = {
        SelectionContainer {
            Column(
                Modifier.padding(if (settings.compact) 10.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (settings.compact) 4.dp else 8.dp)
            ) {
                val typography = MaterialTheme.typography
                val body = if (settings.largeText) typography.titleMedium else typography.bodyLarge
                val conceal = settings.mode == AnswerMode.ON_TAP && !revealed && AnswerPart.ANSWER in visible
                val correct = hit.question.answer.trim().split(Regex("[,，、;；\\s]+"))
                    .map { it.substringBefore('.').uppercase() }.toSet()
                visible.forEach { part ->
                    when (part) {
                        AnswerPart.BANK -> Text(hit.bankName, style = typography.labelMedium)
                        AnswerPart.TAGS -> Text(hit.tags.joinToString(" · "), style = typography.labelMedium)
                        AnswerPart.SCORE -> Text(if (hit.score == 100) "完全匹配" else "匹配度 ${hit.score}%",
                            color = MaterialTheme.colorScheme.primary, style = typography.labelMedium)
                        AnswerPart.TYPE -> Text(questionTypeName(hit.question.questionType), style = typography.labelMedium)
                        AnswerPart.QUESTION -> Text(hit.question.question, style = if (settings.largeText) typography.titleLarge else typography.titleMedium)
                        AnswerPart.OPTIONS -> hit.question.options.forEachIndexed { index, option ->
                            val label = Regex("""^\s*(?:([A-Z])\s*[.)、．:]|\(([A-Z])\))""", RegexOption.IGNORE_CASE)
                                .find(option)?.groupValues?.let { it[1].ifEmpty { it[2] }.uppercase() }
                            val key = label ?: ('A' + index).toString()
                            val marked = settings.highlight && !conceal && AnswerPart.ANSWER in visible && key in correct
                            Text(if (label == null) "$key. $option" else option,
                                color = if (marked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                style = body)
                        }
                        AnswerPart.ANSWER -> if (conceal) {
                            TextButton(onClick = { revealed = true }) { Text("显示答案") }
                        } else {
                            val answer = hit.question.answer
                            if (settings.mode == AnswerMode.COMPACT && answer.length > 100 && !revealed) {
                                Text(answer.take(100) + "…", style = body)
                                TextButton(onClick = { revealed = true }) { Text("展开完整答案") }
                            } else {
                                Text("答案  $answer", color = MaterialTheme.colorScheme.primary, style = body)
                            }
                        }
                    }
                }
            }
        }
    }
    if (settings.outlined) OutlinedCard(Modifier.fillMaxWidth(), content = content)
    else Card(Modifier.fillMaxWidth(), content = content)
}

@Composable
internal fun SettingsScreen(settings: AnswerSettings, update: (AnswerSettings) -> Unit, modifier: Modifier) {
    val browser = LocalUriHandler.current
    var check by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    LaunchedEffect(check, settings.autoCheck) {
        if (check == 0 && !settings.autoCheck) return@LaunchedEffect
        checking = true
        try {
            status = withContext(Dispatchers.IO) { checkRelease(BuildConfig.VERSION_NAME) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            status = "无法检查更新，请稍后重试"
        } finally {
            checking = false
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("外观", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("跟随系统", "浅色", "深色").forEach { theme ->
                FilterChip(settings.theme == theme, { update(settings.copy(theme = theme)) }, { Text(theme) })
            }
        }
        HorizontalDivider()
        Text("答案布局", style = MaterialTheme.typography.titleLarge)
        Text("实时预览", style = MaterialTheme.typography.titleMedium)
        if (settings.showDuration) SearchDuration(2.35)
        key(settings.mode) {
            AnswerCard(
                SearchHit(Question("以下哪些是质数？", "A,C", listOf("A. 2", "B. 4", "C. 5")), "数学题库", 98,
                    listOf("数学", "复习")),
                settings
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AnswerMode.entries.forEach { mode ->
                FilterChip(settings.mode == mode, { update(settings.copy(mode = mode)) }, { Text(mode.title) })
            }
        }
        SettingSwitch("紧凑间距", settings.compact) { update(settings.copy(compact = it)) }
        SettingSwitch("描边卡片", settings.outlined) { update(settings.copy(outlined = it)) }
        SettingSwitch("大号文字", settings.largeText) { update(settings.copy(largeText = it)) }
        SettingSwitch("高亮正确选项", settings.highlight) { update(settings.copy(highlight = it)) }
        SettingSwitch("显示搜索耗时", settings.showDuration) { update(settings.copy(showDuration = it)) }
        settings.order.forEachIndexed { index, part ->
            ListItem(
                headlineContent = { Text(part.title) },
                trailingContent = {
                    Row {
                        TextButton(onClick = { update(settings.move(part, -1)) }, enabled = index > 0) { Text("上移") }
                        TextButton(onClick = { update(settings.move(part, 1)) }, enabled = index < settings.order.lastIndex) { Text("下移") }
                        Switch(part !in settings.hidden, { show ->
                            update(settings.copy(hidden = if (show) settings.hidden - part else settings.hidden + part))
                        }, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            )
        }
        TextButton(onClick = { update(AnswerSettings(theme = settings.theme, autoCheck = settings.autoCheck)) }) {
            Text("恢复默认答案布局")
        }
        HorizontalDivider()
        Text("关于鸽搜", style = MaterialTheme.typography.titleLarge)
        Text("GeSo ${BuildConfig.VERSION_NAME} · © 2026 Guoge Studios")
        SettingSwitch("打开设置时自动检查版本", settings.autoCheck) { update(settings.copy(autoCheck = it)) }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !checking, onClick = { check++ }) { Text("检查更新") }
            TextButton(onClick = {
                try { browser.openUri(RELEASES_URL) } catch (_: IllegalArgumentException) { status = "未找到可用浏览器" }
            }) { Text("前往 Releases 下载") }
        }
    }
}

@Composable
private fun SettingSwitch(title: String, checked: Boolean, change: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title) }, trailingContent = { Switch(checked, change) })
}
