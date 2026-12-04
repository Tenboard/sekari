package io.github.sekari.feature.library.registration

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusRequester

internal val LocalRegistrationFieldFocus = staticCompositionLocalOf<RegistrationFieldFocus> { error("Missing registration viewport") }

internal class RegistrationFieldFocus(
    restoredTag: String? = null,
    restoredKeyboardHidden: Boolean = true,
) {
    private var focusedRequester: FocusRequester? = null
    private var focusedTag: String? = null
    var pendingTag by mutableStateOf(restoredTag)
        private set
    var keepKeyboardHiddenFor by mutableStateOf(restoredTag.takeIf { restoredKeyboardHidden })
        private set
    val editingTag: String? get() = focusedTag ?: pendingTag
    val editingCommon: Boolean get() = editingTag == "registrationTitle" || editingTag == "registrationAuthor"

    // A new window can report a hidden IME before its pending focus request has run.
    fun shouldKeepKeyboardHidden(keyboardVisible: Boolean): Boolean =
        if (pendingTag == null) !keyboardVisible else keepKeyboardHiddenFor == pendingTag

    fun prepareRestore(
        tag: String,
        keepKeyboardHidden: Boolean,
    ): Boolean {
        if (focusedTag != null && focusedTag != tag) return false
        keepKeyboardHiddenFor = tag.takeIf { keepKeyboardHidden }
        pendingTag = tag
        return true
    }

    fun restoreIfPending(
        tag: String,
        requester: FocusRequester,
    ) {
        if (pendingTag == tag && requester.requestFocus()) pendingTag = null
    }

    fun onFocusChanged(
        tag: String,
        requester: FocusRequester,
        focused: Boolean,
    ) {
        if (focused) {
            focusedRequester = requester
            focusedTag = tag
            if (keepKeyboardHiddenFor != tag) keepKeyboardHiddenFor = null
            pendingTag = null
        } else if (focusedRequester === requester) {
            focusedRequester = null
            focusedTag = null
            if (pendingTag == null) keepKeyboardHiddenFor = null
        }
    }

    companion object {
        fun saver(keyboardVisible: () -> Boolean): Saver<RegistrationFieldFocus, Bundle> =
            Saver(
                save = { focus ->
                    focus.editingTag?.let { tag ->
                        Bundle().apply {
                            putString("tag", tag)
                            putBoolean("keyboardHidden", focus.shouldKeepKeyboardHidden(keyboardVisible()))
                        }
                    }
                },
                restore = { bundle ->
                    RegistrationFieldFocus(
                        restoredTag = bundle.getString("tag"),
                        restoredKeyboardHidden = bundle.getBoolean("keyboardHidden", true),
                    )
                },
            )
    }
}
