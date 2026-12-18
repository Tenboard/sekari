package release

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GenerateReleaseMetadataTaskTest {
    @get:Rule
    val files = TemporaryFolder()

    private lateinit var task: GenerateReleaseMetadataTask
    private val output get() = files.root.resolve("update.json")

    @Before
    fun setUp() {
        val project = ProjectBuilder.builder().withProjectDir(files.root).build()
        val fingerprint = "ab".repeat(32)
        val notes = files.newFolder("releases")
        notes.resolve("0.2.0.md").writeText("- 서재 정렬 개선\n")
        val apkFile = files.newFile("sekari.apk")
        apkFile.writeText("abc")

        task = project.tasks.register("generateReleaseMetadata", GenerateReleaseMetadataTask::class.java).get()
        task.tag.set("v0.2.0")
        task.expectedCertificateSha256.set(fingerprint)
        task.certificateOutput.set("V2 Signer: certificate SHA-256 digest: $fingerprint")
        task.badging.set("package: name='io.github.sekari' versionCode='2' versionName='0.2.0'\nminSdkVersion:'26'")
        task.apk.set(apkFile)
        task.notesDirectory.set(notes)
        task.outputFile.set(output)
    }

    @Test
    fun writesMetadataWhenThereIsNoPreviousRelease() {
        task.generate()

        val result = Json.parseToJsonElement(output.readText()).jsonObject
        assertEquals("0.2.0", result.getValue("versionName").jsonPrimitive.content)
        val changes = result.getValue("changes").jsonArray
        assertEquals("서재 정렬 개선", changes.single().jsonPrimitive.content)
        assertEquals("3", result.getValue("apkSizeBytes").jsonPrimitive.content)
    }

    @Test
    fun acceptsExactly64KiBOfUtf8AndPreservesItWhenOneMoreByteIsAdded() {
        val notes = files.root.resolve("releases/0.2.0.md")
        notes.writeText("""- "서재" 경로 A\B""")
        task.generate()

        // 한글과 JSON 이스케이프를 포함한 실제 출력에서 남은 바이트만큼 채웁니다.
        notes.appendText("a".repeat(65_536 - output.length().toInt()))
        task.generate()
        assertEquals(65_536L, output.length())
        val accepted = output.readText()

        notes.appendText("a")
        val error = assertThrows(IllegalArgumentException::class.java) { task.generate() }
        assertTrue(error.message.orEmpty().contains("65537"))
        assertEquals(accepted, output.readText())
    }

    @Test
    fun refusesToWriteWhenVersionCodeHasNotIncreased() {
        task.previousUpdateJson.set("""{"versionCode":2}""")

        assertThrows(IllegalArgumentException::class.java) { task.generate() }
        assertFalse(output.exists())
    }

    @Test
    fun leavesExistingMetadataIntactWhenValidationFails() {
        output.writeText("previous output")
        task.expectedCertificateSha256.set("cd".repeat(32))

        assertThrows(IllegalArgumentException::class.java) { task.generate() }
        assertEquals("previous output", output.readText())
    }
}
