package io.github.sekari.feature.library.registration

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.coerceIn

internal class RegistrationFormFields(
    private val onEdit: (RegistrationFieldEdit) -> String?,
) {
    private val attached = mutableMapOf<RegistrationTextKey, Field>()

    @Composable
    fun rememberField(
        id: RegistrationTextKey,
        value: String,
    ): TextFieldState =
        key(id) {
            // The ViewModel retains the text across configuration changes. Save only the selection here.
            val editor = rememberSaveable(
                saver = Saver(
                    save = { field -> intArrayOf(field.selection.start, field.selection.end) },
                    restore = { offsets -> TextFieldState(value, TextRange(offsets[0], offsets[1]).coerceIn(0, value.length)) },
                ),
            ) { TextFieldState(value, TextRange.Zero) }
            val field = remember(key1 = editor) { Field(editor, value) }
            SideEffect(key1 = value) {
                if (field.accepted != value) field.accept(value)
            }
            DisposableEffect(
                key1 = this,
                key2 = id,
                key3 = field,
            ) {
                attached[id] = field
                onDispose {
                    if (attached[id] === field) {
                        submit(id, field, editor.text.toString())
                        attached.remove(id)
                    }
                }
            }
            LaunchedEffect(
                key1 = this,
                key2 = id,
                key3 = field,
            ) {
                snapshotFlow { field.replacementVersion to editor.text.toString() }
                    .collect { (_, text) -> submit(id, field, text) }
            }
            editor
        }

    fun read(state: RegistrationUiState): RegistrationFormInput {
        val model = state.textValues()
        return RegistrationFormInput(
            draft = model.mapValues { (id, value) -> attached[id]?.accepted ?: value },
            values = model.mapValues { (id, value) -> attached[id]?.editor?.text?.toString() ?: value },
        )
    }

    fun accept(values: RegistrationTextValues) {
        // Reset can remove rows whose editors are still attached until the next composition.
        for ((id, field) in attached) field.accept(values[id].orEmpty())
    }

    private fun submit(
        id: RegistrationTextKey,
        field: Field,
        text: String,
    ) {
        if (text != field.accepted) onEdit(RegistrationFieldEdit(id, field.accepted, text))?.let(field::accept)
    }

    private class Field(
        val editor: TextFieldState,
        var accepted: String,
    ) {
        var replacementVersion by mutableIntStateOf(0)
            private set

        fun accept(value: String) {
            accepted = value
            if (editor.text.contentEquals(value)) return
            // Retyping the previous text after a reset can otherwise look unchanged to snapshotFlow.
            replacementVersion++
            editor.edit {
                val previous = selection
                replace(0, length, value)
                selection = previous.coerceIn(0, length)
            }
        }
    }
}

@Composable
internal fun rememberRegistrationFormFields(onEdit: (RegistrationFieldEdit) -> String?): RegistrationFormFields {
    val currentEdit by rememberUpdatedState(newValue = onEdit)
    return remember { RegistrationFormFields { currentEdit(it) } }
}
