package release

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

// AppUpdateRepositoryImpl에서 허용하는 update.json의 최대 크기입니다.
private const val MAX_UPDATE_BYTES = 64 * 1024

@UntrackedTask(because = "Each release must be validated and dated in UTC at execution time.")
abstract class GenerateReleaseMetadataTask : DefaultTask() {
    @get:Input
    abstract val tag: Property<String>

    @get:Input
    abstract val expectedCertificateSha256: Property<String>

    @get:Input
    abstract val certificateOutput: Property<String>

    @get:Input
    abstract val badging: Property<String>

    @get:Input
    @get:Optional
    abstract val previousUpdateJson: Property<String>

    @get:InputFile
    abstract val apk: RegularFileProperty

    @get:InputDirectory
    abstract val notesDirectory: DirectoryProperty

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun generate() {
        val version = validateRelease(
            tag = tag.get(),
            certificateOutput = certificateOutput.get(),
            expectedCertificateSha256 = expectedCertificateSha256.get(),
            badging = badging.get(),
            previousUpdateJson = previousUpdateJson.orNull,
        )
        val metadata = generateReleaseMetadata(
            version = version,
            apk = apk.get().asFile.toPath(),
            notesDirectory = notesDirectory.get().asFile.toPath(),
        )
        val bytes = metadata.toJson().encodeToByteArray()
        require(bytes.size <= MAX_UPDATE_BYTES) {
            "update.json is ${bytes.size} bytes and exceeds the $MAX_UPDATE_BYTES-byte limit. " +
                "Shorten releases/${version.versionName}.md."
        }
        outputFile.get().asFile.writeBytes(bytes)
    }
}
