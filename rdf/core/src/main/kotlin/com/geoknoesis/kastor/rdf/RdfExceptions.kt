// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf

/**
 * Enhanced error handling for the Kastor RDF API.
 * 
 * This module provides specific exception types for different RDF operations,
 * making debugging and error handling more precise and informative.
 * 
 * ## Error Handling Patterns
 * 
 * Kastor uses a consistent error handling strategy:
 * 
 * 1. **Technical Failures** → Exceptions ([RdfQueryException], [RdfTransactionException], etc.)
 *    - Operations that can fail due to technical issues (parsing, network, I/O)
 *    - Examples: SPARQL query execution, transaction operations
 *    - Always include context (query strings, operation details) for debugging
 * 
 * 2. **Semantic Failures** → Sealed Results (`ValidationResult`)
 *    - Operations that can fail semantically but are expected outcomes
 *    - Examples: SHACL validation (violations are data issues, not technical errors)
 *    - Use sealed classes to represent success/failure states
 * 
 * 3. **Operations That Should Never Fail** → Direct Return Types
 *    - Operations that are guaranteed to succeed in normal operation
 *    - Examples: Getting graph size, checking if repository is closed
 *    - May throw exceptions only in exceptional circumstances (e.g., repository closed)
 * 
 * ## Best Practices
 * 
 * - Always catch specific exception types when possible
 * - Use [RdfException.errorCode] for programmatic error handling
 * - Use [RdfQueryException.query] to access the failed query string
 * - Use [RdfException.context] for additional debugging information
 * - Consider using [com.geoknoesis.kastor.rdf.selectOrNull] or [com.geoknoesis.kastor.rdf.selectResult] for
 *   functional error handling
 *
 * ## Java callers and I/O failures
 *
 * [RdfException] extends [RuntimeException]: it is unchecked, for Java as for Kotlin, so a Java caller needs no
 * `catch` or `throws` for it and can catch it, or any subclass, by type around any call. The public entry points still
 * list it with `@Throws` as documentation (the parse functions of [Rdf], the query, update and transaction methods of
 * [SparqlQueryable], [SparqlMutable] and [RdfRepository], [ProviderRegistry.create], the [RdfProvider] parse and
 * serialize methods, and the `rdf-holon` operations).
 *
 * Failures to *read* input are [java.io.IOException]s, not [RdfException]s: an [java.io.InputStream] that fails, a
 * missing file, and every URL-loading failure - network errors, and Kastor's own [RdfAddressRefusedException],
 * [RdfHttpStatusException], [RdfLoadTimeoutException] and [RdfInputTooLargeException]. The functions that read a
 * stream, a file or a URL declare both. So `catch (e: RdfException)` sees every Kastor processing failure, and
 * `catch (e: java.io.IOException)` every failure to obtain the input.
 *
 * ## Error Codes
 * 
 * All exceptions include an [errorCode] property for programmatic error handling.
 * See [RdfErrorCode] for a complete list of error codes.
 */

/**
 * Base exception class for all RDF-related errors.
 * 
 * All RDF exceptions provide additional context through the [context] property
 * to aid in debugging and error recovery, and an [errorCode] for programmatic error handling.
 */
public sealed class RdfException(
    message: String,
    public val errorCode: RdfErrorCode = RdfErrorCode.UNKNOWN_ERROR,
    cause: Throwable? = null,
) : RuntimeException(message, cause) {
    /**
     * Additional context for debugging.
     * Subclasses should populate this with relevant information (query strings, bindings, etc.).
     */
    public open val context: Map<String, Any>? = null
}

/**
 * The open base of the [RdfException] hierarchy for exceptions defined outside core, in Kastor extension modules
 * (such as `HolonException` in `rdf-holon`) or in applications. [RdfException] is sealed, so its other subclasses are
 * core's own; an extension subclasses this one, so `catch (e: RdfException)` sees its failures as well.
 *
 * A subclass passes its own [errorCode] when one of [RdfErrorCode] fits, and otherwise keeps
 * [RdfErrorCode.EXTENSION_ERROR]; it identifies its failures more precisely with its own type and properties.
 * Like every [RdfException] it is unchecked; an extension module lists it with `@Throws` on the functions that throw
 * it, as documentation for Java callers.
 *
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to [RdfErrorCode.EXTENSION_ERROR])
 * @param cause The underlying exception that caused this error
 */
public open class RdfExtensionException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.EXTENSION_ERROR,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when SPARQL query operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to QUERY_EXECUTION_ERROR)
 * @param query The SPARQL query that failed (if available)
 * @param bindings Variable bindings at the time of failure (if available)
 * @param cause The underlying exception that caused this error
 */
public class RdfQueryException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.QUERY_EXECUTION_ERROR,
    public val query: String? = null,
    public val bindings: Map<String, RdfTerm>? = null,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause) {
    public override val context: Map<String, Any>? = buildMap {
        put("errorCode", errorCode.code)
        query?.let { put("query", it) }
        bindings?.let { put("bindings", it) }
    }
}

/**
 * Exception thrown when transaction operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to TRANSACTION_COMMIT_FAILED)
 * @param cause The underlying exception that caused this error
 */
public class RdfTransactionException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.TRANSACTION_COMMIT_FAILED,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when provider operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to [RdfErrorCode.PROVIDER_NOT_SUPPORTED])
 * @param cause The underlying exception that caused this error
 */
