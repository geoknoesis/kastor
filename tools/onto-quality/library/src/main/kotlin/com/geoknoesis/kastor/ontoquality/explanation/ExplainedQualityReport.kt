// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.ontoquality.MarkdownReportOptions
import com.geoknoesis.kastor.ontoquality.QualityReport

/**
 * [QualityReport] plus optional v0.3 LLM explanation annotations.
 *
 * @param failures batches that produced no explanation; [explanations] holds whatever succeeded.
 * @param tokenUsage aggregated LLM token usage across explanation requests, or `null` when unavailable.
 */
public data class ExplainedQualityReport @JvmOverloads public constructor(
    public val report: QualityReport,
    public val explanations: List<FindingExplanation>,
    public val failures: List<ExplanationFailure> = emptyList(),
    public val tokenUsage: TokenUsage? = null,
) {
    public val conforms: Boolean get() = report.conforms

    /** True when v0.3 LLM rows exist (calls succeeded and produced at least one parsed explanation). */
    public val hasLlmExplanations: Boolean get() = explanations.isNotEmpty()

    /** True when at least one batch of findings could not be explained. */
    public val hasExplanationFailures: Boolean get() = failures.isNotEmpty()

    public fun explanationsByRef(): Map<FindingRef, FindingExplanation> =
        explanations.associateBy { it.findingRef }

    /**
     * Plain-text report for terminals. LLM and ontology text is untrusted: C0 / C1 control characters (other
     * than newline and tab) are rendered visibly as `\uXXXX`, so terminal escape sequences cannot execute.
     */
    public fun describeText(): String =
        buildString {
            append(report.describeText())
            if (explanations.isNotEmpty()) {
                appendLine()
                appendLine("=== LLM explanations (advisory; not SHACL entailment) ===")
                for (e in explanations) {
                    appendLine(
                        "[${e.findingRef.hexSha256}] (${sanitizeTerminalText(e.providerKind)} / ${sanitizeTerminalText(e.modelId)})",
                    )
                    appendLine("  ${sanitizeTerminalText(e.summary)}")
                    e.whyItMatters?.let { appendLine("  Why it matters: ${sanitizeTerminalText(it)}") }
                    if (e.suggestedActions.isNotEmpty()) {
                        appendLine("  Suggested actions:")
                        for (a in e.suggestedActions) {
                            appendLine("    - ${sanitizeTerminalText(a)}")
                        }
                    }
                    e.confidenceNote?.let { appendLine("  Note: ${sanitizeTerminalText(it)}") }
                    appendLine()
                }
            }
            if (failures.isNotEmpty()) {
                appendLine("LLM explanation failures: ${failures.sumOf { it.findingRefs.size }} finding(s) not explained")
                for (f in failures) appendLine("  - ${sanitizeTerminalText(f.reason)}")
            }
        }

    public fun describeMarkdown(): String = describeMarkdown(MarkdownReportOptions())

    /**
     * LLM-generated text is untrusted (it may echo prompt-injected ontology content), so every LLM field is
     * rendered as escaped inline text: Markdown punctuation is backslash-escaped, line breaks are collapsed,
     * raw HTML is neutralised and link / image / autolink syntax cannot form.
     */
    public fun describeMarkdown(options: MarkdownReportOptions): String =
        buildString {
            appendLine(report.describeMarkdown(options))
            if (explanations.isNotEmpty()) {
                appendLine()
                appendLine("## LLM explanations *(advisory — not SHACL entailment)*")
                appendLine()
                for (e in explanations) {
                    appendLine(
                        "### `${e.findingRef.hexSha256.take(12)}…` — ${escapeMarkdownInline(e.providerKind)} / " +
                            "`${codeSpanSafe(e.modelId)}`",
                    )
                    appendLine()
                    appendLine(escapeMarkdownInline(e.summary))
                    appendLine()
                    e.whyItMatters?.let {
                        appendLine("**Why it matters:** ${escapeMarkdownInline(it)}")
                        appendLine()
                    }
                    if (e.suggestedActions.isNotEmpty()) {
                        appendLine("**Suggested actions:**")
                        for (a in e.suggestedActions) {
                            appendLine("- ${escapeMarkdownInline(a)}")
                        }
                        appendLine()
                    }
                    e.confidenceNote?.let {
                        appendLine("*${escapeMarkdownInline(it)}*")
                        appendLine()
                    }
                }
            }
            if (failures.isNotEmpty()) {
                appendLine()
                appendLine(
                    "> **LLM explanation failures:** ${failures.sumOf { it.findingRefs.size }} finding(s) not explained.",
                )
                for (f in failures) appendLine("> - ${escapeMarkdownInline(f.reason)}")
                appendLine()
            }
        }
}

