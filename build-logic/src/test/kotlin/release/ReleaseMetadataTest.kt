package release

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class ReleaseMetadataTest {
    private val metadata = ReleaseMetadata(
        versionCode = 1,
        versionName = "0.1.0",
        minSdk = 26,
        releaseDate = LocalDate.of(2026, 1, 5),
        changes = listOf("서재에 등록", "보유 범위 확인"),
        apkSizeBytes = 2_147_483_648L,
        apkSha256 = "ab".repeat(32),
    )

    @Test
    fun writesAllFieldsInTheExistingUpdateJsonFormat() {
        val expected =
            """
            {
              "versionCode": 1,
              "versionName": "0.1.0",
              "minSdk": 26,
              "releaseDate": "2026-01-05",
              "changes": [
                "서재에 등록",
                "보유 범위 확인"
              ],
              "apkSizeBytes": 2147483648,
              "apkSha256": "${metadata.apkSha256}"
            }
            """.trimIndent() + "\n"

        assertEquals(expected, metadata.toJson())
    }

    @Test
    fun preservesPrereleaseNameAndSpecialCharactersInOrderedChanges() {
        val prerelease = metadata.copy(
            versionName = "0.2.0-beta.1",
            changes = listOf("\"서재\" 탭 개선", "경로 A\\B 표시", "기호 < > & 및 줄바꿈\n지원"),
        )

        val result = Json.parseToJsonElement(prerelease.toJson()).jsonObject

        assertEquals(prerelease.versionName, result.getValue("versionName").jsonPrimitive.content)
        assertEquals(prerelease.changes, result.getValue("changes").jsonArray.map { it.jsonPrimitive.content })
    }
}
