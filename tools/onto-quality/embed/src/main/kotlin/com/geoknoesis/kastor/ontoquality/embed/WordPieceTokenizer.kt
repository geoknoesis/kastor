// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import jakarta.json.Json
import jakarta.json.JsonArray
import jakarta.json.JsonNumber
import jakarta.json.JsonObject
import jakarta.json.JsonString
import jakarta.json.JsonValue
import java.io.Reader
import java.io.StringReader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.text.Normalizer
import java.util.Locale

/** Output of [WordPieceTokenizer.encode], matching HuggingFace tokenizer tensors. */
internal class WordPieceEncoding(
    val ids: LongArray,
    val typeIds: LongArray,
    val attentionMask: LongArray,
    val specialTokenMask: LongArray,
)

/**
 * Pure-JVM HuggingFace WordPiece tokenizer parsing `tokenizer.json` directly with zero native libraries
 * or runtime downloads. Supports BERT / MiniLM / BioBERT / PubMedBERT WordPiece configurations:
 *
 * - Normalizers: `BertNormalizer` (`clean_text`, `handle_chinese_chars`, `strip_accents`, `lowercase`),
 *   `Lowercase`, `NFD`, `NFC`, `NFKC`, `StripAccents`, `Strip`, and `Sequence`
 * - Pre-tokenizers: `BertPreTokenizer`, `Whitespace`, `WhitespaceSplit`, `Punctuation`, and `Sequence`
 * - WordPiece model: `vocab`, `unk_token`, `continuing_subword_prefix`, `max_input_chars_per_word`
 * - Post-processors: `TemplateProcessing` and `BertProcessing`
 * - Truncation (`max_length`) and Padding (`pad_id`, `pad_type_id`)
 */
