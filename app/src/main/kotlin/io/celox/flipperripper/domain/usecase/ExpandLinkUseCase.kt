package io.celox.flipperripper.domain.usecase

import io.celox.flipperripper.domain.repository.LinkRepository
import io.celox.flipperripper.domain.util.ParsedUrl
import io.celox.flipperripper.domain.util.UrlParser
import javax.inject.Inject

/**
 * Replaces a short link by where it leads, before anything is shown or saved — so a `share.google`
 * link to a YouTube video gets the YouTube badge and routing, not "Web".
 */
class ExpandLinkUseCase
@Inject
constructor(private val links: LinkRepository) {
    suspend operator fun invoke(parsed: ParsedUrl): ParsedUrl {
        val target = links.expand(parsed.url)
        if (target == parsed.url) return parsed
        val platform = UrlParser.detectPlatform(target) ?: return parsed
        return ParsedUrl(target, platform)
    }
}