private val MARKDOWN_SPECIAL = setOf('\\', '`', '*', '_', '{', '}', '[', ']', '(', ')', '#', '+', '-', '!', '|', '~', '>', '<', '&', '"', '@')

/**
 * Renders untrusted text as a single inline Markdown run: every CommonMark-significant ASCII punctuation
 * character is backslash-escaped (so `[x](y)`, `![x](y)`, `<a>`, `<http://…>`, emphasis and headings cannot
 * form), line breaks and other control characters become spaces, bare-URL autolinks (`http://`, `www.`) are broken
 * and `@` is escaped so GFM does not linkify URLs or e-mail addresses, and bidirectional-text controls are rendered
 * visibly as `\uXXXX` (see [isBidiControl]).
 */
internal fun escapeMarkdownInline(text: String): String {
    val sb = StringBuilder(text.length + 16)
    for (ch in text) {
        when {
            isBidiControl(ch) -> sb.append(visibleEscape(ch))
            ch == '\r' || ch == '\n' || ch == '\u2028' || ch == '\u2029' -> sb.append(' ')
            ch.isISOControl() -> sb.append(' ')
            ch in MARKDOWN_SPECIAL -> sb.append('\\').append(ch)
            else -> sb.append(ch)
        }
    }
    var out = sb.toString()
    out = out.replace("://", ":\\/\\/")
    out = Regex("(?i)www\\.").replace(out) { "${it.value.dropLast(1)}\\." }
    // Ordered-list markers only matter at the start of the run.
    out = Regex("^(\\s*\\d+)([.)])").replace(out) { "${it.groupValues[1]}\\${it.groupValues[2]}" }
    return out
}

/**
 * Makes untrusted text safe to print on a terminal: C0 and C1 control characters (U+0000–U+001F, U+007F–U+009F)
 * other than newline and tab — ESC, CSI, BEL, CR, … — and bidirectional-text controls ([isBidiControl]) are rendered
 * visibly as `\uXXXX`, so ANSI / OSC escape sequences cannot recolour, clear, retitle or overwrite terminal output and
 * bidi overrides cannot visually reorder it.
 */
internal fun sanitizeTerminalText(text: String): String {
    if (text.none(::isUnsafeTerminalChar)) return text
    val sb = StringBuilder(text.length + 16)
    for (ch in text) {
        if (isUnsafeTerminalChar(ch)) sb.append(visibleEscape(ch)) else sb.append(ch)
    }
    return sb.toString()
}

private fun isUnsafeTerminalChar(ch: Char): Boolean = (ch.isISOControl() && ch != '\n' && ch != '\t') || isBidiControl(ch)

/**
 * Unicode bidirectional formatting characters that can reorder how surrounding text is displayed ("Trojan Source"):
 * embeddings and overrides U+202A–U+202E, isolates U+2066–U+2069, and the implicit marks LRM U+200E, RLM U+200F
 * and ALM U+061C.
 */
internal fun isBidiControl(ch: Char): Boolean =
    ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' || ch == '\u200E' || ch == '\u200F' || ch == '\u061C'

private fun visibleEscape(ch: Char): String = "\\u" + "%04X".format(ch.code)

/** Code spans cannot contain backticks, line breaks or bidi controls; strip them. */
private fun codeSpanSafe(text: String): String = text.filter { it != '`' && !it.isISOControl() && !isBidiControl(it) }
