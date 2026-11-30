// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.benchmarks.shacl.era

import com.geoknoesis.kastor.rdf.Rdf
import com.geoknoesis.kastor.rdf.RdfFormat
import com.geoknoesis.kastor.rdf.RdfGraph
import com.geoknoesis.kastor.rdf.serialize
import com.geoknoesis.kastor.rdf.shacl.ShaclValidation
import com.geoknoesis.kastor.rdf.shacl.ValidationConfig
import com.geoknoesis.kastor.rdf.shacl.ValidationProfile
import com.geoknoesis.kastor.rdf.shacl.toShaclValidationReportRdf
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.PrintStream
import java.io.UncheckedIOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.system.exitProcess

/** Exit status: the report was written. */
internal const val EXIT_OK = 0

/** Exit status: the data or shapes file could not be parsed as Turtle. */
internal const val EXIT_INPUT_ERROR = 2

/** Exit status: wrong number of arguments, or an input file that does not exist or is not a regular file. */
internal const val EXIT_USAGE = 4

/** Exit status: validation failed unexpectedly or the report could not be written. */
internal const val EXIT_RUNTIME_ERROR = 5

internal const val USAGE = "Usage: shacl-era-cli <data.ttl> <shapes.ttl> <report.ttl>"

/**
 * CLI compatible with [ERA-SHACL-Benchmark](https://github.com/oeg-upm/ERA-SHACL-Benchmark):
 *
 * ```
 * <data.ttl> <shapes.ttl> <report.ttl>
 * Load time: <seconds>
 * Validation time: <seconds>
 * ```
 *
 * Standard output contains exactly those two lines (ERA `run_benchmark.sh` parses them; see this module's
 * README). Seconds are printed with microsecond resolution (six decimals).
 *
 * **Timing:** **Load time** covers parsing both the data graph and the shapes graph (all input RDF loading).
 * **Validation time** is the full `validate(data, shapes)` call (shape compilation + execution). Writing the
 * report file is outside both timers.
 *
 * **Exit status** (same convention as `onto-qa`): 0 success; 2 an input could not be parsed; 4 usage error (wrong
 * arguments, missing input file); 5 runtime error (validation failure, truncated results, report not writable, internal error). Errors
 * are one sanitised line on stderr (`shacl-era-cli: …`), never a stack trace.
 */
fun main(args: Array<String>) {
  exitProcess(runEraCli(args.toList(), System.out, System.err))
}

/** Runs the CLI and returns its exit status instead of exiting. */
internal fun runEraCli(
  args: List<String>,
  out: PrintStream,
  err: PrintStream,
  benchmark: (dataPath: String, shapesPath: String, reportPath: String, out: PrintStream) -> Unit = ::runEraBenchmark,
): Int {
  if (args.size != 3) {
    err.println(USAGE)
    return EXIT_USAGE
  }
  return try {
    benchmark(args[0], args[1], args[2], out)
    EXIT_OK
  } catch (e: EraCliException) {
    err.println("shacl-era-cli: ${sanitize(e.message)}")
    e.status
  } catch (e: Throwable) {
    // Errors as well (OutOfMemoryError, StackOverflowError): one line and a status, never a stack trace.
    try {
      err.println("shacl-era-cli: internal error: ${e.javaClass.simpleName}: ${sanitize(e.message)}")
    } catch (_: Throwable) {
      // Nothing more can be reported (for example no memory left to build the message); the status still tells.
    }
    EXIT_RUNTIME_ERROR
  }
}

/** A failure with its exit [status]; the message is sanitised when printed. */
internal class EraCliException(val status: Int, message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun runEraBenchmark(dataPath: String, shapesPath: String, reportPath: String, out: PrintStream) {
  val loadStart = System.nanoTime()
  val data = loadTurtle(dataPath, "data")
  val shapes = loadTurtle(shapesPath, "shapes")
  out.println("Load time: ${formatSeconds(System.nanoTime() - loadStart)}")

  val validator = ShaclValidation.validator(eraValidationConfig())
  val valStart = System.nanoTime()
  val report =
      try {
        validator.validate(data, shapes)
      } catch (e: Exception) {
        throw EraCliException(EXIT_RUNTIME_ERROR, "validation failed: ${e.javaClass.simpleName}: ${e.message}", e)
      }
  out.println("Validation time: ${formatSeconds(System.nanoTime() - valStart)}")
  // Never write a partial report: the comparison with other engines counts results.
  if (report.violationsTruncated) {
    throw EraCliException(EXIT_RUNTIME_ERROR, "the validator returned only ${report.violations.size} of its results; no report written")
  }

  val ttl = report.toShaclValidationReportRdf().serialize(RdfFormat.TURTLE)
  try {
    writeReport(Path.of(reportPath), ttl)
  } catch (e: IOException) {
    throw EraCliException(EXIT_RUNTIME_ERROR, "failed to write report $reportPath: ${e.message}", e)
  } catch (e: InvalidPathException) {
    throw EraCliException(EXIT_USAGE, "invalid report path: ${e.message}", e)
  }
}

/**
 * The engine settings of the benchmark: the native engine, SHACL Core, and no cap on the results. The library
 * default `maxViolations` of 1,000 would cut the report of a typical ERA workload, while the other engines of the
 * comparison report every result, so result counts and conformance would not be comparable.
 */
internal fun eraValidationConfig(): ValidationConfig =
    ValidationConfig(
        profile = ValidationProfile.SHACL_CORE,
        providerId = "kastor",
        parallelValidation = false,
        maxViolations = Int.MAX_VALUE,
    )

/**
 * Writes [text] as UTF-8 to a temporary file next to [target] and moves it over [target], so a failed run leaves an
 * existing report untouched instead of truncated, and the platform charset never changes the bytes. The temporary
 * file is created like any new file (`Files.createTempFile` would make it owner-only, 0600 on POSIX), so the report
 * gets the default permissions of the directory and the umask.
 */
internal fun writeReport(target: Path, text: String) {
  val absolute = target.toAbsolutePath()
  val temp = createSibling(absolute)
  try {
    Files.writeString(temp, text, Charsets.UTF_8)
    try {
      Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
      Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING)
    }
  } finally {
    Files.deleteIfExists(temp)
  }
}

