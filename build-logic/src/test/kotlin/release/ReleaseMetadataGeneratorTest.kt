package release

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.util.HexFormat

class ReleaseMetadataGeneratorTest {
    @get:Rule
    val files = TemporaryFolder()

    private val version = ApkVersion(versionCode = 1, versionName = "0.1.0", minSdk = 26)
    private val apk get() = files.root.toPath().resolve("sekari.apk")
    private val notesDirectory get() = files.root.toPath().resolve("releases")
    private val notes get() = notesDirectory.resolve("0.1.0.md")

    @Test
    fun readsTheEntireApkAndKeepsOrderedChangesAndUtcDate() {
        val bytes = ByteArray(1024 * 1024 + 1) { it.toByte() }
        bytes[bytes.lastIndex] = 0xff.toByte()
        Files.write(apk, bytes)
        Files.createDirectory(notesDirectory)
        Files.writeString(notes, "  - 서재에 등록  \r\n\r\n-   보유 범위 확인\r\n")

        val result = generateReleaseMetadata(
            version = version,
            apk = apk,
            notesDirectory = notesDirectory,
            generatedAt = Instant.parse("2026-01-01T00:30:00+09:00"),
        )

        assertEquals(1, result.versionCode)
        assertEquals("0.1.0", result.versionName)
        assertEquals(26, result.minSdk)
        assertEquals(LocalDate.of(2025, 12, 31), result.releaseDate)
        assertEquals(listOf("서재에 등록", "보유 범위 확인"), result.changes)
        assertEquals(bytes.size.toLong(), result.apkSizeBytes)
        assertEquals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), result.apkSha256)
    }

    @Test
    fun usesTheValidatedPrereleaseVersionToSelectItsOwnNotes() {
        val fingerprint = "ab".repeat(32)
        val prerelease = validateRelease(
            tag = "v0.2.0-beta.1",
            certificateOutput = "V2 Signer: certificate SHA-256 digest: $fingerprint",
            expectedCertificateSha256 = fingerprint,
            badging = "package: name='io.github.sekari' versionCode='2' versionName='0.2.0-beta.1'\nminSdkVersion:'28'",
            previousUpdateJson = """{"versionCode":1}""",
        )
        Files.writeString(apk, "abc")
        Files.createDirectory(notesDirectory)
        Files.writeString(notes, "- 정식 버전")
        Files.writeString(notesDirectory.resolve("0.2.0-beta.1.md"), "- 미리 보기")

        val result = generateReleaseMetadata(prerelease, apk, notesDirectory)

        assertEquals(2, result.versionCode)
        assertEquals("0.2.0-beta.1", result.versionName)
        assertEquals(28, result.minSdk)
        assertEquals(listOf("미리 보기"), result.changes)
        assertEquals(3L, result.apkSizeBytes)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", result.apkSha256)
    }

    @Test
    fun rejectsMissingAndEmptyApks() {
        Files.createDirectory(notesDirectory)
        Files.writeString(notes, "- 변경 사항")
        assertThrows(NoSuchFileException::class.java) { generateReleaseMetadata(version, apk, notesDirectory) }

        Files.createFile(apk)
        assertThrows(IllegalArgumentException::class.java) { generateReleaseMetadata(version, apk, notesDirectory) }
    }

    @Test
    fun rejectsMissingEmptyOrMalformedNotes() {
        Files.writeString(apk, "apk")
        Files.createDirectory(notesDirectory)
        Files.writeString(notesDirectory.resolve("0.2.0.md"), "- 다른 버전")
        assertThrows(NoSuchFileException::class.java) { generateReleaseMetadata(version, apk, notesDirectory) }

        for (text in listOf("", " \n\t", "- ", "- 정상 항목\n잘못된 항목", "* 별표", "-\t탭")) {
            Files.writeString(notes, text)
            assertThrows(text, IllegalArgumentException::class.java) {
                generateReleaseMetadata(version, apk, notesDirectory)
            }
        }
    }
}
