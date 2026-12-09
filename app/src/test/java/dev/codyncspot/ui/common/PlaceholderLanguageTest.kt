package dev.codyncspot.ui.common

import android.widget.TextView
import dev.codyncspot.model.BotDot
import dev.codyncspot.model.BotStatus
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PlaceholderLanguageTest {
    @Test
    fun statusesUseTraditionalChineseForTextAndAccessibility() {
        val label = Placeholders.statusLabels.create(RuntimeEnvironment.getApplication())
        val words = listOf("閒置", "工作中", "需要你", "失敗", "未知狀態")
        BotStatus.entries.zip(words).forEach { (status, word) ->
            label.bind(status)
            assertEquals(word, (label.view as TextView).text.toString())
            assertEquals(word, label.view.contentDescription)
        }
    }

    @Test
    fun dotsUseTraditionalChineseForAccessibility() {
        val dot = Placeholders.dots.create(RuntimeEnvironment.getApplication())
        val words = listOf("未讀", "失敗", "需要你")
        BotDot.entries.zip(words).forEach { (state, word) ->
            dot.bind(state)
            assertEquals(word, dot.view.contentDescription)
        }
    }
}