internal class WordPieceTokenizer private constructor(
    private val vocab: Map<String, Long>,
    private val specialTokensByText: List<Pair<String, Long>>,
    private val unkId: Long,
    private val continuingSubwordPrefix: String,
    private val maxInputCharsPerWord: Int,
    private val normalizer: TextNormalizer,
    private val preTokenizer: TextPreTokenizer,
    private val singleTemplate: List<TemplatePiece>,
    val padId: Long,
    val padTypeId: Long,
    val defaultMaxLength: Int?,
) {
    fun encode(
        text: String,
        addSpecialTokens: Boolean = true,
        maxLength: Int? = defaultMaxLength,
    ): WordPieceEncoding {
        require(maxLength == null || maxLength > 0) { "maxLength must be positive, got $maxLength" }
        val contentTokens = tokenizeContent(text)
        if (!addSpecialTokens) {
            val truncated = if (maxLength != null && contentTokens.size > maxLength) {
                contentTokens.subList(0, maxLength)
            } else {
                contentTokens
            }
            val n = truncated.size
            return WordPieceEncoding(
                ids = LongArray(n) { truncated[it].id },
                typeIds = LongArray(n) { 0L },
                attentionMask = LongArray(n) { 1L },
                specialTokenMask = LongArray(n) { if (truncated[it].isSpecial) 1L else 0L },
            )
        }
        return applyPostProcessor(contentTokens, maxLength)
    }

    /** Encodes [text] and pads/truncates to exact [length] using [padId] and [padTypeId]. */
    fun encodePadded(
        text: String,
        length: Int,
        addSpecialTokens: Boolean = true,
    ): WordPieceEncoding {
        val enc = encode(text, addSpecialTokens = addSpecialTokens, maxLength = length)
        if (enc.ids.size == length) return enc
        val keepLast = enc.specialTokenMask.isNotEmpty() && enc.specialTokenMask[enc.specialTokenMask.size - 1] == 1L
        return WordPieceEncoding(
            ids = EmbeddingBatching.fit(enc.ids, length, keepLast, padId),
            typeIds = EmbeddingBatching.fit(enc.typeIds, length, keepLast, padTypeId),
            attentionMask = EmbeddingBatching.fit(enc.attentionMask, length, keepLast, 0L),
            specialTokenMask = EmbeddingBatching.fit(enc.specialTokenMask, length, keepLast, 1L),
        )
    }

    private fun applyPostProcessor(
        contentTokens: List<TokenPiece>,
        maxLength: Int?,
    ): WordPieceEncoding {
        val specialCount = singleTemplate.count { it is TemplatePiece.Special }
        val maxContent = if (maxLength != null) (maxLength - specialCount).coerceAtLeast(0) else contentTokens.size
        val content = if (contentTokens.size > maxContent) contentTokens.subList(0, maxContent) else contentTokens

        val totalSize = (specialCount + content.size).let { size ->
            if (maxLength != null) minOf(size, maxLength) else size
        }
        val ids = LongArray(totalSize)
        val typeIds = LongArray(totalSize)
        val attentionMask = LongArray(totalSize) { 1L }
        val specialMask = LongArray(totalSize)
        var cursor = 0
        for (piece in singleTemplate) {
            if (cursor >= totalSize) break
            when (piece) {
                is TemplatePiece.Special -> {
                    ids[cursor] = piece.tokenId
                    typeIds[cursor] = piece.typeId
                    specialMask[cursor] = 1L
                    cursor++
                }
                is TemplatePiece.Sequence -> {
                    for (token in content) {
                        if (cursor >= totalSize) break
                        ids[cursor] = token.id
                        typeIds[cursor] = piece.typeId
                        specialMask[cursor] = if (token.isSpecial) 1L else 0L
                        cursor++
                    }
                }
            }
        }
        return WordPieceEncoding(ids, typeIds, attentionMask, specialMask)
    }

    private fun tokenizeContent(text: String): List<TokenPiece> {
        if (text.isEmpty()) return emptyList()
        val out = ArrayList<TokenPiece>()
        for (segment in splitSpecialTokens(text)) {
            if (segment.specialId != null) {
                out.add(TokenPiece(segment.specialId, isSpecial = true))
            } else {
                val normalized = normalizer.normalize(segment.text)
                if (normalized.isEmpty()) continue
                for (word in preTokenizer.split(normalized)) {
                    wordPieceSplit(word, out)
                }
            }
        }
        return out
    }

    private fun splitSpecialTokens(text: String): List<InputSegment> {
        if (specialTokensByText.isEmpty()) return listOf(InputSegment(text, null))
        val result = ArrayList<InputSegment>()
        var cursor = 0
        var textStart = 0
        while (cursor < text.length) {
            val matched = matchSpecialAt(text, cursor)
            if (matched != null) {
                if (cursor > textStart) result.add(InputSegment(text.substring(textStart, cursor), null))
                result.add(InputSegment(matched.first, matched.second))
                cursor += matched.first.length
                textStart = cursor
            } else {
                cursor++
            }
        }
        if (textStart < text.length) result.add(InputSegment(text.substring(textStart), null))
        return result
    }

    private fun matchSpecialAt(text: String, offset: Int): Pair<String, Long>? {
        for (entry in specialTokensByText) {
            if (text.startsWith(entry.first, offset)) return entry
        }
        return null
    }

    private fun wordPieceSplit(word: String, out: MutableList<TokenPiece>) {
        if (word.isEmpty()) return
        if (word.codePointCount(0, word.length) > maxInputCharsPerWord) {
            out.add(TokenPiece(unkId, isSpecial = false))
            return
        }
        val subTokens = ArrayList<Long>(4)
        var start = 0
        while (start < word.length) {
            var end = word.length
            var foundId: Long? = null
            while (start < end) {
                val piece = if (start > 0) {
                    continuingSubwordPrefix + word.substring(start, end)
                } else {
                    word.substring(start, end)
                }
                val id = vocab[piece]
                if (id != null) {
                    foundId = id
                    break
                }
                end -= Character.charCount(Character.codePointBefore(word, end))
            }
            if (foundId == null) {
                out.add(TokenPiece(unkId, isSpecial = false))
                return
            }
            subTokens.add(foundId)
            start = end
        }
        for (id in subTokens) out.add(TokenPiece(id, isSpecial = false))
    }

    private data class TokenPiece(val id: Long, val isSpecial: Boolean)
    private data class InputSegment(val text: String, val specialId: Long?)

    internal sealed interface TemplatePiece {
        data class Special(val tokenId: Long, val typeId: Long) : TemplatePiece
        data class Sequence(val typeId: Long) : TemplatePiece
    }

    internal fun interface TextNormalizer {
        fun normalize(text: String): String
    }

    internal fun interface TextPreTokenizer {
        fun split(text: String): List<String>
    }

    companion object {
        fun fromFile(path: Path): WordPieceTokenizer =
            Files.newBufferedReader(path, StandardCharsets.UTF_8).use { fromReader(it) }

        fun fromJson(json: String): WordPieceTokenizer =
            StringReader(json).use { fromReader(it) }

        internal fun fromReader(reader: Reader): WordPieceTokenizer {
            val root = Json.createReader(reader).use { it.readObject() }
            val model = root.optObject("model")
                ?: throw IllegalArgumentException("tokenizer.json is missing required 'model' object")
            val modelType = model.optString("type")
            require(modelType == null || modelType == "WordPiece") {
                "Unsupported HuggingFace tokenizer model type '$modelType'; only WordPiece is supported"
            }

            val vocabObj = model.optObject("vocab")
                ?: throw IllegalArgumentException("tokenizer.json WordPiece model is missing 'vocab'")
            val vocab = HashMap<String, Long>(vocabObj.size * 2)
            for ((token, value) in vocabObj) {
                vocab[token] = (value as? JsonNumber)?.longValueExact()
                    ?: throw IllegalArgumentException("Non-integer vocab id for token '$token'")
            }

            val specialTokens = parseAddedTokens(root.optArray("added_tokens"), vocab)
            val unkToken = model.optString("unk_token") ?: "[UNK]"
            val unkId = vocab[unkToken]
                ?: throw IllegalArgumentException("unk_token '$unkToken' not found in tokenizer vocab")
            val prefix = model.optString("continuing_subword_prefix") ?: "##"
            val maxChars = model.optInt("max_input_chars_per_word") ?: 100
            require(maxChars > 0) { "max_input_chars_per_word must be positive, got $maxChars" }

            val normalizer = parseNormalizer(root.optObject("normalizer"))
            val preTokenizer = parsePreTokenizer(root.optObject("pre_tokenizer"))
            val singleTemplate = parsePostProcessor(root.optObject("post_processor"), vocab)

            val padding = root.optObject("padding")
            val padId = padding?.optLong("pad_id") ?: vocab["[PAD]"] ?: 0L
            val padTypeId = padding?.optLong("pad_type_id") ?: 0L

            val truncation = root.optObject("truncation")
            val defaultMaxLength = truncation?.optInt("max_length")?.takeIf { it > 0 }

            return WordPieceTokenizer(
                vocab = vocab,
                specialTokensByText = specialTokens,
                unkId = unkId,
                continuingSubwordPrefix = prefix,
                maxInputCharsPerWord = maxChars,
                normalizer = normalizer,
                preTokenizer = preTokenizer,
                singleTemplate = singleTemplate,
                padId = padId,
                padTypeId = padTypeId,
                defaultMaxLength = defaultMaxLength,
            )
        }

        private fun parseAddedTokens(
            added: JsonArray?,
            vocab: MutableMap<String, Long>,
        ): List<Pair<String, Long>> {
            if (added == null) return emptyList()
            val specials = ArrayList<Pair<String, Long>>()
            for (item in added) {
                val obj = item as? JsonObject ?: continue
                val content = obj.optString("content") ?: continue
                val id = obj.optLong("id") ?: continue
                vocab.putIfAbsent(content, id)
                if (obj.optBoolean("special", false) && content.isNotEmpty()) {
                    specials.add(content to id)
                }
            }
            return specials.sortedByDescending { it.first.length }
        }

        private fun parseNormalizer(obj: JsonObject?): TextNormalizer {
            if (obj == null) return TextNormalizer { it }
            return when (obj.optString("type")) {
                "BertNormalizer" -> {
                    val cleanText = obj.optBoolean("clean_text", true)
                    val handleChinese = obj.optBoolean("handle_chinese_chars", true)
                    val lowercase = obj.optBoolean("lowercase", true)
                    val stripAccents = obj.optNullableBoolean("strip_accents") ?: lowercase
                    TextNormalizer { WordPieceTextPipeline.bertNormalize(it, cleanText, handleChinese, stripAccents, lowercase) }
                }
                "Lowercase" -> TextNormalizer { it.lowercase(Locale.ROOT) }
                "NFD" -> TextNormalizer { Normalizer.normalize(it, Normalizer.Form.NFD) }
                "NFC" -> TextNormalizer { Normalizer.normalize(it, Normalizer.Form.NFC) }
                "NFKC" -> TextNormalizer { Normalizer.normalize(it, Normalizer.Form.NFKC) }
                "StripAccents" -> TextNormalizer(WordPieceTextPipeline::stripAccents)
                "Strip" -> {
                    val left = obj.optBoolean("strip_left", true)
                    val right = obj.optBoolean("strip_right", true)
                    TextNormalizer { s ->
                        var out = s
                        if (left) out = out.trimStart()
                        if (right) out = out.trimEnd()
                        out
                    }
                }
                "Sequence" -> {
                    val steps = obj.optArray("normalizers")
                        ?.mapNotNull { (it as? JsonObject)?.let(::parseNormalizer) }
                        ?: emptyList()
                    TextNormalizer { input -> steps.fold(input) { acc, step -> step.normalize(acc) } }
                }
                else -> throw IllegalArgumentException(
                    "Unsupported normalizer type '${obj.optString("type") ?: "<missing>"}' in tokenizer.json",
                )
            }
        }

        private fun parsePreTokenizer(obj: JsonObject?): TextPreTokenizer {
            if (obj == null) return TextPreTokenizer(WordPieceTextPipeline::bertPreTokenize)
            return when (obj.optString("type")) {
                "BertPreTokenizer" -> TextPreTokenizer(WordPieceTextPipeline::bertPreTokenize)
                "Whitespace", "WhitespaceSplit" -> TextPreTokenizer(WordPieceTextPipeline::whitespaceSplit)
                "Punctuation" -> TextPreTokenizer(WordPieceTextPipeline::punctuationSplit)
                "Sequence" -> {
                    val steps = obj.optArray("pretokenizers")
                        ?.mapNotNull { (it as? JsonObject)?.let(::parsePreTokenizer) }
                        ?: emptyList()
                    TextPreTokenizer { input ->
                        steps.fold(listOf(input)) { acc, step -> acc.flatMap(step::split) }
                    }
                }
                else -> throw IllegalArgumentException(
                    "Unsupported pre_tokenizer type '${obj.optString("type") ?: "<missing>"}' in tokenizer.json",
                )
            }
        }

        private fun parsePostProcessor(
            obj: JsonObject?,
            vocab: Map<String, Long>,
        ): List<TemplatePiece> {
            if (obj == null) return defaultBertTemplate(vocab)
            return when (obj.optString("type")) {
                "TemplateProcessing" -> parseTemplateProcessing(obj, vocab)
                "BertProcessing" -> parseBertProcessing(obj, vocab)
                else -> throw IllegalArgumentException(
                    "Unsupported post_processor type '${obj.optString("type") ?: "<missing>"}' in tokenizer.json",
                )
            }
        }

        private fun parseTemplateProcessing(
            obj: JsonObject,
            vocab: Map<String, Long>,
        ): List<TemplatePiece> {
            val specialMap = HashMap<String, Long>()
            obj.optObject("special_tokens")?.forEach { (key, value) ->
                val specObj = value as? JsonObject ?: return@forEach
                val firstId = specObj.optArray("ids")?.firstOrNull()?.let { (it as? JsonNumber)?.longValueExact() }
                if (firstId != null) specialMap[key] = firstId
            }
            val single = obj.optArray("single") ?: return defaultBertTemplate(vocab)
            val pieces = ArrayList<TemplatePiece>(single.size)
            for (entry in single) {
                val entryObj = entry as? JsonObject ?: continue
                val spec = entryObj.optObject("SpecialToken")
                if (spec != null) {
                    val key = spec.optString("id")
                        ?: throw IllegalArgumentException("TemplateProcessing SpecialToken missing 'id'")
                    val tokenId = specialMap[key] ?: vocab[key]
                        ?: throw IllegalArgumentException("TemplateProcessing special token '$key' not found in vocab")
                    val typeId = spec.optLong("type_id") ?: 0L
                    pieces.add(TemplatePiece.Special(tokenId, typeId))
                } else {
                    val seq = entryObj.optObject("Sequence")
                    if (seq != null) {
                        val typeId = seq.optLong("type_id") ?: 0L
                        pieces.add(TemplatePiece.Sequence(typeId))
                    }
                }
            }
            return pieces.ifEmpty { defaultBertTemplate(vocab) }
        }

        private fun parseBertProcessing(
            obj: JsonObject,
            vocab: Map<String, Long>,
        ): List<TemplatePiece> {
            val clsId = parseBertSpecialPair(obj.optArray("cls"), vocab)
            val sepId = parseBertSpecialPair(obj.optArray("sep"), vocab)
            val pieces = ArrayList<TemplatePiece>(3)
            if (clsId != null) pieces.add(TemplatePiece.Special(clsId, 0L))
            pieces.add(TemplatePiece.Sequence(0L))
            if (sepId != null) pieces.add(TemplatePiece.Special(sepId, 0L))
            return pieces
        }

        private fun parseBertSpecialPair(arr: JsonArray?, vocab: Map<String, Long>): Long? {
            if (arr == null || arr.size < 2) return null
            return (arr[1] as? JsonNumber)?.longValueExact() ?: (arr[0] as? JsonString)?.string?.let { vocab[it] }
        }

        private fun defaultBertTemplate(vocab: Map<String, Long>): List<TemplatePiece> {
            val pieces = ArrayList<TemplatePiece>(3)
            vocab["[CLS]"]?.let { pieces.add(TemplatePiece.Special(it, 0L)) }
            pieces.add(TemplatePiece.Sequence(0L))
            vocab["[SEP]"]?.let { pieces.add(TemplatePiece.Special(it, 0L)) }
            return pieces
        }

        internal fun bertNormalize(
            text: String,
            cleanText: Boolean,
            handleChineseChars: Boolean,
            stripAccents: Boolean,
            lowercase: Boolean,
        ): String = WordPieceTextPipeline.bertNormalize(text, cleanText, handleChineseChars, stripAccents, lowercase)

        internal fun bertPreTokenize(text: String): List<String> = WordPieceTextPipeline.bertPreTokenize(text)

        private fun JsonObject.optObject(key: String): JsonObject? =
            get(key)?.takeIf { it.valueType == JsonValue.ValueType.OBJECT } as? JsonObject

        private fun JsonObject.optArray(key: String): JsonArray? =
            get(key)?.takeIf { it.valueType == JsonValue.ValueType.ARRAY } as? JsonArray

        private fun JsonObject.optString(key: String): String? =
            (get(key) as? JsonString)?.string

        private fun JsonObject.optInt(key: String): Int? =
            (get(key) as? JsonNumber)?.intValue()

        private fun JsonObject.optLong(key: String): Long? =
            (get(key) as? JsonNumber)?.longValue()

        private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean =
            optNullableBoolean(key) ?: default

        private fun JsonObject.optNullableBoolean(key: String): Boolean? =
            when (get(key)?.valueType) {
                JsonValue.ValueType.TRUE -> true
                JsonValue.ValueType.FALSE -> false
                else -> null
            }
    }
}
