package com.guogestudios.geso

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BankSummary(val id: String, val name: String, val size: Int, val tags: List<String>)
internal data class ImportPreview(val name: String, val count: Int, val types: Map<String, Int>)

internal data class SearchState(
    val loading: Boolean = true,
    val importing: Boolean = false,
    val searching: Boolean = false,
    val searchDurationMs: Double? = null,
    val loadFailed: Boolean = false,
    val banks: List<BankSummary> = emptyList(),
    val preview: ImportPreview? = null,
    val query: String = "",
    val hits: List<SearchHit> = emptyList(),
    val notice: String? = null
)

internal class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val store = BankStore(File(application.filesDir, "banks"))
    private var banks = emptyList<QuestionBank>()
    private var draft: QuestionBank? = null
    private var index = SearchIndex(emptyList())
    private var searchJob: Job? = null
    private val mutableState = MutableStateFlow(SearchState())
    val state = mutableState.asStateFlow()

    init { load() }

    fun load() {
        mutableState.value = state.value.copy(loading = true, loadFailed = false)
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { store.load() }
                applyBanks(loaded, withContext(Dispatchers.Default) { SearchIndex(loaded) })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("GeSo", "Cannot load banks", error)
                mutableState.value = state.value.copy(loadFailed = true)
            } finally {
                mutableState.value = state.value.copy(loading = false)
            }
        }
    }

    fun prepareImport(uri: Uri) = changeBanks("无法读取题库文件") {
        val bank = withContext(Dispatchers.IO) {
            val fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: uri.lastPathSegment.orEmpty()
            val questions = resolver.openInputStream(uri)?.use { BankImport.read(fileName, it) }
                ?: throw IOException("无法打开文件")
            QuestionBank(UUID.randomUUID().toString(), fileName.substringBeforeLast('.'), questions)
        }
        val types = withContext(Dispatchers.Default) { bank.questions.groupingBy { it.questionType }.eachCount() }
        draft = bank
        mutableState.value = state.value.copy(preview = ImportPreview(bank.name, bank.questions.size, types))
    }

    fun cancelImport() {
        if (state.value.importing) return
        draft = null
        mutableState.value = state.value.copy(preview = null)
    }

    fun confirmImport(name: String, tags: String) = changeBanks("导入失败") {
        val bank = draft?.let { editMetadata(it, name, tags) } ?: return@changeBanks
        val updated = (banks + bank).sortedBy { it.id }
        val newIndex = withContext(Dispatchers.Default) {
            val questions = updated.asSequence().flatMap { it.questions.asSequence() }
            require(updated.sumOf { it.questions.size } <= 100_000 &&
                questions.sumOf { it.question.length.toLong() } <= 5_000_000 &&
                questions.sumOf { it.question.length.toLong() + it.answer.length + it.options.sumOf(String::length) } <= 32_000_000
            ) { "题库总容量已达上限，无法再导入此文件" }
            SearchIndex(updated)
        }
        withContext(Dispatchers.IO) { store.save(bank) }
        applyBanks(updated, newIndex)
        draft = null
        mutableState.value = state.value.copy(preview = null, notice = "已导入 ${bank.questions.size} 道题")
    }

    fun editBank(id: String, name: String, tags: String) = changeBanks("保存题库失败") {
        val bank = banks.firstOrNull { it.id == id } ?: return@changeBanks
        val edited = editMetadata(bank, name, tags)
        val updated = banks.map { if (it.id == id) edited else it }
        val newIndex = withContext(Dispatchers.Default) { SearchIndex(updated) }
        withContext(Dispatchers.IO) { store.save(edited) }
        applyBanks(updated, newIndex)
    }

    fun deleteBank(id: String) = changeBanks("删除题库失败") {
        val updated = banks.filterNot { it.id == id }
        val newIndex = withContext(Dispatchers.Default) { SearchIndex(updated) }
        withContext(Dispatchers.IO) { store.delete(id) }
        applyBanks(updated, newIndex)
    }

    private fun editMetadata(bank: QuestionBank, name: String, tags: String): QuestionBank {
        require(name.isNotBlank() && name.length <= 100) { "请输入 1 到 100 个字符的题库名称" }
        val labels = tags.split(',', '，').map(String::trim).filter(String::isNotEmpty).distinct()
        require(labels.size <= 12 && labels.all { it.length <= 24 }) { "最多 12 个标签，每个标签最多 24 个字符" }
        return bank.copy(name = name.trim(), tags = labels)
    }

    private fun changeBanks(errorMessage: String, action: suspend () -> Unit) {
        if (state.value.loading || state.value.importing || state.value.loadFailed) return
        mutableState.value = state.value.copy(importing = true, notice = null)
        viewModelScope.launch {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalArgumentException) {
                mutableState.value = state.value.copy(notice = error.message ?: errorMessage)
            } catch (error: Exception) {
                Log.e("GeSo", errorMessage, error)
                mutableState.value = state.value.copy(notice = errorMessage)
            } finally {
                mutableState.value = state.value.copy(importing = false)
            }
        }
    }

    fun clearNotice() {
        mutableState.value = state.value.copy(notice = null)
    }

    fun search(query: String) {
        searchJob?.cancel()
        val input = query.take(BankImport.MAX_QUESTION_LENGTH)
        val snapshot = index
        val shouldSearch = input.isNotBlank() && banks.isNotEmpty()
        mutableState.value = state.value.copy(query = input, searching = shouldSearch, hits = emptyList(), searchDurationMs = null)
        if (!shouldSearch) return

        searchJob = viewModelScope.launch {
            val (hits, duration) = withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                val started = System.nanoTime()
                val results = snapshot.search(input) { context.ensureActive() }
                results to (System.nanoTime() - started) / 1_000_000.0
            }
            mutableState.value = state.value.copy(searching = false, hits = hits, searchDurationMs = duration)
        }
    }

    private fun applyBanks(updated: List<QuestionBank>, updatedIndex: SearchIndex) {
        banks = updated
        index = updatedIndex
        mutableState.value = state.value.copy(banks = updated.map { BankSummary(it.id, it.name, it.questions.size, it.tags) })
        search(state.value.query)
    }
}
