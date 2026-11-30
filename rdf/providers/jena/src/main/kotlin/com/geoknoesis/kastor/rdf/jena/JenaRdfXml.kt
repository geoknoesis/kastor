// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.rdf.jena

import org.apache.jena.riot.Lang
import org.apache.jena.riot.RiotException
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset

/**
 * Explicit RDF/XML XXE and DOCTYPE hardening for Jena 6.2.
 *
 * Jena's default SAX and StAX RDF/XML readers do not set `disallow-doctype-decl=true`, so an untrusted RDF/XML
 * document with a `<!DOCTYPE ...>` internal or external subset can trigger DTD loading or entity expansion before
 * Kastor rejects it. Wrapping RDF/XML streams with [disallowDoctype] scans only the XML prolog in O(1) memory,
 * throws [RiotException] immediately on any `<!` declaration other than an XML comment (`<!--`), and switches to
 * zero-overhead pass-through as soon as the root element begins.
 */
internal object JenaRdfXml {

    private val RDF_XML_CONTENT_TYPE = Lang.RDFXML.contentType

    fun isRdfXml(lang: Lang): Boolean =
        lang == Lang.RDFXML || lang.contentType == RDF_XML_CONTENT_TYPE

    fun disallowDoctype(input: InputStream): InputStream = DoctypeRejectingInputStream(input)

    private enum class Encoding(val stride: Int) {
        BYTE(1),
        UTF16_BE(2),
        UTF16_LE(2),
        UTF32_BE(4),
        UTF32_LE(4),
        EBCDIC(1),
    }

    private enum class State {
        PROLOG,
        AFTER_LT,
        IN_PI,
        IN_PI_Q,
        AFTER_BANG,
        COMMENT_OPEN_1,
        IN_COMMENT,
        COMMENT_END_1,
        COMMENT_END_2,
        DONE,
    }

    private class DoctypeRejectingInputStream(input: InputStream) : FilterInputStream(input) {
        private var state = State.PROLOG
        private var initialized = false
        private var encoding = Encoding.BYTE
        private val header = ByteArray(4)
        private var headerLen = 0
        private var headerPos = 0
        private val unit = ByteArray(4)
        private var unitPos = 0

