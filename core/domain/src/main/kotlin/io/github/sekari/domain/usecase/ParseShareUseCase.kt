package io.github.sekari.domain.usecase

import io.github.sekari.data.model.ParsedShare
import io.github.sekari.data.share.parseShareInput
import javax.inject.Inject

class ParseShareUseCase @Inject constructor() {
    operator fun invoke(text: String): ParsedShare = parseShareInput(text)
}
