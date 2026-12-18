package io.github.sekari.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class AppUpdateInfoParserTest {
    private val sha256 = "ab".repeat(32)
    private val fields = mapOf(
        "versionCode" to "2",
        "versionName" to "\"0.2.0\"",
        "minSdk" to "26",
        "releaseDate" to "\"2028-02-29\"",
        "changes" to """["\"서재\" 탭 개선", "경로 A\\B 표시"]""",
        "apkSizeBytes" to "2147483648",
        "apkSha256" to "\"$sha256\"",
    )

    @Test
    fun readsAllFieldsWithoutLosingChangeOrderOrLargeApkSize() {
        assertEquals(
            AppUpdateInfo(
                versionCode = 2,
                versionName = "0.2.0",
                minSdk = 26,
                releaseDate = LocalDate.of(2028, 2, 29),
                changes = listOf("\"서재\" 탭 개선", "경로 A\\B 표시"),
                apkSizeBytes = 2_147_483_648L,
                apkSha256 = sha256,
            ),
            parseAppUpdateInfoOrNull(fields.asJson()),
        )
    }

    @Test
    fun acceptsPrereleaseHigherMinSdkAndAdditionalFields() {
        val prerelease = fields + mapOf(
            "versionName" to "\"0.2.0-beta.1\"",
            "minSdk" to "38",
            "extra" to """{"values":[true,null,-1.5e2]}""",
        )
        val info = requireNotNull(parseAppUpdateInfoOrNull(prerelease.asJson()))

        assertEquals("0.2.0-beta.1", info.versionName)
        assertEquals(38, info.minSdk)
    }

    @Test
    fun rejectsMalformedJsonAndNonObjectRoots() {
        val json = fields.asJson()
        for (invalid in listOf("", "null", "[]", "{}", json.dropLast(1), "$json{}")) {
            assertNull(invalid, parseAppUpdateInfoOrNull(invalid))
        }
        assertInvalidValues("extra", """{"changes":[broken]}""")
    }

    @Test
    fun rejectsRawControlCharactersButPreservesEscapedTextAndJsonWhitespace() {
        assertInvalidValues("changes", "[\"줄\n바꿈\"]", "[\"탭\t문자\"]", "[\"널\u0000문자\"]")

        val escaped = fields + ("changes" to """["\"서재\"\n개선", "A\tB\\"]""")
        val json = escaped.asJson().replace(", ", ",\r\n\t")
        val info = requireNotNull(parseAppUpdateInfoOrNull(json))
        assertEquals(listOf("\"서재\"\n개선", "A\tB\\"), info.changes)
    }

    @Test
    fun requiresEveryFieldAndRejectsNull() {
        for (field in fields.keys) {
            assertNull(field, parseAppUpdateInfoOrNull((fields - field).asJson()))
            assertInvalidValues(field, "null")
        }
    }

    @Test
    fun rejectsNonPositiveNonIntegerAndOverflowingNumbers() {
        for (field in listOf("versionCode", "minSdk", "apkSizeBytes")) {
            assertInvalidValues(field, "0", "-1", "1.0", "1e0", "01", "+1", "\"1\"", "true", "[]", "{}")
        }
        assertInvalidValues("versionCode", "2147483648")
        assertInvalidValues("minSdk", "2147483648")
        assertInvalidValues("apkSizeBytes", "9223372036854775808")
    }

    @Test
    fun requiresTheVersionNameFormatUsedByTheReleaseTask() {
        assertInvalidValues(
            "versionName",
            "123",
            "\"\"",
            "\"v0.2.0\"",
            "\"0.2\"",
            "\"0.2.0-beta..1\"",
            "\"0.2.0/path\"",
        )
    }

    @Test
    fun requiresAnIsoCalendarDate() {
        assertInvalidValues("releaseDate", "20280229", "\"2027-02-29\"", "\"2028-2-9\"", "\"2028-02-29T12:00Z\"")
    }

    @Test
    fun requiresANonEmptyListOfNonBlankStrings() {
        assertInvalidValues("changes", "\"text\"", "[]", "[\" \"]", "[\"정상\",null]", "[1]", "[false]", "[{}]")
    }

    @Test
    fun requiresExactly64LowercaseHexDigits() {
        assertInvalidValues(
            "apkSha256",
            "\"${sha256.dropLast(1)}\"",
            "\"${sha256}0\"",
            "\"${sha256.uppercase()}\"",
            "\"${"g".repeat(64)}\"",
        )
    }

    private fun assertInvalidValues(
        field: String,
        vararg values: String,
    ) {
        for (value in values) {
            val json = (fields + (field to value)).asJson()
            assertNull("$field = $value", parseAppUpdateInfoOrNull(json))
        }
    }

    // 잘못된 숫자 표기까지 그대로 전달하기 위해 값을 JSON 원문으로 조립합니다.
    private fun Map<String, String>.asJson(): String =
        entries.joinToString(prefix = "{", postfix = "}") { (key, value) -> "\"$key\": $value" }
}