public class RdfProviderException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.PROVIDER_NOT_SUPPORTED,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when validation operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to VALIDATION_FAILED)
 * @param cause The underlying exception that caused this error
 */
public class RdfValidationException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.VALIDATION_FAILED,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Detailed parsing error information including line/column context when available.
 * 
 * This data class captures parsing error details that help developers debug
 * malformed RDF files by providing precise location information.
 * 
 * @param message Human-readable error message
 * @param line Line number where the error occurred (1-based, null if unknown)
 * @param column Column number where the error occurred (1-based, null if unknown)
 * @param snippet Code snippet around the error location (null if unavailable)
 * @param format The RDF format being parsed
 * @param cause The underlying exception that caused this error
 */
public class ParseErrorDetails(
    public val message: String,
    public val line: Int? = null,
    public val column: Int? = null,
    public val snippet: String? = null,
    public val format: String,
    public val cause: Throwable? = null,
) {
    public fun copy(
        message: String = this.message,
        line: Int? = this.line,
        column: Int? = this.column,
        snippet: String? = this.snippet,
        format: String = this.format,
        cause: Throwable? = this.cause,
    ): ParseErrorDetails = ParseErrorDetails(
        message = message,
        line = line,
        column = column,
        snippet = snippet,
        format = format,
        cause = cause,
    )

    public override fun equals(other: Any?): Boolean =
        this === other || (
            other is ParseErrorDetails &&
                message == other.message &&
                line == other.line &&
                column == other.column &&
                snippet == other.snippet &&
                format == other.format &&
                cause == other.cause
            )

    public override fun hashCode(): Int =
        java.util.Objects.hash(message, line, column, snippet, format, cause)

    public override fun toString(): String = buildString {
        append("Parse error in $format")
        if (line != null) append(" at line $line")
        if (column != null) append(", column $column")
        append(": $message")
        if (snippet != null) append("\nSnippet: $snippet")
    }
}

/**
 * Exception thrown when data format operations fail.
 * 
 * This is a sealed class that can represent different types of format-related errors:
 * - [ParseError] - Detailed parsing errors with line/column context
 * - [UnsupportedFormat] - Format not supported by any provider
 */
public sealed class RdfFormatException(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.FORMAT_SERIALIZATION_ERROR,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause) {
    /**
     * Detailed parsing error with line/column context.
     */
    public class ParseError(
        public val parseError: ParseErrorDetails,
    ) : RdfFormatException(parseError.toString(), RdfErrorCode.FORMAT_PARSE_ERROR, parseError.cause) {
        public override val context: Map<String, Any>? = buildMap {
            put("errorCode", errorCode.code)
            put("format", parseError.format)
            parseError.line?.let { put("line", it) }
            parseError.column?.let { put("column", it) }
            parseError.snippet?.let { put("snippet", it) }
        }

        public override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is ParseError) return false
            return parseError == other.parseError
        }

        public override fun hashCode(): Int = parseError.hashCode()

        public override fun toString(): String = "RdfFormatException.ParseError(parseError=$parseError)"
    }

    /**
     * Format is not supported by any available provider.
     */
    public class UnsupportedFormat(
        public val format: String,
        public val availableFormats: List<String>,
    ) : RdfFormatException(
        "Unsupported format: $format. Available: ${availableFormats.joinToString()}",
        RdfErrorCode.FORMAT_UNSUPPORTED,
    ) {
        public override val context: Map<String, Any>? = mapOf(
            "errorCode" to errorCode.code,
            "format" to format,
            "availableFormats" to availableFormats,
        )

        public override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is UnsupportedFormat) return false
            return format == other.format && availableFormats == other.availableFormats
        }

        public override fun hashCode(): Int = 31 * format.hashCode() + availableFormats.hashCode()

        public override fun toString(): String =
            "RdfFormatException.UnsupportedFormat(format=$format, availableFormats=$availableFormats)"
    }

    /**
     * Generic format exception for backward compatibility.
     * Prefer using [ParseError] or [UnsupportedFormat] when possible.
     */
    public class Generic @JvmOverloads public constructor(
        message: String,
        errorCode: RdfErrorCode = RdfErrorCode.FORMAT_SERIALIZATION_ERROR,
        cause: Throwable? = null,
    ) : RdfFormatException(message, errorCode, cause)
}

/**
 * Exception thrown when repository operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to REPOSITORY_OPERATION_FAILED)
 * @param cause The underlying exception that caused this error
 */
public class RdfRepositoryException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.REPOSITORY_OPERATION_FAILED,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when graph operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to GRAPH_OPERATION_FAILED)
 * @param cause The underlying exception that caused this error
 */
public class RdfGraphException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.GRAPH_OPERATION_FAILED,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when federation operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to FEDERATION_ERROR)
 * @param cause The underlying exception that caused this error
 */
public class RdfFederationException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.FEDERATION_ERROR,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when inference operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to INFERENCE_ERROR)
 * @param cause The underlying exception that caused this error
 */
public class RdfInferenceException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.INFERENCE_ERROR,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)

/**
 * Exception thrown when configuration operations fail.
 * 
 * @param message Human-readable error message
 * @param errorCode Error code for programmatic handling (defaults to CONFIGURATION_INVALID)
 * @param cause The underlying exception that caused this error
 */
public class RdfConfigurationException @JvmOverloads public constructor(
    message: String,
    errorCode: RdfErrorCode = RdfErrorCode.CONFIGURATION_INVALID,
    cause: Throwable? = null,
) : RdfException(message, errorCode, cause)









