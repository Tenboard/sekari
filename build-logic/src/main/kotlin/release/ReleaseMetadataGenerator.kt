package release

import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

internal fun generateReleaseMetadata(
    version: ApkVersion,
    apk: Path,
    notesDirectory: Path,
    generatedAt: Instant = Instant.now(),
): ReleaseMetadata {
    val digest = MessageDigest.getInstance("SHA-256")
    val size = DigestInputStream(Files.newInputStream(apk), digest).use { input ->
        input.copyTo(OutputStream.nullOutputStream(), bufferSize = 1024 * 1024)
    }
    require(size > 0) { "$apk is empty" }

    return ReleaseMetadata(
        versionCode = version.versionCode,
        versionName = version.versionName,
        minSdk = version.minSdk,
        releaseDate = LocalDate.ofInstant(generatedAt, ZoneOffset.UTC),
        changes = readChanges(notesDirectory.resolve("${version.versionName}.md")),
        apkSizeBytes = size,
        apkSha256 = digest.digest().toHexString(),
    )
}

private fun readChanges(path: Path): List<String> {
    val lines = Files.readAllLines(path).map { it.trim() }.filter { it.isNotEmpty() }
    require(lines.isNotEmpty() && lines.all { it.startsWith("- ") }) {
        "$path must contain a Markdown list with one change per line"
    }
    return lines.map { it.removePrefix("- ").trim() }
}
