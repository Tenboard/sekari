package io.github.sekari.data.update

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.format.DateTimeParseException

private val versionNamePattern = Regex("""[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?""")
private val sha256Pattern = Regex("[0-9a-f]{64}")

internal fun parseAppUpdateInfoOrNull(json: String): AppUpdateInfo? {
    if (json.hasRawControlInString()) return null
    val fields = try {
        Json.parseToJsonElement(json) as? JsonObject ?: return null
    } catch (_: SerializationException) {
        return null
    }
    if (!fields.hasValidLiterals()) return null

    val changes = fields["changes"] as? JsonArray ?: return null
    if (changes.isEmpty()) return null

    return AppUpdateInfo(
        versionCode = fields["versionCode"].positiveInt() ?: return null,
        versionName = fields["versionName"].stringValue()?.takeIf(versionNamePattern::matches) ?: return null,
        minSdk = fields["minSdk"].positiveInt() ?: return null,
        releaseDate = fields["releaseDate"].stringValue()?.let(::parseReleaseDate) ?: return null,
        changes = changes.map { it.stringValue()?.takeIf(String::isNotBlank) ?: return null },
        apkSizeBytes = fields["apkSizeBytes"].positiveLong() ?: return null,
        apkSha256 = fields["apkSha256"].stringValue()?.takeIf(sha256Pattern::matches) ?: return null,
    )
}

private fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonElement?.positiveInt(): Int? = positiveLong()?.takeIf { it <= Int.MAX_VALUE }?.toInt()

private fun JsonElement?.positiveLong(): Long? {
    if (this !is JsonPrimitive || isString) return null
    return content.toLongOrNull()?.takeIf { it > 0 }
}

private fun parseReleaseDate(value: String): LocalDate? {
    if (value.length != 10) return null
    return try {
        LocalDate.parse(value)
    } catch (_: DateTimeParseException) {
        null
    }
}

// 파싱 후에는 문자열 안의 실제 줄바꿈과 이스케이프된 \n을 구별할 수 없습니다.
private fun String.hasRawControlInString(): Boolean {
    var inString = false
    var escaped = false
    for (char in this) {
        if (inString && char < ' ') return true
        if (char == '"' && !escaped) inString = !inString
        escaped = char == '\\' && !escaped
    }
    return false
}

// parseToJsonElement는 따옴표가 빠진 0.1.0 등도 JsonPrimitive로 읽으므로 추가 필드까지 검사합니다.
private val jsonLiteral = Regex("""null|true|false|-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?""")

private fun JsonElement.hasValidLiterals(): Boolean =
    when (this) {
        is JsonObject -> values.all { it.hasValidLiterals() }
        is JsonArray -> all { it.hasValidLiterals() }
        is JsonPrimitive -> isString || jsonLiteral.matches(content)
    }
