package io.github.sekari.feature.library

internal fun holdingRangeError(
    startText: String,
    endText: String,
): String? {
    val start = startText.trim()
    val end = endText.trim()
    if (start.isEmpty() && end.isEmpty()) return null
    if (start.isEmpty() || end.isEmpty()) return "시작과 끝 번호를 모두 입력해 주세요."
    if (!start.all { it in '0'..'9' } || !end.all { it in '0'..'9' } ||
        start.toLongOrNull()?.let { it > 0 } != true || end.toLongOrNull()?.let { it > 0 } != true
    ) {
        return "1 이상의 정수 번호를 입력해 주세요."
    }
    if (start.toLong() > end.toLong()) return "끝 번호는 시작 번호보다 작을 수 없어요."
    return null
}
