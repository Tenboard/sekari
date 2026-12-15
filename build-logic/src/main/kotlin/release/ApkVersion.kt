package release

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal data class ApkVersion(
    val versionCode: Int,
    val versionName: String,
    val minSdk: Int,
)

internal fun validateRelease(
    tag: String,
    certificateOutput: String,
    expectedCertificateSha256: String,
    badging: String,
    previousUpdateJson: String?,
): ApkVersion {
    verifyCertificate(certificateOutput, expectedCertificateSha256)
    val apk = readApkVersion(badging)
    require(releaseTag.matches(tag)) { "Expected a version tag such as v0.1.0 or v0.2.0-beta.1" }
    require(tag == "v${apk.versionName}") { "Tag $tag does not match APK versionName ${apk.versionName}" }
    require(apk.versionCode > previousVersionCode(previousUpdateJson)) {
        "APK versionCode must be higher than the previous release"
    }
    return apk
}

private val releaseTag = Regex("""v[0-9]+\.[0-9]+\.[0-9]+(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?""")
private val certificateDigest = Regex(
    """^.+ certificate SHA-256 digest: ([0-9a-fA-F]{64})[ \t]*$""",
    RegexOption.MULTILINE,
)
private val packageInfo = Regex(
    """^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'""",
    RegexOption.MULTILINE,
)
private val sdkInfo = Regex("""^(?:minSdkVersion|sdkVersion):'([0-9]+)'""", RegexOption.MULTILINE)

private fun verifyCertificate(
    output: String,
    expected: String,
) {
    val digest = certificateDigest
        .findAll(output)
        .singleOrNull()
        ?.groupValues
        ?.get(1)
    require(digest.equals(expected.trim().replace(":", ""), ignoreCase = true)) {
        "Signing certificate does not match SEKARI_CERT_SHA256"
    }
}

private fun readApkVersion(badging: String): ApkVersion {
    val info = packageInfo.find(badging)
    val minSdk = sdkInfo
        .find(badging)
        ?.groupValues
        ?.get(1)
        ?.toIntOrNull()
    require(info != null && minSdk != null && minSdk > 0) { "Missing or invalid APK metadata" }
    val (appId, code, versionName) = info.destructured
    require(appId == "io.github.sekari" && "application-debuggable" !in badging.lineSequence()) {
        "Expected a non-debuggable io.github.sekari APK"
    }
    val versionCode = requireNotNull(code.toIntOrNull()) { "Invalid APK versionCode" }
    return ApkVersion(versionCode, versionName, minSdk)
}

private fun previousVersionCode(json: String?): Int {
    if (json == null) return 0
    val previous = Json.parseToJsonElement(json) as? JsonObject
    val value = previous?.get("versionCode") as? JsonPrimitive
    // toIntOrNull alone also accepts non-JSON integer forms such as +1 and 01.
    val text = value?.takeUnless { it.isString }?.content
    val code = text?.toIntOrNull()
    require(code != null && code > 0 && text == code.toString()) { "Invalid versionCode in previous update.json" }
    return code
}
