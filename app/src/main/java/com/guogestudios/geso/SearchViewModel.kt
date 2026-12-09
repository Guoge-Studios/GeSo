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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BankSummary(val id: String, val name: String, val size: Int, val tags: List<String> = emptyList())

internal data class SearchState(
    val loading: Boolean = true,
    val importing: Boolean = false,
    val searching: Boolean = false,
    val searchDurationMs: Long? = null,
    val loadFailed: Boolean = false,
    val banks: List<BankSummary> = emptyList(),
    val query: String = "",
    val hits: List<SearchHit> = emptyList(),
    val notice: String? = null
)

internal class SearchViewModel(application: Application) : AndroidViewModel(application) {
    private val resolver = application.contentResolver
    private val store = BankStore(File(application.filesDir, "banks"))
    private var banks = emptyList<QuestionBank>()
    private var index = SearchIndex(emptyList())
    private var searchJob: Job? = null
    private val mutableState = MutableStateFlow(SearchState())
    val state = mutableState.asStateFlow()

    init { load() }

    fun load() {
        mutableState.value = mutableState.value.copy(loading = true, loadFailed = false)
        viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) { store.load() }
                applyBanks(loaded, withContext(Dispatchers.Default) { SearchIndex(loaded) })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.e("GeSo", "Unable to load question banks", error)
                mutableState.value = mutableState.value.copy(loadFailed = true)
            } finally {
                mutableState.value = mutableState.value.copy(loading = false)
            }
        }
    }

    fun import(uri: Uri) {
        if (state.value.loading || state.value.importing || state.value.loadFailed) return
        mutableState.value = mutableState.value.copy(importing = true, notice = null)
        viewModelScope.launch {
            try {
                val bank = withContext(Dispatchers.IO) {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { if (it.moveToFirst()) it.getString(0) else null }
                        ?: uri.lastPathSegment.orEmpty()
                    val questions = resolver.openInputStream(uri)?.use { BankImport.read(name, it) }
                        ?: throw IOException("无法打开文件")
                    QuestionBank(UUID.randomUUID().toString(), name, questions)
                }
                val updated = (banks + bank).sortedBy { it.id }
                val updatedIndex = withContext(Dispatchers.Default) {
                    val total = updated.sumOf { it.questions.size }
                    val questionChars = updated.sumOf { item -> item.questions.sumOf { it.question.length.toLong() } }
                    val totalChars = updated.sumOf { item ->
                        item.questions.sumOf { it.question.length.toLong() + it.answer.length }
                    }
                    require(total <= 100_000 && questionChars <= 5_000_000 && totalChars <= 32_000_000) {
                        "题库总容量已达上限，无法再导入此文件"
                    }
                    SearchIndex(updated)
                }
                withContext(Dispatchers.IO) { store.save(bank) }
                applyBanks(updated, updatedIndex)
                mutableState.value = mutableState.value.copy(notice = "已导入 ${bank.questions.size} 道题")
            } catch (error: CancellationException) {
                throw error
            } catch (error: IllegalArgumentException) {
                mutableState.value = mutableState.value.copy(notice = error.message ?: "题库格式错误")
            } catch (error: Exception) {
                Log.e("GeSo", "Unable to import question bank", error)
                mutableState.value = mutableState.value.copy(notice = "导入失败，请检查文件是否可读")
            } finally {
                mutableState.value = mutableState.value.copy(importing = false)
            }
        }
    }

    fun clearNotice() {
        mutableState.value = mutableState.value.copy(notice = null)
    }

    fun import(uri: Uri, name: String, tags: List<String>) {
        viewModelScope.launch {
            try {
                val originalName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: name
                val questions = withContext(Dispatchers.IO) {
                    resolver.openInputStream(uri)?.use { BankImport.read(originalName, it) } ?: throw IOException("无法打开文件")
                }
                val bank = QuestionBank(UUID.randomUUID().toString(), name.ifBlank { originalName }, questions, tags)
                val updated = banks + bank
                val updatedIndex = withContext(Dispatchers.Default) { SearchIndex(updated) }
                withContext(Dispatchers.IO) { store.save(bank) }
                applyBanks(updated, updatedIndex)
                mutableState.value = state.value.copy(notice = "已导入 ${bank.questions.size} 道题")
            } catch (error: Exception) {
                mutableState.value = state.value.copy(notice = error.message ?: "导入失败")
            }
        }
    }

    fun renameBank(id: String, name: String) = changeBank(id) { it.copy(name = name.trim()) }
    fun setBankTags(id: String, tags: List<String>) = changeBank(id) { it.copy(tags = tags.distinct()) }

    fun deleteBank(id: String) {
        viewModelScope.launch {
            val updated = banks.filterNot { it.id == id }
            withContext(Dispatchers.IO) { store.delete(id) }
            applyBanks(updated, withContext(Dispatchers.Default) { SearchIndex(updated) })
        }
    }

    private fun changeBank(id: String, transform: (QuestionBank) -> QuestionBank) {
        viewModelScope.launch {
            val updated = banks.map { if (it.id == id) transform(it) else it }
            withContext(Dispatchers.IO) { store.save(updated.first { it.id == id }) }
            applyBanks(updated, withContext(Dispatchers.Default) { SearchIndex(updated) })
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        val input = query.take(BankImport.MAX_QUESTION_LENGTH)
        val snapshot = index
        val started = System.nanoTime()
        val shouldSearch = input.isNotBlank() && banks.isNotEmpty()
        mutableState.value = mutableState.value.copy(query = input, searching = shouldSearch, hits = emptyList(), searchDurationMs = null)
        if (!shouldSearch) return

        searchJob = viewModelScope.launch {
            val hits = withContext(Dispatchers.Default) {
                val context = currentCoroutineContext()
                snapshot.search(input) { context.ensureActive() }
            }
            mutableState.value = mutableState.value.copy(searching = false, hits = hits, searchDurationMs = (System.nanoTime() - started) / 1_000_000)
        }
    }

    private fun applyBanks(updated: List<QuestionBank>, updatedIndex: SearchIndex) {
        banks = updated
        index = updatedIndex
        mutableState.value = mutableState.value.copy(
            banks = updated.map { BankSummary(it.id, it.name, it.questions.size, it.tags) }
        )
        search(state.value.query)
    }
}
