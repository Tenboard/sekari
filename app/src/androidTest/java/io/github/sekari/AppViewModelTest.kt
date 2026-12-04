package io.github.sekari

import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sekari.ui.AppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppViewModelTest {
    @Test
    fun completingAnOlderMessageKeepsTheNewMessageWithTheSameText() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[AppViewModel::class.java]
                val text = "작품 1개를 서재에서 삭제했어요."
                model.notify(text)
                val first = requireNotNull(model.message.value)
                model.notify(text)
                val second = requireNotNull(model.message.value)

                assertNotEquals(first.id, second.id)
                model.clearMessage(first)
                assertEquals(second, model.message.value)
                model.clearMessage(second)
                assertNull(model.message.value)
            }
        }
    }
}
