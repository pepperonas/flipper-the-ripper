package io.celox.flipperripper.domain.repository

/** Follows short links to where they actually lead. */
interface LinkRepository {
    /**
     * The link [url] leads to: a short link (`share.google/…`, `bit.ly/…`) is followed, and a Google
     * page that only points at something (an Images result) is unwrapped. Any other link, and any link
     * that cannot be followed right now, comes back unchanged — expanding is a refinement, never a
     * reason to fail.
     */
    suspend fun expand(url: String): String
}
