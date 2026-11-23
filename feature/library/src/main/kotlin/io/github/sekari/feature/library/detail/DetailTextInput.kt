package io.github.sekari.feature.library.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.sekari.data.validation.MAX_SHARE_LENGTH
import io.github.sekari.feature.library.holdingRangeError

internal const val SHARE_LENGTH_ERROR = "링크 또는 공유 내용은 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요."
private const val MAX_NUMBER_LENGTH = 19 // Long.MAX_VALUE in decimal

internal class DetailTextInput(
    private val savedText: MutableState<String>,
    private val rejected: MutableState<Boolean>,
    private val maxLength: Int,
) {
    val text: String get() = savedText.value
    val tooLong: Boolean get() = rejected.value

    fun update(
        value: String,
        onChanged: () -> Unit,
    ) {
        if (value == text) return
        reset(value)
        if (!tooLong) onChanged()
    }

    fun reset(value: String) {
        rejected.value = value.length > maxLength
        if (!tooLong) savedText.value = value
    }
}

@Composable
internal fun rememberDetailTextInput(
    key: Any?,
    maxLength: Int,
    initial: String = "",
): DetailTextInput {
    val text = rememberSaveable(key) { mutableStateOf(initial) }
    val rejected = rememberSaveable(key) { mutableStateOf(false) }
    return remember(text, rejected, maxLength) { DetailTextInput(text, rejected, maxLength) }
}

internal class DetailRangeInput(
    val start: DetailTextInput,
    val end: DetailTextInput,
) {
    val error: String?
        get() = when {
            start.tooLong -> "시작 번호는 ${MAX_NUMBER_LENGTH}자리 이내로 입력해 주세요."
            end.tooLong -> "끝 번호는 ${MAX_NUMBER_LENGTH}자리 이내로 입력해 주세요."
            else -> holdingRangeError(start.text, end.text)
        }

    val numbers: LongRange?
        get() = if (error == null && start.text.isNotBlank()) start.text.trim().toLong()..end.text.trim().toLong() else null
}

@Composable
internal fun rememberDetailRangeInput(
    key: Any?,
    initial: LongRange? = null,
): DetailRangeInput {
    val start = rememberDetailTextInput(
        key = key,
        maxLength = MAX_NUMBER_LENGTH,
        initial = initial?.first?.toString().orEmpty(),
    )
    val end = rememberDetailTextInput(
        key = key,
        maxLength = MAX_NUMBER_LENGTH,
        initial = initial?.last?.toString().orEmpty(),
    )
    return remember(start, end) { DetailRangeInput(start, end) }
}
