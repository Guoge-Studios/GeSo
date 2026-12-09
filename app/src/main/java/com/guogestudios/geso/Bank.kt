package com.guogestudios.geso

import com.google.gson.Gson
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.Locale
import java.util.UUID
import org.apache.commons.csv.CSVFormat

internal data class Question(
    val question: String,
    val answer: String,
    val options: List<String> = emptyList(),
    val type: String? = null
) {
    val questionType: String get() = type ?: when {
        options.isNotEmpty() && answer.contains(Regex("[A-Z].*[,;、]")) -> "multiple_choice"
        options.isNotEmpty() -> "single_choice"
        question.contains(Regex("_{2,}|[（(]\\s*[）)]|填空[:：]")) -> "fill_blank"
        else -> "short_answer"
    }
    val isMultipleChoice: Boolean get() = questionType == "single_choice" || questionType == "multiple_choice"
}
internal data class QuestionBank(val id: String, val name: String, val questions: List<Question>, val tags: List<String> = emptyList())

internal object BankImport {
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_ROWS = 50_000
    const val MAX_QUESTION_LENGTH = 2_000

    fun read(name: String, input: InputStream): List<Question> {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val size = input.read(buffer)
            if (size < 0) break
            require(bytes.size() + size <= MAX_BYTES) { "单个文件不能超过 16 MiB" }
            bytes.write(buffer, 0, size)
        }
        val content = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString()
        } catch (error: IOException) {
            throw IllegalArgumentException("文件必须使用 UTF-8 编码", error)
        }
        return parse(name, content)
    }

    fun parse(name: String, content: String): List<Question> {
        val text = content.removePrefix("\uFEFF")
        val entries = mutableListOf<Question>()
        fun add(question: String?, answer: String?, row: Long, options: List<String> = emptyList(), type: String? = null) {
            require(!question.isNullOrBlank() && !answer.isNullOrBlank()) {
                "第 ${row} 条记录缺少题干或答案"
            }
            require(question.length <= MAX_QUESTION_LENGTH && answer.length <= 20_000) {
                "第 ${row} 条记录超过题干或答案的长度限制"
            }
            if (options.isNotEmpty()) {
                require(options.size in 2..26) { "第 ${row} 条选择题必须包含 2 到 26 个选项" }
                require(options.all { it.isNotBlank() && it.length <= 2_000 }) {
                    "第 ${row} 条选择题包含空选项或过长选项"
                }
                require(options.distinct().size == options.size) { "第 ${row} 条选择题包含重复选项" }
                require(options.mapIndexedNotNull { index, option ->
                    OPTION_LABEL.find(option)?.groupValues?.get(1)?.uppercase(Locale.ROOT)
                        ?: if (option.startsWith("选项")) ('A'.code + index).toChar().toString() else null
                }.let { labels -> labels.isEmpty() || labels.distinct().size == labels.size }) {
                    "第 ${row} 条选择题的选项标识重复"
                }
                val answerLabels = answer.split(Regex("[,，、;；\\s]+")).map { it.trim().substringBefore('.').uppercase(Locale.ROOT) }.toSet()
                val labeledOptions = options.mapNotNull {
                    OPTION_LABEL.find(it)?.let { match -> match.groupValues[1].ifEmpty { match.groupValues[2] }.uppercase(Locale.ROOT) }
                }
                require(labeledOptions.isEmpty() || answerLabels.isNotEmpty() && answerLabels.all { it in labeledOptions }) {
                    "第 ${row} 条选择题答案必须填写存在的选项标识"
                }
            }
            require(entries.size < MAX_ROWS) { "单个文件最多 50,000 道题" }
            val normalizedType = type?.lowercase(Locale.ROOT)?.replace('-', '_')
            require(normalizedType == null || normalizedType in setOf("short_answer", "single_choice", "multiple_choice", "fill_blank")) {
                "第 ${row} 条记录的题型无效"
            }
            require(normalizedType == null || options.isNotEmpty() == (normalizedType == "single_choice" || normalizedType == "multiple_choice")) {
                "第 ${row} 条记录的选项与题型不匹配"
            }
            entries += Question(question.trim(), answer.trim(), options.map(String::trim), normalizedType)
        }

        when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "json" -> parseJson(text) { question, answer, row, options, type -> add(question, answer, row, options, type) }
            "csv" -> parseCsv(text) { question, answer, row, options, type -> add(question, answer, row, options, type) }
            "txt" -> text.lineSequence().forEachIndexed { index, line ->
                if (index == 0 && line.trim().removeSuffix("\ttype").equals("question\toptions\tanswer", ignoreCase = true)) return@forEachIndexed
                if (line.isNotBlank()) {
                    val choiceFields = line.split('\t')
                    if (choiceFields.size in 3..4) {
                        val options = choiceFields[1].split('|').map(String::trim).filter(String::isNotEmpty)
                        add(choiceFields[0], choiceFields[2], index + 1L, options, choiceFields.getOrNull(3)?.ifBlank { null })
                    } else if (choiceFields.size == 2) {
                        add(choiceFields[0], choiceFields[1], index + 1L)
                    } else {
                        throw IllegalArgumentException("第 ${index + 1} 行的制表符分隔列数错误")
                    }
                }
            }
            else -> throw IllegalArgumentException("请选择 JSON、CSV 或 TXT 文件")
        }
        require(entries.isNotEmpty()) { "文件中没有题目" }
        return entries.distinct()
    }

    private val OPTION_LABEL = Regex("^\\s*(?:([A-Z])\\s*[.)、．:]|\\(([A-Z])\\))")

    private fun parseJson(text: String, add: (String?, String?, Long, List<String>, String?) -> Unit) {
        var row = 1L
        try {
            JsonReader(text.reader()).use { reader ->
                reader.strictness = Strictness.STRICT
                reader.beginArray()
                while (reader.hasNext()) {
                    var question: String? = null
                    var answer: String? = null
                    var options = emptyList<String>()
                    var type: String? = null
                    reader.beginObject()
                    while (reader.hasNext()) {
                        when (reader.nextName()) {
                            "question" -> {
                                check(question == null && reader.peek() == JsonToken.STRING)
                                question = reader.nextString()
                            }
                            "answer" -> {
                                check(answer == null && reader.peek() == JsonToken.STRING)
                                answer = reader.nextString()
                            }
                            "options" -> {
                                check(reader.peek() == JsonToken.BEGIN_ARRAY && options.isEmpty())
                                val values = mutableListOf<String>()
                                reader.beginArray()
                                while (reader.hasNext()) {
                                    check(reader.peek() == JsonToken.STRING)
                                    values += reader.nextString()
                                }
                                reader.endArray()
                                require(values.size in 2..26) { "选择题必须包含 2 到 26 个选项" }
                                options = values
                            }
                            "type" -> {
                                check(reader.peek() == JsonToken.STRING && type == null)
                                type = reader.nextString()
                            }
                            else -> reader.skipValue()
                        }
                    }
                    reader.endObject()
                    add(question, answer, row++, options, type)
                }
                reader.endArray()
                check(reader.peek() == JsonToken.END_DOCUMENT)
            }
        } catch (error: IOException) {
            throw IllegalArgumentException("JSON 格式错误（第 ${row} 条记录附近）", error)
        } catch (error: IllegalStateException) {
            throw IllegalArgumentException("JSON 格式错误（第 ${row} 条记录附近）", error)
        }
    }

    private fun parseCsv(text: String, add: (String?, String?, Long, List<String>, String?) -> Unit) {
        val format = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get()
        try {
            format.parse(text.reader()).use { parser ->
                val headers = parser.headerNames
                val optionColumns = headers.filter { it.matches(Regex("option_[a-z]")) }.sorted()
                require(headers.containsAll(listOf("question", "answer")) &&
                    headers.all { it == "question" || it == "answer" || it == "type" || it in optionColumns } &&
                    (optionColumns.isEmpty() || optionColumns == ('a'..optionColumns.last().last()).map { "option_$it" })) {
                    "CSV 表头必须包含 question、answer，以及连续排列的 option_a、option_b 等可选列"
                }
                for (record in parser) {
                    require(record.isConsistent) { "CSV 第 ${record.recordNumber} 条记录的列数错误" }
                    val rawOptions = optionColumns.map { record[it].trim() }
                    val options = rawOptions.takeWhile(String::isNotEmpty)
                    require(rawOptions.drop(options.size).all(String::isEmpty)) {
                        "CSV 第 ${record.recordNumber} 条记录的选择题选项不能留空或跳号"
                    }
                    add(record["question"], record["answer"], record.recordNumber, options, if ("type" in headers) record["type"].ifBlank { null } else null)
                }
            }
        } catch (error: IOException) {
            throw IllegalArgumentException("CSV 格式错误，请检查引号和列数", error)
        } catch (error: java.io.UncheckedIOException) {
            throw IllegalArgumentException("CSV 格式错误，请检查引号和列数", error)
        }
    }
}

