package io.github.sekari.feature.library

import io.github.sekari.data.model.MAX_WORK_TITLE_LENGTH
import io.github.sekari.data.validation.MAX_SHARE_LENGTH

internal fun String.limitedLibrarySearch(): String = take(MAX_WORK_TITLE_LENGTH)

internal fun workTitleError(title: String): String? = if (title.isBlank()) "제목을 입력해 주세요." else workTitleLengthError(title)

internal fun workTitleLengthError(title: String): String? {
    if (title.length <= MAX_WORK_TITLE_LENGTH) return null
    return "제목은 ${MAX_WORK_TITLE_LENGTH}자 이내로 입력해 주세요."
}

internal fun workAuthorError(author: String): String? =
    if (author.length > MAX_SHARE_LENGTH) "작가 표시는 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요." else null
