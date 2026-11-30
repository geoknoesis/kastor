// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.explanation

import com.geoknoesis.kastor.ontoquality.QualityReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor

/**
 * v0.3: enriches a [QualityReport] with LLM-generated explanations.
 * Implementations live in optional modules (e.g. `:tools:onto-quality-llm-koog`).
 */
public fun interface QualityExplanationEnricher {
    public suspend fun enrich(
        report: QualityReport,
        options: ExplanationOptions,
    ): ExplainedQualityReport

    /** Java-friendly blocking entrypoint wrapping [enrich] with default [ExplanationOptions]. */
    public fun enrichBlocking(report: QualityReport): ExplainedQualityReport =
        Companion.enrichBlocking(this, report)

    /** Java-friendly blocking entrypoint wrapping [enrich]. */
    public fun enrichBlocking(
        report: QualityReport,
        options: ExplanationOptions,
    ): ExplainedQualityReport = Companion.enrichBlocking(this, report, options)

    /** Java-friendly asynchronous entrypoint wrapping [enrich] with default [ExplanationOptions]. */
    public fun enrichAsync(report: QualityReport): CompletableFuture<ExplainedQualityReport> =
        Companion.enrichAsync(this, report)

    /** Java-friendly asynchronous entrypoint wrapping [enrich]. */
    public fun enrichAsync(
        report: QualityReport,
        options: ExplanationOptions,
    ): CompletableFuture<ExplainedQualityReport> = Companion.enrichAsync(this, report, options)

    /** Java-friendly asynchronous entrypoint wrapping [enrich] on an optional [executor]. */
    public fun enrichAsync(
        report: QualityReport,
        options: ExplanationOptions,
        executor: Executor?,
    ): CompletableFuture<ExplainedQualityReport> = Companion.enrichAsync(this, report, options, executor)

    public companion object {
        /** Java-friendly blocking entrypoint wrapping [enrich]. */
        @JvmStatic
        @JvmOverloads
        public fun enrichBlocking(
            enricher: QualityExplanationEnricher,
            report: QualityReport,
            options: ExplanationOptions = ExplanationOptions(),
        ): ExplainedQualityReport = runBlocking { enricher.enrich(report, options) }

        /**
         * Java-friendly asynchronous entrypoint wrapping [enrich] in a [CompletableFuture].
         * Cancelling the returned future cancels the underlying coroutine.
         */
        @JvmStatic
        @JvmOverloads
        public fun enrichAsync(
            enricher: QualityExplanationEnricher,
            report: QualityReport,
            options: ExplanationOptions = ExplanationOptions(),
            executor: Executor? = null,
        ): CompletableFuture<ExplainedQualityReport> {
            val future = CompletableFuture<ExplainedQualityReport>()
            val dispatcher = executor?.asCoroutineDispatcher() ?: Dispatchers.IO
            val job = CoroutineScope(SupervisorJob() + dispatcher).launch {
                try {
                    future.complete(enricher.enrich(report, options))
                } catch (e: Throwable) {
                    future.completeExceptionally(e)
                }
            }
            future.whenComplete { _, _ ->
                if (future.isCancelled) job.cancel()
            }
            return future
        }
    }
}

public suspend fun QualityExplanationEnricher.enrich(report: QualityReport): ExplainedQualityReport =
    enrich(report, ExplanationOptions())