/** A new, empty file with a unique name next to [target], with default permissions. */
private fun createSibling(target: Path): Path {
  val prefix = "." + target.fileName.toString().take(32) + "."
  while (true) {
    val candidate = target.resolveSibling(prefix + java.util.UUID.randomUUID() + ".tmp")
    try {
      return Files.createFile(candidate)
    } catch (_: java.nio.file.FileAlreadyExistsException) {
      // Taken by someone else: try another name.
    }
  }
}

private fun loadTurtle(path: String, role: String): RdfGraph {
  if (!File(path).isFile) throw EraCliException(EXIT_USAGE, "$role file not found or not a regular file: $path")
  return try {
    File(path).inputStream().use { parseTurtleStream(it, role, path) }
  } catch (e: EraCliException) {
    throw e
  } catch (e: IOException) {
    throw EraCliException(EXIT_RUNTIME_ERROR, "failed to read $role file $path: ${e.message}", e)
  }
}

internal fun parseTurtleStream(source: InputStream, role: String, path: String): RdfGraph {
  val stream = IoTrackingInputStream(source)
  return try {
    Rdf.parseFromInputStream(stream, "TURTLE", File(path).absoluteFile.toURI().toString())
  } catch (e: Exception) {
    // A parser reports a read that failed half-way like a syntax error; the file could not be read, which is a
    // runtime failure, not an error in its content.
    val failure = stream.failure ?: (e as? IOException) ?: (e as? UncheckedIOException)
    if (failure != null) throw EraCliException(EXIT_RUNTIME_ERROR, "failed to read $role file $path: ${failure.message}", e)
    throw EraCliException(EXIT_INPUT_ERROR, "failed to parse $role file $path as Turtle: ${e.message}", e)
  }
}

/** Remembers an [IOException] raised while reading, so a read failure is not reported as a syntax error. */
private class IoTrackingInputStream(delegate: InputStream) : FilterInputStream(delegate) {
  var failure: IOException? = null
    private set

  override fun read(): Int =
      try {
        super.read()
      } catch (e: IOException) {
        failure = e
        throw e
      }

  override fun read(b: ByteArray, off: Int, len: Int): Int =
      try {
        super.read(b, off, len)
      } catch (e: IOException) {
        failure = e
        throw e
      }
}

/** Nanoseconds as decimal seconds with six fractional digits (locale-independent `.` separator). */
internal fun formatSeconds(nanos: Long): String = String.format(Locale.ROOT, "%.6f", nanos / 1_000_000_000.0)

/**
 * Makes untrusted text (paths, parser messages) safe for a terminal, on one line: every run of whitespace (newlines,
 * tabs and carriage returns included) becomes one space and the ends are trimmed, so a multi-line parser message is
 * still one stderr line; other C0 / C1 control characters and Unicode bidi controls (U+202A–U+202E, U+2066–U+2069,
 * U+200E, U+200F, U+061C) are rendered as `\uXXXX`.
 */
internal fun sanitize(text: String?): String {
  val value = text ?: "(no message)"
  val sb = StringBuilder(value.length)
  var pendingSpace = false
  for (ch in value) {
    if (ch.isWhitespace()) {
      pendingSpace = sb.isNotEmpty()
      continue
    }
    if (pendingSpace) sb.append(' ')
    pendingSpace = false
    val unsafe =
        ch.isISOControl() ||
            ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069' || ch == '\u200E' || ch == '\u200F' || ch == '\u061C'
    if (unsafe) sb.append("\\u").append(String.format(Locale.ROOT, "%04X", ch.code)) else sb.append(ch)
  }
  return if (sb.isEmpty()) "(no message)" else sb.toString()
}
