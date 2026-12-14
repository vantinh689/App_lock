package com.kidguard.app.core.security

import java.util.Locale

/**
 * Normalizes and matches browser / Custom-Tab / WebView URLs against user-configured
 * domain, subdomain, and URL-path rules (e.g. `tiktok.com`, `youtube.com/shorts`, `facebook.com/reel`).
 */
object WebLinkMatcher {

    private val SCHEME_PREFIX_REGEX = Regex("^[a-z][a-z0-9+.-]*://", RegexOption.IGNORE_CASE)

    private val URL_OR_DOMAIN_TOKEN_REGEX = Regex(
        """(?<![a-z0-9._%+@-])(?:https?://)?(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,24}(?::\d{1,5})?(?:/[^\s"'<>)\]]*)?""",
        RegexOption.IGNORE_CASE
    )

    data class ParsedUrlCandidate(
        val host: String,
        val pathAndQuery: String
    )

    /**
     * Canonicalizes a user-supplied link or domain rule:
     * - `https://www.tiktok.com/` -> `tiktok.com`
     * - `https://m.facebook.com/reel/` -> `facebook.com/reel`
     * - `youtube.com/shorts` -> `youtube.com/shorts`
     */
    fun normalizeRuleEntry(rawInput: String): String {
        var cleaned = rawInput.trim().lowercase(Locale.US)
        if (cleaned.isEmpty()) return ""

        cleaned = cleaned.replace(SCHEME_PREFIX_REGEX, "")
        cleaned = cleaned.substringBefore('#')

        while (cleaned.startsWith("*.") || cleaned.startsWith(".")) {
            cleaned = cleaned.removePrefix("*.").removePrefix(".")
        }

        val slashIdx = cleaned.indexOf('/')
        val rawHost = (if (slashIdx >= 0) cleaned.substring(0, slashIdx) else cleaned)
            .substringAfterLast('@')
            .substringBefore(':')
            .trim('.')
        val rawPath = if (slashIdx >= 0) cleaned.substring(slashIdx).trimEnd('/') else ""

        if (!isValidDomainHost(rawHost)) return ""

        val canonicalHost = stripCommonWebSubdomainPrefix(rawHost)
        return if (rawPath.isNotEmpty() && rawPath != "/") {
            "$canonicalHost$rawPath"
        } else {
            canonicalHost
        }
    }

    fun looksLikeUrlOrDomain(rawText: String): Boolean {
        if (rawText.isBlank()) return false
        return parseCandidates(rawText).isNotEmpty()
    }

    /**
     * Checks whether [rawUrlOrText] matches any rule in [normalizedRules].
     * Returns the matched rule string, or `null` if allowed.
     */
    fun findMatchedRule(
        rawUrlOrText: String,
        normalizedRules: Set<String>
    ): String? {
        if (rawUrlOrText.isBlank() || normalizedRules.isEmpty()) return null
        val candidates = parseCandidates(rawUrlOrText)
        if (candidates.isEmpty()) return null

        for (candidate in candidates) {
            for (rule in normalizedRules) {
                if (rule.isNotEmpty() && matchesRule(candidate, rule)) {
                    return rule
                }
            }
        }
        return null
    }

    private fun matchesRule(candidate: ParsedUrlCandidate, rule: String): Boolean {
        val slashIdx = rule.indexOf('/')
        if (slashIdx > 0) {
            val ruleHost = rule.substring(0, slashIdx)
            val rulePath = rule.substring(slashIdx) // e.g. "/shorts" or "/reel"
            if (!isHostOrSubdomain(candidate.host, ruleHost)) return false

            val candidatePath = candidate.pathAndQuery
            if (!candidatePath.startsWith(rulePath)) return false

            // Ensure boundary match so `/reel` matches `/reel`, `/reel/123`, `/reel?id=1`
            // (and `/reels` if rule is `/reel`? Wait: check boundary `/`, `?`, `&`, or end)
            if (candidatePath.length == rulePath.length) return true
            val nextChar = candidatePath[rulePath.length]
            return nextChar == '/' || nextChar == '?' || nextChar == '&'
        }

        return isHostOrSubdomain(candidate.host, rule)
    }

    private fun isHostOrSubdomain(candidateHost: String, targetDomain: String): Boolean {
        if (candidateHost.isEmpty() || targetDomain.isEmpty()) return false
        return candidateHost == targetDomain || candidateHost.endsWith(".$targetDomain")
    }

    private fun stripCommonWebSubdomainPrefix(host: String): String {
        val dotCount = host.count { it == '.' }
        if (dotCount < 2) return host
        return when {
            host.startsWith("www.") -> host.removePrefix("www.")
            host.startsWith("m.") -> host.removePrefix("m.")
            host.startsWith("mobile.") -> host.removePrefix("mobile.")
            else -> host
        }
    }

    private fun isValidDomainHost(host: String): Boolean {
        if (host.length < 4 || !host.contains('.')) return false
        val labels = host.split('.')
        if (labels.size < 2) return false
        val tld = labels.last()
        if (tld.length !in 2..24 || !tld.all { it in 'a'..'z' }) return false
        return labels.all { label ->
            label.isNotEmpty() &&
                label.first().isLetterOrDigit() &&
                label.last().isLetterOrDigit() &&
                label.all { ch -> ch in 'a'..'z' || ch in '0'..'9' || ch == '-' }
        }
    }

    fun parseUrlCandidates(rawText: String): List<ParsedUrlCandidate> {
        if (rawText.isBlank()) return emptyList()
        return parseCandidates(rawText)
    }

    private fun parseCandidates(rawText: String): List<ParsedUrlCandidate> {
        val results = ArrayList<ParsedUrlCandidate>(4)
        for (match in URL_OR_DOMAIN_TOKEN_REGEX.findAll(rawText)) {
            val token = match.value
                .trim()
                .trimEnd('.', ',', ';', ':', ')', ']', '>', '\'', '"')
                .lowercase(Locale.US)
            if (token.isEmpty()) continue

            val withoutScheme = token.replace(SCHEME_PREFIX_REGEX, "").substringBefore('#')
            val slashIdx = withoutScheme.indexOf('/')
            val queryIdx = withoutScheme.indexOf('?')
            val splitIdx = when {
                slashIdx >= 0 && queryIdx >= 0 -> minOf(slashIdx, queryIdx)
                slashIdx >= 0 -> slashIdx
                queryIdx >= 0 -> queryIdx
                else -> -1
            }

            val authority = if (splitIdx >= 0) withoutScheme.substring(0, splitIdx) else withoutScheme
            val pathAndQuery = if (splitIdx >= 0) withoutScheme.substring(splitIdx).trimEnd('/') else ""
            val host = authority.substringAfterLast('@').substringBefore(':').trim('.')

            if (isValidDomainHost(host)) {
                results.add(
                    ParsedUrlCandidate(
                        host = host,
                        pathAndQuery = pathAndQuery
                    )
                )
            }
        }
        return results
    }
}