internal class BankStore(private val directory: File) {
    private val gson = Gson()

    fun load(): List<QuestionBank> {
        if (!directory.exists()) return emptyList()
        val files = directory.listFiles() ?: throw IOException("无法读取题库目录")
        return files.filter { it.extension == "json" }.sortedBy { it.name }.map { file ->
            val bank = file.bufferedReader().use { gson.fromJson(it, QuestionBank::class.java) }
                ?: throw IOException("无法读取题库文件 ${file.name}")
            bank.copy(tags = bank.tags.orEmpty(), questions = bank.questions.map { it.copy(options = it.options.orEmpty()) })
        }
    }

    fun save(name: String, questions: List<Question>): QuestionBank =
        save(QuestionBank(UUID.randomUUID().toString(), name, questions.distinct()))

    fun save(bank: QuestionBank): QuestionBank {
        Files.createDirectories(directory.toPath())
        val pending = File.createTempFile("import-", ".tmp", directory)
        try {
            FileOutputStream(pending).use { output ->
                val writer = output.writer(Charsets.UTF_8).buffered()
                gson.toJson(bank, writer)
                writer.flush()
                output.fd.sync()
            }
            Files.move(pending.toPath(), File(directory, "${bank.id}.json").toPath(), ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
        return bank
    }

    fun delete(id: String) {
        Files.deleteIfExists(File(directory, "$id.json").toPath())
    }
}
