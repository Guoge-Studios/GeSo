package com.guogestudios.geso

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseCheckTest {
    @Test fun comparesVersionComponentsNumerically() {
        assertEquals("发现新版本 1.10.0", releaseMessage("1.9.9", "v1.10.0"))
        assertEquals("当前版本已是最新", releaseMessage("1.0.0", "v1.0.0"))
        assertEquals("当前版本已是最新", releaseMessage("1.2.0", "v1.1.9"))
    }

    @Test fun answerOrderMovesOnePositionAndKeepsAllComponents() {
        val settings = AnswerSettings()
        assertEquals(AnswerPart.ANSWER.ordinal - 1, settings.move(AnswerPart.ANSWER, -1).order.indexOf(AnswerPart.ANSWER))
        assertEquals(AnswerPart.entries.toSet(), settings.order.toSet())
    }
}
