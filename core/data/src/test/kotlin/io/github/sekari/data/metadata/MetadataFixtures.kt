package io.github.sekari.data.metadata

internal object MetadataFixtures {
    val kakaoBridgeUrl: String
        get() = text("kakao-bridge-final-url.txt").trimEnd()

    fun bytes(name: String): ByteArray {
        val path = "/metadata/synthetic/$name"
        return checkNotNull(javaClass.getResourceAsStream(path)) { "Missing fixture: $path" }.use { it.readBytes() }
    }

    fun text(name: String): String = bytes(name).decodeToString(throwOnInvalidSequence = true)
}
