// SPDX-License-Identifier: Apache-2.0
package com.geoknoesis.kastor.ontoquality.embed

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WordPieceTokenizerTest {
    @TempDir
    lateinit var tempDir: Path

    private val bertTokenizerJson =
        """
        {
          "version": "1.0",
          "truncation": { "max_length": 128 },
          "padding": { "pad_id": 0, "pad_type_id": 0, "pad_token": "[PAD]" },
          "added_tokens": [
            { "id": 0, "content": "[PAD]", "special": true },
            { "id": 100, "content": "[UNK]", "special": true },
            { "id": 101, "content": "[CLS]", "special": true },
            { "id": 102, "content": "[SEP]", "special": true },
            { "id": 103, "content": "[MASK]", "special": true }
          ],
          "normalizer": {
            "type": "BertNormalizer",
            "clean_text": true,
            "handle_chinese_chars": true,
            "strip_accents": null,
            "lowercase": true
          },
          "pre_tokenizer": { "type": "BertPreTokenizer" },
          "post_processor": {
            "type": "TemplateProcessing",
            "single": [
              { "SpecialToken": { "id": "[CLS]", "type_id": 0 } },
              { "Sequence": { "id": "A", "type_id": 0 } },
              { "SpecialToken": { "id": "[SEP]", "type_id": 0 } }
            ],
            "special_tokens": {
              "[CLS]": { "id": "[CLS]", "ids": [101], "tokens": ["[CLS]"] },
              "[SEP]": { "id": "[SEP]", "ids": [102], "tokens": ["[SEP]"] }
            }
          },
          "model": {
            "type": "WordPiece",
            "unk_token": "[UNK]",
            "continuing_subword_prefix": "##",
            "max_input_chars_per_word": 12,
            "vocab": {
              "[PAD]": 0,
              "[UNK]": 100,
              "[CLS]": 101,
              "[SEP]": 102,
              "[MASK]": 103,
              ",": 1010,
              "!": 999,
              "-": 1011,
              "'": 1005,
              "hello": 7592,
              "world": 2088,
              "cafe": 7668,
              "naive": 15743,
              "un": 4895,
              "##believ": 19337,
              "##able": 3085,
              "self": 2969,
              "driving": 4439,
              "don": 2123,
              "t": 1056,
              "中": 1746,
              "文": 1855,
              "a": 1037,
              "b": 1038,
              "c": 1039,
              "d": 1040,
              "e": 1041
            }
          }
        }
        """.trimIndent()

    @Test
    fun `encodes exact token ids, attention mask, type ids, and special token mask`() {
        val tok = WordPieceTokenizer.fromJson(bertTokenizerJson)
        val enc = tok.encode("Hello, World!")
        assertContentEquals(longArrayOf(101, 7592, 1010, 2088, 999, 102), enc.ids)
        assertContentEquals(longArrayOf(0, 0, 0, 0, 0, 0), enc.typeIds)
        assertContentEquals(longArrayOf(1, 1, 1, 1, 1, 1), enc.attentionMask)
        assertContentEquals(longArrayOf(1, 0, 0, 0, 0, 1), enc.specialTokenMask)
    }

    @Test
    fun `performs greedy longest-match WordPiece subword splitting and UNK fallback`() {
        val tok = WordPieceTokenizer.fromJson(bertTokenizerJson)
        val enc = tok.encode("unbelievable unknownword supercalifragilistic")
        // unbelievable -> un(4895), ##believ(19337), ##able(3085)
        // unknownword -> [UNK](100) (subword fails)
        // supercalifragilistic -> [UNK](100) (exceeds max_input_chars_per_word=12)
        assertContentEquals(longArrayOf(101, 4895, 19337, 3085, 100, 100, 102), enc.ids)
    }

    @Test
    fun `handles Chinese characters, accent stripping, control characters, and punctuation`() {
        val tok = WordPieceTokenizer.fromJson(bertTokenizerJson)
        // CJK chars are isolated with spaces; Café / naïve strip accents (strip_accents=null defaults to lowercase=true);
        // NUL and U+FFFD are cleaned; NBSP and tabs become whitespace; hyphen & apostrophe split.
        val enc = tok.encode("Café\u0000\uFFFD\tnaïve\u00A0中文 self-driving don't")
        assertContentEquals(
            longArrayOf(101, 7668, 15743, 1746, 1855, 2969, 1011, 4439, 2123, 1005, 1056, 102),
            enc.ids,
        )
    }

    @Test
    fun `truncates while preserving CLS and SEP and supports padding with custom pad_id`() {
        val tok = WordPieceTokenizer.fromJson(bertTokenizerJson)
        val truncated = tok.encode("a b c d e", addSpecialTokens = true, maxLength = 4)
        // maxLength=4 with 2 special tokens -> [CLS], a, b, [SEP]
        assertContentEquals(longArrayOf(101, 1037, 1038, 102), truncated.ids)
        assertContentEquals(longArrayOf(1, 0, 0, 1), truncated.specialTokenMask)

        val maxOne = tok.encode("a b c", addSpecialTokens = true, maxLength = 1)
        assertContentEquals(longArrayOf(101), maxOne.ids)

        val maxTwo = tok.encode("a b c", addSpecialTokens = true, maxLength = 2)
        assertContentEquals(longArrayOf(101, 102), maxTwo.ids)

        val noSpecials = tok.encode("a b c d", addSpecialTokens = false, maxLength = 2)
        assertContentEquals(longArrayOf(1037, 1038), noSpecials.ids)
        assertContentEquals(longArrayOf(0, 0), noSpecials.specialTokenMask)

        val customPadJson = bertTokenizerJson.replace("\"pad_id\": 0, \"pad_type_id\": 0", "\"pad_id\": 7, \"pad_type_id\": 1")
        val paddedTok = WordPieceTokenizer.fromJson(customPadJson)
        val padded = paddedTok.encodePadded("a", length = 5)
        assertContentEquals(longArrayOf(101, 1037, 102, 7, 7), padded.ids)
        assertContentEquals(longArrayOf(0, 0, 0, 1, 1), padded.typeIds)
        assertContentEquals(longArrayOf(1, 1, 1, 0, 0), padded.attentionMask)
    }

    @Test
    fun `preserves explicit special tokens, empty input, BertProcessing, Sequence normalizer, and file loading`() {
        val path = tempDir.resolve("tokenizer.json")
        Files.writeString(path, bertTokenizerJson)
        val tok = WordPieceTokenizer.fromFile(path)
        assertEquals(128, tok.defaultMaxLength)
        assertEquals(0L, tok.padId)

        val empty = tok.encode("")
        assertContentEquals(longArrayOf(101, 102), empty.ids)

        val masked = tok.encode("hello [MASK] world")
        assertContentEquals(longArrayOf(101, 7592, 103, 2088, 102), masked.ids)
        assertContentEquals(longArrayOf(1, 0, 1, 0, 1), masked.specialTokenMask)

        val seqJson =
            """
            {
              "normalizer": {
                "type": "Sequence",
                "normalizers": [
                  { "type": "Strip", "strip_left": true, "strip_right": true },
                  { "type": "NFD" },
                  { "type": "StripAccents" },
                  { "type": "Lowercase" }
                ]
              },
              "pre_tokenizer": {
                "type": "Sequence",
                "pretokenizers": [
                  { "type": "WhitespaceSplit" },
                  { "type": "Punctuation" }
                ]
              },
              "post_processor": {
                "type": "BertProcessing",
                "cls": ["[CLS]", 101],
                "sep": ["[SEP]", 102]
              },
              "model": {
                "type": "WordPiece",
                "unk_token": "[UNK]",
                "vocab": { "[UNK]": 100, "[CLS]": 101, "[SEP]": 102, "cafe": 7668, "!": 999 }
              }
            }
            """.trimIndent()
        val seqTok = WordPieceTokenizer.fromJson(seqJson)
        assertContentEquals(longArrayOf(101, 7668, 999, 102), seqTok.encode("  Café!  ").ids)
    }

    @Test
    fun `rejects unsupported model types and malformed tokenizer json`() {
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"model": {"type": "BPE", "vocab": {}}}""")
        }
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"model": {"type": "WordPiece", "vocab": {"a": 1}, "unk_token": "[UNK]"}}""")
        }
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"truncation": null}""")
        }
    }

    @Test
    fun `rejects unknown normalizer, pre_tokenizer, and post_processor types`() {
        val baseModel = """"model": {"type": "WordPiece", "unk_token": "[UNK]", "vocab": {"[UNK]": 100, "[CLS]": 101, "[SEP]": 102}}"""
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"normalizer": {"type": "FutureNormalizer"}, $baseModel}""")
        }
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"pre_tokenizer": {"type": "ByteLevel"}, $baseModel}""")
        }
        assertFailsWith<IllegalArgumentException> {
            WordPieceTokenizer.fromJson("""{"post_processor": {"type": "RobertaProcessing"}, $baseModel}""")
        }
    }
}
