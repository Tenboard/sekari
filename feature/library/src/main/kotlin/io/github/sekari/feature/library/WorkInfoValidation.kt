package io.github.sekari.feature.library

import io.github.sekari.data.validation.MAX_SHARE_LENGTH

internal fun workTitleError(title: String): String? = if (title.isBlank()) "제목을 입력해 주세요." else workTitleLengthError(title)

internal fun workTitleLengthError(title: String): String? = if (title.length > 500) "제목은 500자 이내로 입력해 주세요." else null

internal fun workAuthorError(author: String): String? =
    if (author.length > MAX_SHARE_LENGTH) "작가 표시는 ${MAX_SHARE_LENGTH}자 이내로 입력해 주세요." else null
