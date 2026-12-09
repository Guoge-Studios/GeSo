package com.guogestudios.geso

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class BankTest {
    @Test fun repositoryTemplatesImportAllFourTypes() {
        val directory = java.io.File("../题库模板")
        val templates = directory.listFiles()!!.sortedBy { it.extension }
        assertEquals(listOf("csv", "json", "txt"), templates.map { it.extension })
        for (file in templates) {
            val types = file.inputStream().use { BankImport.read(file.name, it) }.map { it.questionType }
            assertEquals(setOf("short_answer", "single_choice", "multiple_choice", "fill_blank"), types.toSet())
            assertEquals(4, types.size)
        }
    }

    @Test fun legacyBankCanBeRenamedTaggedIndexedAndDeleted() {
        val directory = Files.createTempDirectory("geso-bank-management").toFile()
        try {
            java.io.File(directory, "legacy.json").writeText(
                """{"id":"legacy","name":"旧题库","questions":[{"question":"地球卫星","answer":"月球"}]}"""
            )
            val store = BankStore(directory)
            val original = store.load().single()
            assertTrue(original.tags.isEmpty())
            assertTrue(original.questions.single().options.isEmpty())
            store.save(original.copy(name = "天文题库", tags = listOf("天文")))
            val result = SearchIndex(store.load()).search("地球卫星").single()
            assertEquals("天文题库", result.bankName)
            assertEquals(listOf("天文"), result.tags)
            store.delete(original.id)
            assertTrue(SearchIndex(store.load()).search("地球卫星").isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun oneJsonFileDetectsShortSingleMultipleAndFillBlankQuestions() {
        val questions = BankImport.parse("混合题型.json", """
            [
              {"question":"简答","answer":"月球"},
              {"question":"单选","options":["A. 甲","B. 乙"],"answer":"B"},
              {"question":"多选","options":["A. 甲","B. 乙","C. 丙"],"answer":"A,C"},
              {"question":"填空：2+2=____","answer":"4"},
              {"question":"人工标记空缺","answer":"答案","type":"fill_blank"}
            ]
        """.trimIndent())
        assertEquals(listOf("short_answer", "single_choice", "multiple_choice", "fill_blank", "fill_blank"),
            questions.map { it.questionType })
    }

    @Test fun multipleChoiceTemplatesAreDetectedAcrossFormats() {
        val json = BankImport.parse("选择题模板.json", """
            [{"question":"下列哪项是偶数？","options":["A. 3","B. 4","C. 5"],"answer":"B"}]
        """.trimIndent()).single()
        assertEquals(listOf("A. 3", "B. 4", "C. 5"), json.options)
        assertTrue(json.isMultipleChoice)

        val csv = BankImport.parse("选择题模板.csv",
            "question,option_a,option_b,answer\n下列哪项是偶数？,A. 3,B. 4,B")
        assertEquals(listOf("A. 3", "B. 4"), csv.single().options)
        assertEquals("B", csv.single().answer)

        val txt = BankImport.parse("选择题模板.txt", "下列哪项是偶数？\tA. 3 | B. 4\tB")
        assertEquals(listOf("A. 3", "B. 4"), txt.single().options)
        assertEquals("B", txt.single().answer)
    }

    @Test fun rejectsMalformedChoiceOptionsAndAnswer() {
        for ((name, input) in listOf(
            "a.json" to """[{"question":"选择","options":[],"answer":"A"}]""",
            "a.json" to """[{"question":"选择","options":["A. 一","A. 二"],"answer":"A"}]""",
            "a.json" to """[{"question":"选择","options":["A. 一","B. 二"],"answer":"C"}]""",
            "a.csv" to "question,option_a,option_c,answer\n选择,A. 一,C. 三,A",
            "a.txt" to "选择\tA. 一 | B. 二\tC"
        )) {
            assertThrows(IllegalArgumentException::class.java) { BankImport.parse(name, input) }
        }
    }

    @Test fun legacyBanksAndChoiceOptionsSurvivePersistenceAndAppearInSearch() {
        val directory = Files.createTempDirectory("geso-choice-test").toFile()
        try {
            val legacy = Question("旧题", "旧答案")
            val choice = Question("哪项为偶数？", "B", listOf("A. 3", "B. 4"))
            BankStore(directory).save("旧题库.txt", listOf(legacy))
            BankStore(directory).save("选择题.json", listOf(choice))
            val banks = BankStore(directory).load()
            assertEquals(emptyList<String>(), banks.single { it.name == "旧题库.txt" }.questions.single().options)
            val result = SearchIndex(banks).search("哪项为偶数").single().question
            assertEquals(choice, result)
        assertTrue(result.isMultipleChoice)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun supportedFormats() {
        val entry = Question("地球的卫星？", "月球")
        assertEquals(listOf(entry), BankImport.parse("例.json", """[{"question":"地球的卫星？","answer":"月球"}]"""))
        assertEquals(listOf(entry), BankImport.parse("例.TXT", "\uFEFF地球的卫星？\t月球\r\n"))
        assertEquals(listOf(Question("地球,卫星", "月球\nMoon")), BankImport.parse(
            "例.csv", "question,answer\r\n\"地球,卫星\",\"月球\nMoon\""
        ))
    }

    @Test fun rejectsIncompleteOrMalformedRows() {
        for ((name, input) in listOf(
            "a.json" to """[{"question":"问题","answer":123}]""",
            "a.json" to """[{"question":"问题","answer":"答案"}] trailing""",
            "a.txt" to "问题\t答案\n缺少答案",
            "a.csv" to "question,answer\n问题,\"未闭合",
            "a.csv" to "question,answer\n问题,答案,额外"
        )) {
            assertThrows(IllegalArgumentException::class.java) { BankImport.parse(name, input) }
        }
    }

    @Test fun reopensImportedBanksAndDeduplicatesWithinBank() {
        val directory = Files.createTempDirectory("geso-test").toFile()
        try {
            val entry = Question("问题", "一\n二")
            BankStore(directory).save("第一题库.txt", listOf(entry, entry))
            BankStore(directory).save("第二题库.json", listOf(Question("问题", "另一答案")))
            val banks = BankStore(directory).load()
            assertEquals(2, banks.size)
            assertEquals(listOf(entry), banks.single { it.name == "第一题库.txt" }.questions)
            assertEquals(2, SearchIndex(banks).search("问题").size)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun exactThenSimilarThenKeyword() {
        val index = SearchIndex(listOf(QuestionBank("1", "测试", listOf(
            Question("光合作用需要哪些条件", "关键词"),
            Question("植物光合作用的过程", "相似"),
            Question("植物光合作用的过成", "错字"),
            Question("植物光合作用的过程是什么？", "精确")
        ))))
        val results = index.search(" 植物光合作用的过程是什么 ")
        assertEquals("精确", results.first().question.answer)
        assertTrue(results.indexOfFirst { it.question.answer == "相似" } in 1..2)
        assertTrue(results.any { it.question.answer == "错字" })
        assertEquals("关键词", results.last().question.answer)
        assertTrue(results.zipWithNext().all { (a, b) -> a.score >= b.score })
        assertTrue(index.search(" ？！").isEmpty())
        assertTrue(index.search("天王星").isEmpty())
    }

    @Test fun largeBankSearchTiming() {
        val questions = (0 until 50_000).map { Question("第${it}题 植物光合作用的原理和过程", "答案$it") }
        val index = SearchIndex(listOf(QuestionBank("1", "性能样本", questions)))
        val queries = listOf("第39182题 植物光合作用的原理和过程", "光合作用的原礼", "天王星")
        repeat(30) { index.search(queries[it % queries.size]) }
        val samples = List(90) { run ->
            val start = System.nanoTime()
            index.search(queries[run % queries.size])
            (System.nanoTime() - start) / 1_000_000.0
        }.sorted()
        println("50,000 questions, warm JVM search p50=${samples[44]} ms, p95=${samples[85]} ms")
        assertEquals("答案39182", index.search(queries.first()).first().question.answer)
    }
}
