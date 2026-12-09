package com.guogestudios.geso

import android.os.Bundle
import android.content.Context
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val model: SearchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { getSharedPreferences("settings", Context.MODE_PRIVATE) }
            var settings by remember { mutableStateOf(AnswerSettings.load(prefs)) }
            val dark = when (settings.theme) {
                "深色" -> true
                "浅色" -> false
                else -> isSystemInDarkTheme()
            }
            val colors = if (dark) darkColorScheme(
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
                GeSo(model, settings) { updated ->
                    settings = updated
                    updated.save(prefs)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GeSo(model: SearchViewModel, settings: AnswerSettings, updateSettings: (AnswerSettings) -> Unit) {
    val state by model.state.collectAsState()
    var destination by rememberSaveable { mutableStateOf("search") }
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
    LaunchedEffect(state.preview, state.notice) {
        if (destination == "import" && state.preview == null && state.notice?.startsWith("已导入") == true) destination = "library"
    }
    BackHandler(destination != "search") {
        if (destination == "import" && state.importing) return@BackHandler
        if (destination == "import") model.cancelImport()
        destination = if (destination == "import") "library" else "search"
    }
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
                destination == "import" && state.preview != null -> ImportConfirmation(state.preview!!, state.importing, model, area) { destination = "library" }
                destination == "import" && state.importing -> Box(area, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                destination == "import" -> EmptyState("无法预览此题库", area, action = { TextButton(onClick = { model.cancelImport(); destination = "library" }) { Text("返回") } })
                destination == "settings" -> SettingsScreen(settings, updateSettings, area)
                else -> SearchScreen(state, area, model::search, { destination = "library" }, settings)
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
    settings: AnswerSettings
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
        if (settings.showDuration) state.searchDurationMs?.let { SearchDuration(it) }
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
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(vertical = 14.dp)
                ) {
                    items(state.hits) { hit -> AnswerCard(hit, settings) }
                }
            }
        }
    }
}

@Composable
private fun ImportConfirmation(preview: ImportPreview, busy: Boolean, model: SearchViewModel, modifier: Modifier, done: () -> Unit) {
    var name by rememberSaveable(preview.name) { mutableStateOf(preview.name) }
    var tags by rememberSaveable(preview.name) { mutableStateOf("") }
    Column(modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("导入预览", style = MaterialTheme.typography.headlineSmall)
        Text("共 ${preview.count} 道题：" + preview.types.entries.joinToString("、") { "${questionTypeName(it.key)} ${it.value} 道" })
        OutlinedTextField(name, { name = it }, label = { Text("题库名称") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(tags, { tags = it }, label = { Text("自定义标签，以逗号分隔") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(enabled = !busy, onClick = { model.cancelImport(); done() }) { Text("取消") }
            Button(enabled = !busy && name.isNotBlank(), onClick = { model.confirmImport(name, tags) }) { Text("确认导入") }
        }
    }
}

internal fun questionTypeName(type: String): String = when (type) {
    "single_choice" -> "单选题"
    "multiple_choice" -> "多选题"
    "fill_blank" -> "填空题"
    else -> "简答题"
}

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
