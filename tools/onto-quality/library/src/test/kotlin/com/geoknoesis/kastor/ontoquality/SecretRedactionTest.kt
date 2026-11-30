// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SecretRedactionTest {
    @Test
    fun `long secrets are replaced everywhere, longest first`() {
        val text = "key sk-abcdef-0123456789 and its prefix sk-abcdef-01"
        assertEquals("key *** and its prefix ***", SecretRedaction.redact(text, listOf("sk-abcdef-01", "sk-abcdef-0123456789")))
        assertFalse(SecretRedaction.isShort("12345678"))
        assertTrue(SecretRedaction.isShort("1234567"))
    }

    @Test
    fun `short secrets are replaced only as a whole token in a credential position`() {
        val secrets = listOf("1")
        assertEquals("HTTP 401, 1 of 11 batches, port 11434", SecretRedaction.redact("HTTP 401, 1 of 11 batches, port 11434", secrets))
        assertEquals("Authorization: Bearer ***", SecretRedaction.redact("Authorization: Bearer 1", secrets))
        assertEquals("api-key=*** x-api-key: *** token '***'", SecretRedaction.redact("api-key=1 x-api-key: 1 token '1'", secrets))
        // Not a whole token: 12 is another value.
        assertEquals("key=12", SecretRedaction.redact("key=12", secrets))
    }

    @Test
    fun `URL credentials are always replaced, blank secrets are ignored`() {
        assertEquals("see https://***@host/x and ftp://***@h", SecretRedaction.redact("see https://u:p@host/x and ftp://anonymous@h", listOf("", " ")))
        assertEquals(listOf("u:p", "p", "dTpw"), SecretRedaction.urlCredentials("https://u:p@host/x"))
        assertEquals(listOf("anonymous"), SecretRedaction.urlCredentials("ftp://anonymous@h"))
        assertEquals(emptyList<String>(), SecretRedaction.urlCredentials("https://host/x"))
        assertEquals("no url here", SecretRedaction.redactUrlCredentials("no url here"))
    }

    @Test
    fun `Authorization Basic credentials from URL userinfo are redacted`() {
        val shortCreds = SecretRedaction.urlCredentials("https://u:p@host/x")
        assertEquals("Authorization: Basic *** rejected", SecretRedaction.redact("Authorization: Basic dTpw rejected", shortCreds))

        val longCreds = SecretRedaction.urlCredentials("https://alice:super-secret-pw@host/x")
        val encoded = java.util.Base64.getEncoder().encodeToString("alice:super-secret-pw".toByteArray(Charsets.UTF_8))
        assertTrue(encoded in longCreds)
        assertEquals("Authorization: Basic *** rejected", SecretRedaction.redact("Authorization: Basic $encoded rejected", longCreds))
    }

    @Test
    fun `short secret redaction does not suffer catastrophic backtracking on long whitespace runs`() {
        val pathological = "key" + " ".repeat(50_000) + "unrelated k3y"
        val started = System.nanoTime()
        val redacted = SecretRedaction.redact(pathological, listOf("k3y"))
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertEquals(pathological, redacted)
        assertTrue(elapsedMs < 2_000, "redaction took ${elapsedMs}ms (possible catastrophic backtracking)")
    }

    @Test
    fun `URL-decoded Basic-Auth credentials, extended credential labels, and generic secret patterns are redacted`() {
        val encodedUrl = "https://alice:p%40ss%3A1@proxy.example/v1"
        val creds = SecretRedaction.urlCredentials(encodedUrl)
        val decodedBasic = java.util.Base64.getEncoder().encodeToString("alice:p@ss:1".toByteArray(Charsets.UTF_8))
        assertTrue("alice:p@ss:1" in creds, creds.toString())
        assertTrue("p@ss:1" in creds, creds.toString())
        assertTrue(decodedBasic in creds, creds.toString())
        assertEquals(
            "Proxy-Authorization: Basic *** rejected",
            SecretRedaction.redact("Proxy-Authorization: Basic $decodedBasic rejected", creds),
        )

        val shortSecrets = listOf("s3c")
        assertEquals(
            "x-goog-api-key: *** proxy-authorization: *** cookie=*** set-cookie: *** access_token=*** client_secret: ***",
            SecretRedaction.redact(
                "x-goog-api-key: s3c proxy-authorization: s3c cookie=s3c set-cookie: s3c access_token=s3c client_secret: s3c",
                shortSecrets,
            ),
        )

        val syntheticAws = "AKIA" + "IOSFODNN7EXAMPLE"
        val syntheticPemStart = "-----BEGIN " + "RSA PRIVATE KEY-----"
        val syntheticPemEnd = "-----END " + "RSA PRIVATE KEY-----"
        val genericInput =
            "Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig " +
                "key sk-proj-0123456789abcdef aws $syntheticAws " +
                "$syntheticPemStart\nMIIEowIBAAKCAQEA\n$syntheticPemEnd"
        val scrubbed = SecretRedaction.redact(genericInput, emptyList())
        assertFalse(scrubbed.contains("eyJhbGciOiJIUzI1NiJ9"), scrubbed)
        assertFalse(scrubbed.contains("sk-proj-0123456789abcdef"), scrubbed)
        assertFalse(scrubbed.contains(syntheticAws), scrubbed)
        assertFalse(scrubbed.contains("MIIEowIBAAKCAQEA"), scrubbed)
        assertFalse(scrubbed.contains("PRIVATE KEY"), scrubbed)
    }
}
