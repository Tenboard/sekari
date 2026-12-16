package release

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseValidationTest {
    private val sha256 = "ab".repeat(32)
    private val certificate = "V2 Signer: certificate SHA-256 digest: $sha256\n"

    @Test
    fun acceptsFirstReleaseWithOneMatchingCertificate() {
        val version = validate(
            certificateOutput = "V2 Signer: certificate DN: CN=Test\r\n" +
                certificate.trimEnd() + " \r\nV2 Signer: certificate SHA-1 digest: other\r\n",
            expectedSha256 = "  " + List(32) { "AB" }.joinToString(":") + "  ",
        )

        assertEquals(ApkVersion(versionCode = 1, versionName = "0.1.0", minSdk = 26), version)
    }

    @Test
    fun acceptsHigherPrereleaseCodeAndLegacySdkLabel() {
        val version = validate(
            tag = "v0.2.0-beta.1",
            badging = badging(code = 2, name = "0.2.0-beta.1", sdk = "sdkVersion:'28'"),
            previousUpdateJson = """{"versionCode":1,"versionName":"0.1.0"}""",
        )

        assertEquals(ApkVersion(versionCode = 2, versionName = "0.2.0-beta.1", minSdk = 28), version)
    }

    @Test
    fun rejectsMissingWrongOrMultipleCertificateDigests() {
        val invalid = listOf(
            "",
            certificate.replace(sha256, sha256.dropLast(1)),
            certificate.replace(sha256, "cd".repeat(32)),
            certificate + certificate,
        )
        for (output in invalid) {
            assertThrows(output, IllegalArgumentException::class.java) { validate(certificateOutput = output) }
        }
        assertThrows(IllegalArgumentException::class.java) { validate(expectedSha256 = "") }
    }

    @Test
    fun rejectsOtherAppsAndDebuggableApks() {
        assertThrows(IllegalArgumentException::class.java) { validate(badging = badging(appId = "io.github.other")) }
        assertThrows(IllegalArgumentException::class.java) { validate(badging = badging() + "application-debuggable\r\n") }
    }

    @Test
    fun rejectsMissingOrInvalidApkMetadata() {
        val invalid = listOf(
            "",
            "minSdkVersion:'26'",
            badging(sdk = ""),
            badging(sdk = "minSdkVersion:'0'"),
            badging(code = 0),
            badging().replace("versionCode='1'", "versionCode='2147483648'"),
        )
        for (output in invalid) {
            assertThrows(output, IllegalArgumentException::class.java) { validate(badging = output) }
        }
    }

    @Test
    fun rejectsMismatchedTagsAndMalformedVersionsEvenWhenNamesMatch() {
        assertThrows(IllegalArgumentException::class.java) { validate(tag = "v0.2.0") }
        for (name in listOf("preview", "0.1", "0.1.0-", "0.1.0-beta..1")) {
            assertThrows(name, IllegalArgumentException::class.java) {
                validate(tag = "v$name", badging = badging(name = name))
            }
        }
    }

    @Test
    fun rejectsSameOrLowerVersionCode() {
        for (previousCode in listOf(1, 2)) {
            assertThrows(IllegalArgumentException::class.java) {
                validate(previousUpdateJson = """{"versionCode":$previousCode}""")
            }
        }
    }

    @Test
    fun rejectsInvalidPreviousReleaseInsteadOfTreatingItAsFirstRelease() {
        val invalidCodes = listOf("0", "-1", "false", "null", "\"1\"", "1.0", "1e0", "01", "+1", "[]", "{}")
        val invalidJson = listOf("", "bad", "[]", "{}", """{"versionCode":1""") +
            invalidCodes.map { """{"versionCode":$it}""" }
        for (json in invalidJson) {
            assertThrows(json, IllegalArgumentException::class.java) {
                validate(badging = badging(code = 2), previousUpdateJson = json)
            }
        }
    }

    @Test
    fun rejectsMalformedLiteralsEvenWhenThePreviousVersionCodeIsValid() {
        val invalid = listOf(
            """{"versionCode":1,"versionName":0.1.0}""",
            """{"versionCode":1,"changes":[broken]}""",
            """{"versionCode":1,"extra":{"size":01}}""",
        )
        for (json in invalid) {
            assertThrows(json, IllegalArgumentException::class.java) {
                validate(badging = badging(code = 2), previousUpdateJson = json)
            }
        }
    }

    @Test
    fun acceptsValidAdditionalFieldsInThePreviousRelease() {
        val version = validate(
            badging = badging(code = 2),
            previousUpdateJson = """{"versionCode":1,"extra":["0.1.0",null,true,false,{"ratio":-1.4e+5}]}""",
        )

        assertEquals(2, version.versionCode)
    }

    private fun validate(
        tag: String = "v0.1.0",
        certificateOutput: String = certificate,
        expectedSha256: String = sha256,
        badging: String = badging(),
        previousUpdateJson: String? = null,
    ) = validateRelease(
        tag = tag,
        certificateOutput = certificateOutput,
        expectedCertificateSha256 = expectedSha256,
        badging = badging,
        previousUpdateJson = previousUpdateJson,
    )

    private fun badging(
        code: Int = 1,
        name: String = "0.1.0",
        appId: String = "io.github.sekari",
        sdk: String = "minSdkVersion:'26'",
    ) = "package: name='$appId' versionCode='$code' versionName='$name' platformBuildVersionCode='37'\n" +
        "$sdk\ntargetSdkVersion:'37'\n"
}
