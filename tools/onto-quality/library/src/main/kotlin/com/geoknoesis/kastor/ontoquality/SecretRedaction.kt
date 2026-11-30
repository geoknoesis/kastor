// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality

import java.io.ByteArrayOutputStream
import java.util.Base64

/**
 * Replaces secrets (API keys, URL credentials, generic bearer/cloud/PEM tokens) by `***` in text that is printed,
 * stored, or sent to an external LLM: failure reasons, error messages, stack traces, and outbound prompts.
 *
 * - The credentials of every URL (`scheme://user:password@host`) are replaced, whatever they are.
 * - A secret of at least [MIN_SUBSTRING_SECRET_LENGTH] characters is replaced wherever it occurs.
 * - A shorter secret would mangle unrelated text (with the key `1`, "HTTP 401" would become "HTTP 40***" and every
 *   count would change), so it is replaced only where it stands as a whole token in a **credential position**: after
 *   a credential label (`Authorization`, `Proxy-Authorization`, `Bearer`, `Basic`, `x-api-key`, `x-goog-api-key`,
 *   `api_key`, `access_token`, `client_secret`, `cookie`, `set-cookie`, `key`, `token`, `secret`, `password`),
 *   optionally separated by `:` or `=` and quotes.
 * - Built-in generic secret patterns (`Bearer ...`, `sk-...`, AWS `AKIA...`/`ASIA...`, PEM private keys) are
 *   redacted even when not passed explicitly in `secrets`.
 */
public object SecretRedaction {
    /** Shortest secret that is replaced as a substring; shorter ones only in credential positions. */
    public const val MIN_SUBSTRING_SECRET_LENGTH: Int = 8

    public const val MASK: String = "***"

    /** `scheme://user:password@host` in running text; the credentials are group 2. */
    private val URL_CREDENTIALS = Regex("([A-Za-z][A-Za-z0-9+.\\-]*://)([^/\\s?#]*)@")

    private const val CREDENTIAL_LABEL =
        "(?i)(\\b(?:authorization|proxy-authorization|bearer|basic|x-api-key|x-goog-api-key|api[-_ ]?key|apikey|" +
            "access[-_ ]?token|refresh[-_ ]?token|client[-_ ]?secret|set-cookie|cookie|key|token|secret|password|passwd|pwd)\\b" +
            "[\"']?(?:\\s++provided)?(?:\\s*+[:=])?\\s*+(?:(?:bearer|basic)\\s++)?[\"']?)"

    private const val TOKEN_END = "(?![\\p{L}\\p{N}_\\-])"

    private val GENERIC_BEARER = Regex("(?i)(\\bBearer\\s++)([A-Za-z0-9._~+/=-]{8,})")
    private val GENERIC_SK = Regex("\\bsk-(?:proj-|ant-)?[A-Za-z0-9_\\-]{8,}\\b")
    private val GENERIC_AWS_KEY = Regex("\\b(?:AKIA|ASIA)[0-9A-Z]{16}\\b")
    private val GENERIC_PEM_BLOCK = Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----")
    private val GENERIC_PEM_HEADER = Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----")

    /** Whether [secret] is too short to be replaced as a substring. */
    @JvmStatic
    public fun isShort(secret: String): Boolean = secret.length < MIN_SUBSTRING_SECRET_LENGTH

    /** [text] with the user name and password of every URL replaced by `***` (the part between `://` and `@`). */
    @JvmStatic
    public fun redactUrlCredentials(text: String): String =
        if (!text.contains("://")) text else URL_CREDENTIALS.replace(text) { "${it.groupValues[1]}$MASK@" }

    /**
     * Redacts well-known generic credential formats (`Bearer <token>`, `sk-...`, AWS `AKIA...` access keys,
     * and PEM private key blocks/headers) even when the concrete secret was not supplied in a secret list.
     */
    @JvmStatic
    public fun redactGenericSecrets(text: String): String {
        var out = GENERIC_PEM_BLOCK.replace(text, MASK)
        out = GENERIC_PEM_HEADER.replace(out, MASK)
        out = GENERIC_BEARER.replace(out) { "${it.groupValues[1]}$MASK" }
        out = GENERIC_SK.replace(out, MASK)
        out = GENERIC_AWS_KEY.replace(out, MASK)
        return out
    }

    /**
     * The credentials of [url] (`user:password`, the password alone, and `Base64(user:password)` for HTTP Basic
     * auth when a colon is present — in both raw and percent-decoded forms), or nothing when it has none.
     */
    @JvmStatic
    public fun urlCredentials(url: String?): List<String> {
        val rawUserInfo = url?.let { URL_CREDENTIALS.find(it) }?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }
            ?: return emptyList()
        val decodedUserInfo = percentDecode(rawUserInfo)
        val out = LinkedHashSet<String>()
        addUserInfoVariants(rawUserInfo, out)
        if (decodedUserInfo != rawUserInfo) {
            addUserInfoVariants(decodedUserInfo, out)
        }
        return out.toList()
    }

    private fun addUserInfoVariants(userInfo: String, out: MutableSet<String>) {
        if (userInfo.isNotBlank()) out.add(userInfo)
        val password = userInfo.substringAfter(':', "")
        if (password.isNotBlank()) out.add(password)
        if (':' in userInfo) {
            val basic = Base64.getEncoder().encodeToString(userInfo.toByteArray(Charsets.UTF_8))
            if (basic.isNotBlank()) out.add(basic)
        }
    }

    /** RFC 3986 percent-decoding (preserves `+`, leaves malformed `%` escapes untouched). */
    private fun percentDecode(input: String): String {
        if ('%' !in input) return input
        val bytes = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            if (input[i] == '%' && i + 2 < input.length) {
                val hi = Character.digit(input[i + 1], 16)
                val lo = Character.digit(input[i + 2], 16)
                if (hi >= 0 && lo >= 0) {
                    bytes.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            val cp = input.codePointAt(i)
            val ch = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8)
            bytes.write(ch)
            i += Character.charCount(cp)
        }
        return bytes.toString(Charsets.UTF_8)
    }

    /**
     * [text] without URL credentials, without [secrets] (see the class description for short secrets), and
     * without generic leaked tokens ([redactGenericSecrets]). Longer secrets are replaced first, so a secret
     * that contains another is replaced as a whole.
     */
    @JvmStatic
    public fun redact(text: String, secrets: Collection<String>): String {
        var out = redactUrlCredentials(text)
        for (secret in secrets.filter { it.isNotBlank() }.distinct().sortedByDescending { it.length }) {
            if (!out.contains(secret)) continue
            out =
                if (isShort(secret)) {
                    Regex(CREDENTIAL_LABEL + Regex.escape(secret) + TOKEN_END).replace(out) { "${it.groupValues[1]}$MASK" }
                } else {
                    out.replace(secret, MASK)
                }
        }
        return redactGenericSecrets(out)
    }
}
