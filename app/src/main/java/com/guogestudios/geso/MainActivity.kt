package com.guogestudios.geso

import android.os.Bundle
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.net.HttpURLConnection

class MainActivity : ComponentActivity() {
    private val model: SearchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val colors = if (isSystemInDarkTheme()) darkColorScheme(
                primary = Color(0xFFA0D3BF),
                primaryContainer = Color(0xFF174F41),
                onPrimaryContainer = Color(0xFFBCEEDB),
                background = Color(0xFF101512),
                surface = Color(0xFF101512),
                surfaceContainer = Color(0xFF1D2520),
                surfaceContainerLow = Color(0xFF171E19)
            ) else lightColorScheme(
                primary = Color(0xFF23584D),
                primaryContainer = Color(0xFFC6EBDB),
                onPrimaryContainer = Color(0xFF123D32),
                background = Color(0xFFF7FAF7),
                surface = Color(0xFFF7FAF7),
                surfaceContainer = Color(0xFFE9F0EA),
                surfaceContainerLow = Color(0xFFF0F5EF)
            )
            MaterialTheme(colorScheme = colors) {
                GeSo(model)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GeSo(model: SearchViewModel) {
    val state by model.state.collectAsState()
    var destination by rememberSaveable { mutableStateOf("search") }
    val preferences = remember { contextPreferences(model) }
    var expandedAnswers by remember { mutableStateOf(preferences.getBoolean("expanded_answers", true)) }
    var showMatchScore by remember { mutableStateOf(preferences.getBoolean("show_match_score", true)) }
    var showQuestionType by remember { mutableStateOf(preferences.getBoolean("show_question_type", true)) }
    var showOptions by remember { mutableStateOf(preferences.getBoolean("show_options", true)) }
    var showBank by remember { mutableStateOf(preferences.getBoolean("show_bank", true)) }
    var showTags by remember { mutableStateOf(preferences.getBoolean("show_tags", true)) }
    var showDuration by remember { mutableStateOf(preferences.getBoolean("show_duration", true)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { model.prepareImport(it); destination = "import" }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long)
            model.clearNotice()
        }
    }
    BackHandler(destination != "search") { destination = "search" }
    Scaffold(
        topBar = {
            TopAppBar(title = {
                Text(when (destination) { "library" -> "题库"; "settings" -> "设置"; else -> "鸽搜" }, style = MaterialTheme.typography.headlineSmall)
            })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = destination == "search",
                    onClick = { destination = "search" },
                    icon = { Glyph(R.drawable.ic_search) },
                    label = { Text("搜题") }
                )
                NavigationBarItem(
                    selected = destination == "library",
                    onClick = { destination = "library" },
                    icon = { Glyph(R.drawable.ic_library) },
                    label = { Text("题库") }
                )
                NavigationBarItem(selected = destination == "settings", onClick = { destination = "settings" },
                    icon = { Glyph(R.drawable.ic_settings) }, label = { Text("设置") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) }
    ) { padding ->
        Box(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            val area = Modifier.widthIn(max = 680.dp).fillMaxSize()
            when {
                state.loading -> Box(area, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                state.loadFailed -> EmptyState(
                    "无法读取本地题库",
                    area,
                    action = { Button(onClick = model::load) { Text("重试") } }
                )
                destination == "library" -> LibraryScreen(state, area, model) { picker.launch(arrayOf("*/*")) }
                destination == "import" && state.preview != null -> ImportConfirmation(state.preview!!, model, area) { destination = "library" }
                destination == "import" && state.importing -> Box(area, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                destination == "import" -> EmptyState("无法预览此题库", area, action = { TextButton(onClick = { model.cancelImport(); destination = "library" }) { Text("返回") } })
                destination == "settings" -> SettingsScreen(area, expandedAnswers, showMatchScore, showQuestionType, showOptions, showBank, showTags, showDuration,
                    model = model,
                    onExpanded = { expandedAnswers = it; preferences.edit().putBoolean("expanded_answers", it).apply() },
                    onScore = { showMatchScore = it; preferences.edit().putBoolean("show_match_score", it).apply() },
                    onType = { showQuestionType = it; preferences.edit().putBoolean("show_question_type", it).apply() },
                    onOptions = { showOptions = it; preferences.edit().putBoolean("show_options", it).apply() },
                    onBank = { showBank = it; preferences.edit().putBoolean("show_bank", it).apply() },
                    onTags = { showTags = it; preferences.edit().putBoolean("show_tags", it).apply() },
                    onDuration = { showDuration = it; preferences.edit().putBoolean("show_duration", it).apply() })
                else -> SearchScreen(state, area, model::search, { destination = "library" }, expandedAnswers, showMatchScore, showQuestionType, showOptions, showBank, showTags, showDuration)
            }
        }
    }
}

@Composable
private fun SearchScreen(
    state: SearchState,
    modifier: Modifier,
    search: (String) -> Unit,
    openLibrary: () -> Unit,
    expandedAnswers: Boolean,
    showMatchScore: Boolean,
    showQuestionType: Boolean,
    showOptions: Boolean, showBank: Boolean, showTags: Boolean, showDuration: Boolean
) {
    val focus = LocalFocusManager.current
    Column(modifier.padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = state.query,
            onValueChange = search,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            label = { Text("题干或关键词") },
            leadingIcon = { Glyph(R.drawable.ic_search) },
            trailingIcon = if (state.query.isEmpty()) null else {
                { IconButton(onClick = { search("") }) { Glyph(R.drawable.ic_close, "清空输入") } }
            },
            maxLines = 3,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })
        )
        when {
            state.banks.isEmpty() -> EmptyState(
                "从导入题库开始",
                Modifier.fillMaxSize(),
                "支持 JSON、CSV 和 TXT 文件",
                action = { Button(onClick = openLibrary) { Text("前往题库") } }
            )
            state.query.isBlank() -> EmptyState("输入题干或关键词开始搜索", Modifier.fillMaxSize())
            state.searching -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
            state.hits.isEmpty() -> EmptyState(
                "未找到匹配题目",
                Modifier.fillMaxSize(),
                "试试更短的关键词或更完整的题干"
            )
            else -> key(state.query) {
                if (showDuration) state.searchDurationMs?.let { Text("本次搜索 ${it} ms", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium) }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    items(state.hits) { hit -> AnswerCard(hit, expandedAnswers, showMatchScore, showQuestionType, showOptions, showBank, showTags) }
                }
            }
        }
    }
}

