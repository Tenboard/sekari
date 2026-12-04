package io.github.sekari.feature.library.registration

import android.os.Bundle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RegistrationFieldFocusTest {
    @Test
    fun bundleWithoutKeyboardVisibilityRestoresTheFieldWithTheKeyboardHidden() {
        val tag = "registrationTitle"
        val tagOnlyBundle = Bundle().apply { putString("tag", tag) }
        val saver = RegistrationFieldFocus.saver { true }

        val restored = requireNotNull(saver.restore(tagOnlyBundle))
        assertEquals(tag, restored.pendingTag)
        assertEquals(tag, restored.keepKeyboardHiddenFor)
    }
}
