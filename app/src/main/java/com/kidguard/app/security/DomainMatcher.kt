package com.kidguard.app.security

import java.util.Locale

object DomainMatcher {

    private val SCHEME_PREFIX_REGEX = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)
    private val URL_OR_DOMAIN_TOKEN_REGEX = Regex(
        """(?<![a-z0-9._%+@-])(?:https?://)?(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}(?::\d{1,5})?(?:/[^\s"'<>)\]]*)?""",
        RegexOption.IGNORE_CASE
    )

    private data class ParsedCandidate(
        val rawNormalized: String,
        val host: String,
        val pathAndQuery: String
    )

    fun normalizeDomainEntry(raw: String): String {
        var cleaned = raw.trim().lowercase(Locale.US)
        if (cleaned.isEmpty()) return ""
        cleaned = cleaned.replace(SCHEME_PREFIX_REGEX, "")
        while (cleaned.startsWith("*.") || cleaned.startsWith(".")) {
            cleaned = cleaned.removePrefix("*.").removePrefix(".")
        }
        if (cleaned.startsWith("www.") && cleaned.count { it == '.' } >= 2) {
            cleaned = cleaned.removePrefix("www.")
        }
        cleaned = cleaned.trimEnd('/')
        return cleaned
    }

    fun extractCandidateHostsAndUrls(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        return parseCandidates(rawText).map { it.rawNormalized }.distinct()
    }

    fun looksLikeUrlOrDomain(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return parseCandidates(rawText).isNotEmpty()
    }

    fun findMatchedBlockedDomain(rawText: String, blockedDomains: Set<String>): String? {
        if (rawText.isBlank() || blockedDomains.isEmpty()) return null
        val candidates = parseCandidates(rawText)
        if (candidates.isEmpty()) return null

        val normalizedEntries = blockedDomains
            .map { normalizeDomainEntry(it) }
            .filter { it.isNotEmpty() }

        for (candidate in candidates) {
            for (entry in normalizedEntries) {
                if (matchesEntry(candidate, entry)) {
                    return entry
                }
            }
        }
        return null
    }

    private fun matchesEntry(candidate: ParsedCandidate, normalizedEntry: String): Boolean {
        val slashIdx = normalizedEntry.indexOf('/')
        if (slashIdx > 0) {
            val entryHost = normalizedEntry.substring(0, slashIdx).substringBefore(':')
            val entryPath = normalizedEntry.substring(slashIdx)
            val hostMatches = isHostOrSubdomain(candidate.host, entryHost)
            return hostMatches && candidate.pathAndQuery.startsWith(entryPath)
        }

        if (normalizedEntry.contains('.')) {
            val entryHost = normalizedEntry.substringBefore(':')
            return isHostOrSubdomain(candidate.host, entryHost)
        }

        // Single-word keyword entry without TLD: match exact host label to avoid substring false positives
        return candidate.host.split('.').any { it == normalizedEntry }
    }

    private fun isHostOrSubdomain(candidateHost: String, targetDomain: String): Boolean {
        if (candidateHost.isEmpty() || targetDomain.isEmpty()) return false
        return candidateHost == targetDomain || candidateHost.endsWith(".$targetDomain")
    }

    private fun parseCandidates(rawText: String): List<ParsedCandidate> {
        val results = ArrayList<ParsedCandidate>(4)
        for (match in URL_OR_DOMAIN_TOKEN_REGEX.findAll(rawText)) {
            val token = match.value
                .trim()
                .trimEnd('.', ',', ';', ':', ')', ']', '>', '\'', '"')
                .lowercase(Locale.US)
            if (token.isEmpty()) continue

            val withoutScheme = token.replace(SCHEME_PREFIX_REGEX, "")
            val slashIdx = withoutScheme.indexOf('/')
            val queryIdx = withoutScheme.indexOf('?')
            val splitIdx = when {
                slashIdx >= 0 && queryIdx >= 0 -> minOf(slashIdx, queryIdx)
                slashIdx >= 0 -> slashIdx
                queryIdx >= 0 -> queryIdx
                else -> -1
            }

            val authority = if (splitIdx >= 0) withoutScheme.substring(0, splitIdx) else withoutScheme
            val pathAndQuery = if (splitIdx >= 0) withoutScheme.substring(splitIdx) else ""
            val hostWithPort = authority.substringAfterLast('@')
            val host = hostWithPort.substringBefore(':').trim('.')

            if (host.contains('.') && host.length >= 4) {
                results.add(
                    ParsedCandidate(
                        rawNormalized = host + pathAndQuery,
                        host = host,
                        pathAndQuery = pathAndQuery
                    )
                )
            }
        }
        return results
    }
}