@Composable
private fun AnswerCard(hit: SearchHit, expandedAnswers: Boolean, showMatchScore: Boolean, showQuestionType: Boolean, showOptions: Boolean = true, showBank: Boolean = true, showTags: Boolean = true) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showBank) Text(
                    hit.bankName,
                    Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium
                )
                if (showMatchScore) Text(
                    if (hit.score == 100) "完全匹配" else "匹配度 ${hit.score}%",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(hit.question.question, style = MaterialTheme.typography.titleMedium)
                    if (showTags && hit.tags.isNotEmpty()) Text(hit.tags.joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                    if (showQuestionType) Text(questionTypeName(hit.question.questionType), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium)
                    if (expandedAnswers && showOptions) hit.question.options.forEach { option ->
                        Text(
                            option,
                            color = if (optionLabel(option) == normalizedAnswer(hit.question.answer))
                                MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(if (expandedAnswers) hit.question.answer else hit.question.answer.take(100) + if (hit.question.answer.length > 100) "…" else "",
                        style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private fun contextPreferences(model: SearchViewModel) =
    model.getApplication<android.app.Application>().getSharedPreferences("settings", Context.MODE_PRIVATE)

private fun modelOpenReleases(context: Context) {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/Guoge-Studios/GeSo/releases/latest")))
}

@Composable
private fun ImportConfirmation(preview: ImportPreview, model: SearchViewModel, modifier: Modifier, done: () -> Unit) {
    var name by remember(preview) { mutableStateOf(preview.name) }
    var tags by remember { mutableStateOf("") }
    Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("导入预览", style = MaterialTheme.typography.headlineSmall)
        Text("共 ${preview.count} 道题：" + preview.types.entries.joinToString("、") { "${questionTypeName(it.key)} ${it.value} 道" })
        OutlinedTextField(name, { name = it }, label = { Text("题库名称") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(tags, { tags = it }, label = { Text("自定义标签，以逗号分隔") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = { model.cancelImport(); done() }) { Text("取消") }
            Button(onClick = { model.confirmImport(name, tags); done() }) { Text("确认导入") }
        }
    }
}

@Composable
private fun SettingsScreen(modifier: Modifier, expanded: Boolean, score: Boolean, type: Boolean,
    options: Boolean, bank: Boolean, tags: Boolean, duration: Boolean,
    model: SearchViewModel,
    onExpanded: (Boolean) -> Unit, onScore: (Boolean) -> Unit, onType: (Boolean) -> Unit,
    onOptions: (Boolean) -> Unit, onBank: (Boolean) -> Unit, onTags: (Boolean) -> Unit, onDuration: (Boolean) -> Unit) {
    Column(modifier.padding(horizontal = 16.dp)) {
        var updateStatus by remember { mutableStateOf("检查 GitHub Releases 获取最新版本") }
        val scope = rememberCoroutineScope()
        Text("答案显示", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 12.dp))
        ListItem(headlineContent = { Text("完整答案") }, supportingContent = { Text("关闭后答案最多显示 100 个字") },
            trailingContent = { Switch(expanded, onExpanded) })
        ListItem(headlineContent = { Text("匹配度") }, trailingContent = { Switch(score, onScore) })
        ListItem(headlineContent = { Text("题型标签") }, trailingContent = { Switch(type, onType) })
        ListItem(headlineContent = { Text("选择题选项") }, trailingContent = { Switch(options, onOptions) })
        ListItem(headlineContent = { Text("题库名称") }, trailingContent = { Switch(bank, onBank) })
        ListItem(headlineContent = { Text("题库标签") }, trailingContent = { Switch(tags, onTags) })
        ListItem(headlineContent = { Text("搜索耗时") }, trailingContent = { Switch(duration, onDuration) })
        Text("答案页实时预览", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(12.dp))
        AnswerCard(SearchHit(Question("示例题目", "示例答案", listOf("A. 示例选项", "B. 正确选项")), "演示题库", 92), expanded, score, type, options, bank, tags)
        ListItem(headlineContent = { Text("鸽搜 GeSo 1.0.0") }, supportingContent = { Text("© 2026 Guoge Studios") })
        Text(updateStatus, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { scope.launch {
            updateStatus = "正在检查…"
            updateStatus = try {
                withContext(Dispatchers.IO) {
                    val connection = URL("https://api.github.com/repos/Guoge-Studios/GeSo/releases/latest").openConnection() as HttpURLConnection
                    connection.connectTimeout = 8000
                    connection.readTimeout = 8000
                    try {
                        val response = connection.inputStream.bufferedReader().use { it.readText() }
                        val tag = Regex("\\\"tag_name\\\"\\s*:\\s*\\\"([^\\\"]+)").find(response)?.groupValues?.get(1)
                            ?: error("未找到版本信息")
                        if (tag == "v1.0.0") "当前已是最新版本 $tag" else "发现新版本 $tag"
                    } finally { connection.disconnect() }
                }
            } catch (_: Exception) { "版本检查失败，请检查网络或前往 GitHub Releases" }
        } }) { Text("检查更新") }
        TextButton(onClick = { modelOpenReleases(model.getApplication()) }) { Text("GitHub Releases") }
    }
}

private fun normalizedAnswer(answer: String): String = answer.trim().substringBefore('.').uppercase()

private fun questionTypeName(type: String): String = when (type) {
    "single_choice" -> "单选题"
    "multiple_choice" -> "多选题"
    "fill_blank" -> "填空题"
    else -> "简答题"
}

private fun optionLabel(option: String): String =
    Regex("^\\s*(?:([A-Z])\\s*[.)、．:]|\\(([A-Z])\\))", RegexOption.IGNORE_CASE)
        .find(option)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] }.uppercase() }
        .orEmpty()

@Composable
private fun LibraryScreen(state: SearchState, modifier: Modifier, model: SearchViewModel, openPicker: () -> Unit) {
    var editing by remember { mutableStateOf<BankSummary?>(null) }
    var deleting by remember { mutableStateOf<BankSummary?>(null) }
    var editName by remember(editing) { mutableStateOf(editing?.name.orEmpty()) }
    var editTags by remember(editing) { mutableStateOf(editing?.tags?.joinToString(", ").orEmpty()) }
    Column(modifier.padding(horizontal = 16.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${state.banks.size} 个题库", style = MaterialTheme.typography.titleMedium)
            Button(onClick = openPicker, enabled = !state.importing) {
                Glyph(R.drawable.ic_upload)
                Spacer(Modifier.width(8.dp))
                Text("导入文件")
            }
        }
        if (state.importing) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("正在导入并建立索引", Modifier.padding(vertical = 8.dp))
        }
        if (state.banks.isEmpty() && !state.importing) {
            EmptyState("还没有题库", Modifier.fillMaxSize(), "可导入 UTF-8 编码的 JSON、CSV 和 TXT 文件")
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(state.banks, key = { it.id }) { bank ->
                    var showMenu by remember { mutableStateOf(false) }
                    ListItem(
                        headlineContent = { Text(bank.name) },
                        supportingContent = { Text("${bank.size} 道题 · ${bank.tags.joinToString("、")}") },
                        leadingContent = { Glyph(R.drawable.ic_library) },
                        trailingContent = {
                            Box {
                                TextButton(onClick = { showMenu = true }) { Text("管理") }
                                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                    DropdownMenuItem(text = { Text("重命名和标签") }, onClick = { showMenu = false; editing = bank })
                                    DropdownMenuItem(text = { Text("删除") }, onClick = { showMenu = false; deleting = bank })
                                }
                            }
                        }
                    )
                }
            }
        }
    }
    editing?.let { bank -> AlertDialog(onDismissRequest = { editing = null }, title = { Text("编辑题库") },
        text = { Column { OutlinedTextField(editName, { editName = it }, label = { Text("题库名称") }); OutlinedTextField(editTags, { editTags = it }, label = { Text("标签，以逗号分隔") }) } },
        confirmButton = { TextButton(onClick = { model.editBank(bank.id, editName, editTags); editing = null }) { Text("保存") } },
        dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } }) }
    deleting?.let { bank -> AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除题库") },
        text = { Text("确定删除“${bank.name}”及其中 ${bank.size} 道题吗？") },
        confirmButton = { TextButton(onClick = { model.deleteBank(bank.id); deleting = null }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } }) }
}

@Composable
private fun EmptyState(
    title: String,
    modifier: Modifier,
    detail: String? = null,
    action: (@Composable () -> Unit)? = null
) {
    Column(
        modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
        if (detail != null) {
            Text(
                detail,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        action?.invoke()
    }
}

@Composable
private fun Glyph(id: Int, label: String? = null) {
    Icon(painterResource(id), contentDescription = label)
}
