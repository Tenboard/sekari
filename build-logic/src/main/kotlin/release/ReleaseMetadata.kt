package release

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.time.LocalDate

@OptIn(ExperimentalSerializationApi::class)
private val releaseJson = Json {
    prettyPrint = true
    prettyPrintIndent = "  "
}

internal data class ReleaseMetadata(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
    val releaseDate: LocalDate,
    val changes: List<String>,
    val apkSizeBytes: Long,
    val apkSha256: String,
) {
    fun toJson(): String {
        val manifest = buildJsonObject {
            put("versionCode", versionCode)
            put("versionName", versionName)
            put("minSdk", minSdk)
            put("releaseDate", releaseDate.toString())
            putJsonArray("changes") {
                changes.forEach { add(it) }
            }
            put("apkSizeBytes", apkSizeBytes)
            put("apkSha256", apkSha256)
        }
        return releaseJson.encodeToString(manifest) + "\n"
    }
}