        override fun read(): Int {
            if (state == State.DONE && headerPos >= headerLen) return super.read()
            val one = ByteArray(1)
            val n = read(one, 0, 1)
            return if (n < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (state == State.DONE && headerPos >= headerLen) return super.read(b, off, len)
            if (!initialized) initHeader()
            if (headerPos < headerLen) {
                val n = minOf(len, headerLen - headerPos)
                System.arraycopy(header, headerPos, b, off, n)
                headerPos += n
                return n
            }
            val n = super.read(b, off, len)
            if (n > 0 && state != State.DONE) scanBytes(b, off, n)
            return n
        }

        private fun initHeader() {
            initialized = true
            while (headerLen < 4) {
                val n = super.read(header, headerLen, 4 - headerLen)
                if (n < 0) break
                headerLen += n
            }
            if (headerLen == 0) {
                state = State.DONE
                return
            }
            val startOffset = detectEncoding()
            if (startOffset < headerLen) {
                scanBytes(header, startOffset, headerLen - startOffset)
            }
        }

        private fun detectEncoding(): Int {
            val b0 = header[0].toInt() and 0xFF
            val b1 = if (headerLen > 1) header[1].toInt() and 0xFF else -1
            val b2 = if (headerLen > 2) header[2].toInt() and 0xFF else -1
            val b3 = if (headerLen > 3) header[3].toInt() and 0xFF else -1
            detectBom(b0, b1, b2, b3)?.let { return it }
            detectWithoutBom(b0, b1, b2, b3)
            return 0
        }

        private fun detectBom(b0: Int, b1: Int, b2: Int, b3: Int): Int? = when {
            headerLen >= 4 && b0 == 0x00 && b1 == 0x00 && b2 == 0xFE && b3 == 0xFF -> { encoding = Encoding.UTF32_BE; 4 }
            headerLen >= 4 && b0 == 0xFF && b1 == 0xFE && b2 == 0x00 && b3 == 0x00 -> { encoding = Encoding.UTF32_LE; 4 }
            headerLen >= 3 && b0 == 0xEF && b1 == 0xBB && b2 == 0xBF -> { encoding = Encoding.BYTE; 3 }
            headerLen >= 2 && b0 == 0xFE && b1 == 0xFF -> { encoding = Encoding.UTF16_BE; 2 }
            headerLen >= 2 && b0 == 0xFF && b1 == 0xFE -> { encoding = Encoding.UTF16_LE; 2 }
            else -> null
        }

        private fun detectWithoutBom(b0: Int, b1: Int, b2: Int, b3: Int) {
            encoding = when {
                headerLen >= 4 && b0 == 0x00 && b1 == 0x00 && b2 == 0x00 && b3 != 0x00 -> Encoding.UTF32_BE
                headerLen >= 4 && b0 != 0x00 && b1 == 0x00 && b2 == 0x00 && b3 == 0x00 -> Encoding.UTF32_LE
                headerLen >= 2 && b0 == 0x00 && b1 != 0x00 -> Encoding.UTF16_BE
                headerLen >= 2 && b0 != 0x00 && b1 == 0x00 -> Encoding.UTF16_LE
                headerLen >= 4 && b0 == 0x4C && b1 == 0x6F && b2 == 0xA7 && b3 == 0x94 -> Encoding.EBCDIC
                else -> Encoding.BYTE
            }
        }

        private fun scanBytes(buf: ByteArray, off: Int, len: Int) {
            val stride = encoding.stride
            if (stride == 1) {
                for (i in off until off + len) {
                    val code = if (encoding == Encoding.EBCDIC) decodeEbcdic(buf[i]) else buf[i].toInt() and 0xFF
                    step(code)
                    if (state == State.DONE) return
                }
                return
            }
            for (i in off until off + len) {
                unit[unitPos++] = buf[i]
                if (unitPos == stride) {
                    unitPos = 0
                    step(decodeUnit())
                    if (state == State.DONE) return
                }
            }
        }

        private fun decodeUnit(): Int = when (encoding) {
            Encoding.UTF16_BE -> ((unit[0].toInt() and 0xFF) shl 8) or (unit[1].toInt() and 0xFF)
            Encoding.UTF16_LE -> (unit[0].toInt() and 0xFF) or ((unit[1].toInt() and 0xFF) shl 8)
            Encoding.UTF32_BE -> ((unit[0].toInt() and 0xFF) shl 24) or ((unit[1].toInt() and 0xFF) shl 16) or
                ((unit[2].toInt() and 0xFF) shl 8) or (unit[3].toInt() and 0xFF)
            Encoding.UTF32_LE -> (unit[0].toInt() and 0xFF) or ((unit[1].toInt() and 0xFF) shl 8) or
                ((unit[2].toInt() and 0xFF) shl 16) or ((unit[3].toInt() and 0xFF) shl 24)
            else -> unit[0].toInt() and 0xFF
        }

        private fun step(ch: Int) {
            when (state) {
                State.PROLOG -> when (ch) {
                    ' '.code, '\t'.code, '\r'.code, '\n'.code, 0xFEFF -> Unit
                    '<'.code -> state = State.AFTER_LT
                    else -> state = State.DONE
                }
                State.AFTER_LT -> when (ch) {
                    '?'.code -> state = State.IN_PI
                    '!'.code -> state = State.AFTER_BANG
                    else -> state = State.DONE
                }
                State.IN_PI -> if (ch == '?'.code) state = State.IN_PI_Q
                State.IN_PI_Q -> when (ch) {
                    '>'.code -> state = State.PROLOG
                    '?'.code -> Unit
                    else -> state = State.IN_PI
                }
                State.AFTER_BANG -> if (ch == '-'.code) state = State.COMMENT_OPEN_1 else rejectDoctype()
                State.COMMENT_OPEN_1 -> if (ch == '-'.code) state = State.IN_COMMENT else rejectDoctype()
                State.IN_COMMENT -> if (ch == '-'.code) state = State.COMMENT_END_1
                State.COMMENT_END_1 -> state = if (ch == '-'.code) State.COMMENT_END_2 else State.IN_COMMENT
                State.COMMENT_END_2 -> when (ch) {
                    '>'.code -> state = State.PROLOG
                    '-'.code -> Unit
                    else -> state = State.IN_COMMENT
                }
                State.DONE -> Unit
            }
        }

        private fun rejectDoctype(): Nothing =
            throw RiotException("RDF/XML DOCTYPE declarations are disallowed")

        override fun markSupported(): Boolean = false

        private companion object {
            private val EBCDIC_CHARSET: Charset? = runCatching { Charset.forName("IBM037") }.getOrNull()

            fun decodeEbcdic(b: Byte): Int {
                val cs = EBCDIC_CHARSET ?: throw RiotException("RDF/XML EBCDIC encoding is not supported")
                val s = String(byteArrayOf(b), cs)
                return if (s.isEmpty()) -1 else s[0].code
            }
        }
    }
}
