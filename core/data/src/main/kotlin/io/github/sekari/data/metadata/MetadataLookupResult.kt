package io.github.sekari.data.metadata

sealed interface MetadataLookupResult {
    data class Success(
        val result: WorkMetadataResult,
    ) : MetadataLookupResult

    data class RequiresWebView(
        val target: KakaoPageTarget,
    ) : MetadataLookupResult

    sealed interface Failure : MetadataLookupResult {
        data class Fetch(
            val failure: HtmlFetchResult.Failure,
        ) : Failure

        data class Parse(
            val reason: MetadataParseFailureReason,
        ) : Failure

        data class Resolve(
            val reason: KakaoPageResolveFailureReason,
        ) : Failure
    }
}
