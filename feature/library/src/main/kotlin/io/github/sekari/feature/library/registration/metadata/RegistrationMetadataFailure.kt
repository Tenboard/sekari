package io.github.sekari.feature.library.registration.metadata

import io.github.sekari.data.metadata.HtmlFetchFailureReason
import io.github.sekari.data.metadata.KakaoPageResolveFailureReason
import io.github.sekari.data.metadata.MetadataLookupResult
import io.github.sekari.data.metadata.MetadataParseFailureReason

internal fun MetadataLookupResult.Failure.metadataFailureMessage(): String =
    when (this) {
        is MetadataLookupResult.Failure.Fetch -> {
            when (failure.reason) {
                HtmlFetchFailureReason.TIMEOUT -> "정보를 불러오는 시간이 초과됐어요."

                HtmlFetchFailureReason.NETWORK_ERROR -> "인터넷 연결을 확인해 주세요."

                HtmlFetchFailureReason.AUTHENTICATION_REQUIRED,
                HtmlFetchFailureReason.ACCESS_DENIED,
                -> "로그인이나 접근 제한으로 작품 정보를 확인하지 못했어요."

                HtmlFetchFailureReason.RATE_LIMITED -> "사이트에서 요청을 제한했어요."

                HtmlFetchFailureReason.REDIRECT_FAILED,
                HtmlFetchFailureReason.TOO_MANY_REDIRECTS,
                HtmlFetchFailureReason.INVALID_URL,
                -> "작품 주소로 이동하지 못했어요. 링크를 확인해 주세요."

                HtmlFetchFailureReason.UNSUPPORTED_URL -> "이 링크에서는 작품 정보를 불러올 수 없어요."

                HtmlFetchFailureReason.RESPONSE_TOO_LARGE -> "페이지가 너무 커서 작품 정보를 확인하지 못했어요."

                else -> "웹페이지에서 작품 정보를 확인하지 못했어요."
            }
        }

        is MetadataLookupResult.Failure.Parse -> {
            when (reason) {
                MetadataParseFailureReason.BLOCKED_PAGE -> "로그인이나 접근 제한으로 작품 정보를 확인하지 못했어요."
                MetadataParseFailureReason.INVALID_PAGE -> "작품 상세 페이지를 확인하지 못했어요. 링크를 확인해 주세요."
                MetadataParseFailureReason.METADATA_UNAVAILABLE -> "이 페이지에서 작품 정보를 찾지 못했어요."
                MetadataParseFailureReason.CONTENT_TOO_LARGE -> "페이지가 너무 커서 작품 정보를 확인하지 못했어요."
            }
        }

        is MetadataLookupResult.Failure.Resolve -> {
            when (reason) {
                KakaoPageResolveFailureReason.UNSUPPORTED_LINK -> "지원하는 카카오페이지 작품 링크를 확인해 주세요."
                KakaoPageResolveFailureReason.BLOCKED_PAGE -> "로그인이나 접근 제한으로 작품 정보를 확인하지 못했어요."
                KakaoPageResolveFailureReason.UNVERIFIED_TARGET -> "작품 주소를 확인하지 못했어요."
                KakaoPageResolveFailureReason.FETCH_FAILED -> "웹페이지에서 작품 정보를 확인하지 못했어요."
            }
        }
    }

internal fun KakaoWebViewResult.Failure.metadataFailureMessage(): String =
    when (reason) {
        KakaoWebViewFailureReason.TIMEOUT -> {
            "정보를 불러오는 시간이 초과됐어요."
        }

        KakaoWebViewFailureReason.UNAVAILABLE -> {
            "웹페이지를 열지 못했어요."
        }

        KakaoWebViewFailureReason.NETWORK_ERROR -> {
            "인터넷 연결을 확인해 주세요."
        }

        KakaoWebViewFailureReason.AUTHENTICATION_OR_BLOCK -> {
            "로그인이나 접근 제한으로 작품 정보를 확인하지 못했어요."
        }

        KakaoWebViewFailureReason.HTTP_ERROR -> {
            when (httpStatusCode) {
                401, 403 -> "로그인이나 접근 제한으로 작품 정보를 확인하지 못했어요."
                429 -> "사이트에서 요청을 제한했어요."
                else -> "웹페이지를 열지 못했어요."
            }
        }

        KakaoWebViewFailureReason.UNSUPPORTED_NAVIGATION,
        KakaoWebViewFailureReason.UNSUPPORTED_RESOURCE,
        -> {
            "지원하지 않는 주소로 이동해 조회를 중단했어요."
        }

        else -> {
            "웹페이지에서 작품 정보를 확인하지 못했어요."
        }
    }
