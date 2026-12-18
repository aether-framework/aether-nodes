/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.source.load;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.channels.SeekableByteChannel;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CoderResult;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict source loading, policy copies, byte-order marks, decoding failures and bounded I/O.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLoaderTest {

    /**
     * Provides an isolated directory for path-loading scenarios.
     */
    @TempDir
    @NotNull
    private Path tempDirectory;

    @Test
    @DisplayName("strict uses the documented UTF-8 decoding defaults")
    void strictDefaults() {
        final SourceLoader loader = SourceLoader.strict();

        assertAll(
                () -> assertThat(loader.charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(loader.bomPolicy()).isEqualTo(BomPolicy.STRIP_MATCHING),
                () -> assertThat(loader.malformedInput()).isEqualTo(MalformedInputPolicy.REPORT),
                () -> assertThat(loader.maxBytes()).isEqualTo(67_108_864L),
                () -> assertThat(loader.replacementOnFailure()).isFalse(),
                () -> assertThat(SourceLoader.strict()).isSameAs(loader));
    }

    @Test
    @DisplayName("persistent policy methods return changed copies and leave their receiver unchanged")
    void policyCopiesArePersistent() {
        final SourceLoader original = SourceLoader.strict();
        final SourceLoader charset = original.withCharset(StandardCharsets.UTF_16LE);
        final SourceLoader bom = original.withBomPolicy(BomPolicy.DETECT);
        final SourceLoader malformed = original.withMalformedInput(MalformedInputPolicy.REPLACE);
        final SourceLoader limit = original.withMaxBytes(7);
        final SourceLoader replacement = original.withReplacementOnFailure(true);

        assertSettings(charset, StandardCharsets.UTF_16LE, BomPolicy.STRIP_MATCHING,
                MalformedInputPolicy.REPORT, 67_108_864L, false);
        assertSettings(bom, StandardCharsets.UTF_8, BomPolicy.DETECT,
                MalformedInputPolicy.REPORT, 67_108_864L, false);
        assertSettings(malformed, StandardCharsets.UTF_8, BomPolicy.STRIP_MATCHING,
                MalformedInputPolicy.REPLACE, 67_108_864L, false);
        assertSettings(limit, StandardCharsets.UTF_8, BomPolicy.STRIP_MATCHING,
                MalformedInputPolicy.REPORT, 7, false);
        assertSettings(replacement, StandardCharsets.UTF_8, BomPolicy.STRIP_MATCHING,
                MalformedInputPolicy.REPORT, 67_108_864L, true);
        assertAll(
                () -> assertThat(charset).isNotSameAs(original),
                () -> assertThat(charset.charset()).isEqualTo(StandardCharsets.UTF_16LE),
                () -> assertThat(bom).isNotSameAs(original),
                () -> assertThat(bom.bomPolicy()).isEqualTo(BomPolicy.DETECT),
                () -> assertThat(malformed).isNotSameAs(original),
                () -> assertThat(malformed.malformedInput()).isEqualTo(MalformedInputPolicy.REPLACE),
                () -> assertThat(limit).isNotSameAs(original),
                () -> assertThat(limit.maxBytes()).isEqualTo(7),
                () -> assertThat(replacement).isNotSameAs(original),
                () -> assertThat(replacement.replacementOnFailure()).isTrue(),
                () -> assertThat(original).isSameAs(SourceLoader.strict()),
                () -> assertThat(original.withCharset(original.charset())).isNotSameAs(original),
                () -> assertThat(original.withBomPolicy(original.bomPolicy())).isNotSameAs(original),
                () -> assertThat(original.withMalformedInput(original.malformedInput())).isNotSameAs(original),
                () -> assertThat(original.withMaxBytes(original.maxBytes())).isNotSameAs(original),
                () -> assertThat(original.withReplacementOnFailure(false)).isNotSameAs(original));
    }

    @Test
    @DisplayName("all reference parameters reject null by parameter name")
    void rejectsNullArguments() {
        final SourceLoader loader = SourceLoader.strict();
        final Path file = this.tempDirectory.resolve("input.txt");
        final byte[] bytes = {};
        final InputStream input = new ByteArrayInputStream(bytes);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> loader.withCharset(null))
                        .withMessage("charset"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.withBomPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.withMalformedInput(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.decode(null, bytes))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.decode("n", null))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.read(null, input))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.read("n", null))
                        .withMessage("in"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.load((Path) null))
                        .withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.load(null, "n"))
                        .withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(() -> loader.load(file, null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("byte limits accept both endpoints and reject values outside them")
    void validatesByteLimit() {
        assertAll(
                () -> assertThat(SourceLoader.strict().withMaxBytes(0).maxBytes()).isZero(),
                () -> assertThat(SourceLoader.strict().withMaxBytes(2_147_483_639L).maxBytes())
                        .isEqualTo(2_147_483_639L),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLoader.strict().withMaxBytes(-1))
                        .withMessage("maxBytes must be in [0, 2147483639]: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SourceLoader.strict().withMaxBytes(2_147_483_640L))
                        .withMessage("maxBytes must be in [0, 2147483639]: 2147483640"));
    }

    @Test
    @DisplayName("loader equality, hashes and rendering include all policy settings")
    void hasStructuralValueSemantics() {
        final SourceLoader first = SourceLoader.strict()
                .withCharset(StandardCharsets.UTF_16LE)
                .withBomPolicy(BomPolicy.DETECT)
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .withMaxBytes(19)
                .withReplacementOnFailure(true);
        final SourceLoader equal = SourceLoader.strict()
                .withCharset(Charset.forName("UTF-16LE"))
                .withBomPolicy(BomPolicy.DETECT)
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .withMaxBytes(19)
                .withReplacementOnFailure(true);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(first.withCharset(StandardCharsets.UTF_8)),
                () -> assertThat(first).isNotEqualTo(first.withBomPolicy(BomPolicy.KEEP)),
                () -> assertThat(first).isNotEqualTo(first.withMalformedInput(MalformedInputPolicy.REPORT)),
                () -> assertThat(first).isNotEqualTo(first.withMaxBytes(20)),
                () -> assertThat(first).isNotEqualTo(first.withReplacementOnFailure(false)),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("not a loader"),
                () -> assertThat(SourceLoader.strict().toString()).isEqualTo(
                        "SourceLoader[charset=UTF-8, bom=STRIP_MATCHING, malformed=REPORT, maxBytes=67108864, "
                                + "replacementOnFailure=false]"));
    }

    @Test
    @DisplayName("UTF-8 reports the first malformed sequence with its absolute byte offset")
    void reportsMalformedUtf8Offsets() {
        assertFailure(SourceLoader.strict().decode("one", new byte[]{'a', (byte) 0xC3, 'b'}),
                LoadProblem.Kind.MALFORMED_INPUT, 1, "C3");
        assertFailure(SourceLoader.strict().decode("two", new byte[]{'a', 'b', (byte) 0xC3, 'b'}),
                LoadProblem.Kind.MALFORMED_INPUT, 2, "C3");
    }

    @Test
    @DisplayName("UTF-8 reports truncated, surrogate, overlong and partial-mark sequences literally")
    void reportsMalformedUtf8Details() {
        assertFailure(SourceLoader.strict().decode("tail", new byte[]{'a', (byte) 0xE2, (byte) 0x82}),
                LoadProblem.Kind.MALFORMED_INPUT, 1, "E2 82");
        assertFailure(SourceLoader.strict().decode("cesu", new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0x80}),
                LoadProblem.Kind.MALFORMED_INPUT, 0, "ED A0 80");
        assertFailure(SourceLoader.strict().decode("overlong", new byte[]{(byte) 0xC0, (byte) 0x80}),
                LoadProblem.Kind.MALFORMED_INPUT, 0, "C0");
        assertFailure(SourceLoader.strict().decode("partial", new byte[]{(byte) 0xEF, (byte) 0xBB}),
                LoadProblem.Kind.MALFORMED_INPUT, 0, "EF BB");
    }

    @Test
    @DisplayName("matching UTF-8 marks are stripped while kept marks decode as U+FEFF")
    void handlesUtf8MarkByPolicy() {
        final byte[] marked = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'h'};
        final LoadResult.Loaded stripped = loaded(SourceLoader.strict().decode("strip", marked));
        final LoadResult.Loaded kept = loaded(SourceLoader.strict()
                .withBomPolicy(BomPolicy.KEEP)
                .decode("keep", marked));
        final LoadResult.Loaded onlyMark = loaded(SourceLoader.strict().decode(
                "empty", new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}));

        assertAll(
                () -> assertThat(stripped.text().asString()).isEqualTo("h"),
                () -> assertThat(stripped.text().bomLength()).isEqualTo(3),
                () -> assertThat(stripped.charset()).isEqualTo(StandardCharsets.UTF_8),
                () -> assertThat(kept.text().asString()).isEqualTo("\uFEFFh"),
                () -> assertThat(kept.text().bomLength()).isZero(),
                () -> assertThat(onlyMark.text().asString()).isEmpty(),
                () -> assertThat(onlyMark.text().bomLength()).isEqualTo(3));
    }

    @Test
    @DisplayName("a contradictory mark fails under stripping and selects a charset under detection")
    void handlesContradictoryMarkByPolicy() {
        final byte[] marked = {(byte) 0xFF, (byte) 0xFE, 'a', 0};
        final LoadResult failed = SourceLoader.strict().decode("wrong", marked);
        final LoadResult.Loaded detected = loaded(SourceLoader.strict()
                .withBomPolicy(BomPolicy.DETECT)
                .decode("detected", marked));

        assertAll(
                () -> assertFailure(failed, LoadProblem.Kind.UNEXPECTED_BYTE_ORDER_MARK, 0,
                        "UTF-16LE byte order mark, but decoding as UTF-8"),
                () -> assertThat(detected.text().asString()).isEqualTo("a"),
                () -> assertThat(detected.text().bomLength()).isEqualTo(2),
                () -> assertThat(detected.charset()).isEqualTo(StandardCharsets.UTF_16LE));
    }

    @Test
    @DisplayName("detection prefers a four-byte UTF-32LE mark over its UTF-16LE prefix")
    void detectsUtf32BeforeUtf16() {
        final byte[] bytes = {
                (byte) 0xFF, (byte) 0xFE, 0, 0,
                0x61, 0, 0, 0
        };
        final LoadResult.Loaded result = loaded(SourceLoader.strict()
                .withBomPolicy(BomPolicy.DETECT)
                .decode("utf32", bytes));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("a"),
                () -> assertThat(result.text().bomLength()).isEqualTo(4),
                () -> assertThat(result.charset().name()).isEqualTo("UTF-32LE"));
    }

    @Test
    @DisplayName("a configured UTF-16LE mark wins before generic four-byte detection")
    void configuredUtf16MarkWins() {
        final byte[] bytes = {(byte) 0xFF, (byte) 0xFE, 0, 0};
        final LoadResult.Loaded result = loaded(SourceLoader.strict()
                .withCharset(StandardCharsets.UTF_16LE)
                .decode("utf16", bytes));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\0"),
                () -> assertThat(result.text().bomLength()).isEqualTo(2),
                () -> assertThat(result.charset()).isEqualTo(StandardCharsets.UTF_16LE));
    }

    @Test
    @DisplayName("consecutive exact Unicode marks preserve the JDK decoder behavior after loader stripping")
    void consecutiveMarksUseDecoderBehavior() {
        final byte[] utf32 = {
                (byte) 0xFF, (byte) 0xFE, 0, 0,
                (byte) 0xFF, (byte) 0xFE, 0, 0,
                0x61, 0, 0, 0
        };
        final byte[] utf16 = {
                (byte) 0xFF, (byte) 0xFE,
                (byte) 0xFF, (byte) 0xFE,
                0x61, 0
        };
        final LoadResult.Loaded decoded32 = loaded(SourceLoader.strict()
                .withBomPolicy(BomPolicy.DETECT)
                .decode("utf32", utf32));
        final LoadResult.Loaded decoded16 = loaded(SourceLoader.strict()
                .withBomPolicy(BomPolicy.DETECT)
                .decode("utf16", utf16));

        assertAll(
                () -> assertThat(decoded32.text().asString()).isEqualTo("a"),
                () -> assertThat(decoded32.text().bomLength()).isEqualTo(4),
                () -> assertThat(decoded16.text().asString()).isEqualTo("\uFEFFa"),
                () -> assertThat(decoded16.text().bomLength()).isEqualTo(2));
    }

    @Test
    @DisplayName("stripping refines generic UTF-16 while unmarked generic UTF-16 stays big-endian")
    void refinesGenericUtf16OnlyForAMark() {
        final SourceLoader loader = SourceLoader.strict().withCharset(StandardCharsets.UTF_16);
        final byte[] markedLittleEndian = {(byte) 0xFF, (byte) 0xFE, 0x61, 0};
        final byte[] unmarkedBigEndian = {0, 0x61};
        final LoadResult.Loaded marked = loaded(loader.decode("marked", markedLittleEndian));
        final LoadResult.Loaded unmarked = loaded(loader.decode("unmarked", unmarkedBigEndian));

        assertAll(
                () -> assertThat(marked.text().asString()).isEqualTo("a"),
                () -> assertThat(marked.charset()).isEqualTo(StandardCharsets.UTF_16LE),
                () -> assertThat(marked.text().bomLength()).isEqualTo(2),
                () -> assertThat(unmarked.text().asString()).isEqualTo("a"),
                () -> assertThat(unmarked.charset()).isEqualTo(StandardCharsets.UTF_16),
                () -> assertThat(unmarked.text().bomLength()).isZero());
    }

    @Test
    @DisplayName("keeping a generic UTF-16 mark leaves consumption to the decoder and records zero stripped bytes")
    void keepLeavesGenericUtf16MarkToDecoder() {
        final byte[] bytes = {(byte) 0xFF, (byte) 0xFE, 0x61, 0};
        final LoadResult.Loaded result = loaded(SourceLoader.strict()
                .withCharset(StandardCharsets.UTF_16)
                .withBomPolicy(BomPolicy.KEEP)
                .decode("keep", bytes));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("a"),
                () -> assertThat(result.text().bomLength()).isZero(),
                () -> assertThat(result.charset()).isEqualTo(StandardCharsets.UTF_16));
    }

    @Test
    @DisplayName("a decoder error reported while flushing has an explicit end-of-input detail")
    void flushErrorHasEndOfInputDetail() {
        final LoadResult result = SourceLoader.strict()
                .withCharset(new FlushErrorCharset())
                .decode("flush", new byte[]{'a'});

        assertFailure(result, LoadProblem.Kind.MALFORMED_INPUT, 1,
                "decoder reported malformed input after end of input");
    }

    @Test
    @DisplayName("keeping exact UTF-16 preserves a mark while exact UTF-32 drops it in the decoder")
    void keepPinsExactUtf16AndUtf32DecoderBehavior() {
        final LoadResult.Loaded utf16Le = loaded(SourceLoader.strict()
                .withCharset(StandardCharsets.UTF_16LE)
                .withBomPolicy(BomPolicy.KEEP)
                .decode("utf16le", new byte[]{(byte) 0xFF, (byte) 0xFE, 0x61, 0}));
        final LoadResult.Loaded utf16Be = loaded(SourceLoader.strict()
                .withCharset(StandardCharsets.UTF_16BE)
                .withBomPolicy(BomPolicy.KEEP)
                .decode("utf16be", new byte[]{(byte) 0xFE, (byte) 0xFF, 0, 0x61}));
        final LoadResult.Loaded utf32Le = loaded(SourceLoader.strict()
                .withCharset(Charset.forName("UTF-32LE"))
                .withBomPolicy(BomPolicy.KEEP)
                .decode("utf32le", new byte[]{(byte) 0xFF, (byte) 0xFE, 0, 0, 0x61, 0, 0, 0}));
        final LoadResult.Loaded utf32Be = loaded(SourceLoader.strict()
                .withCharset(Charset.forName("UTF-32BE"))
                .withBomPolicy(BomPolicy.KEEP)
                .decode("utf32be", new byte[]{0, 0, (byte) 0xFE, (byte) 0xFF, 0, 0, 0, 0x61}));

        assertAll(
                () -> assertThat(utf16Le.text().asString()).isEqualTo("\uFEFFa"),
                () -> assertThat(utf16Be.text().asString()).isEqualTo("\uFEFFa"),
                () -> assertThat(utf32Le.text().asString()).isEqualTo("a"),
                () -> assertThat(utf32Be.text().asString()).isEqualTo("a"),
                () -> assertThat(utf16Le.text().bomLength()).isZero(),
                () -> assertThat(utf16Be.text().bomLength()).isZero(),
                () -> assertThat(utf32Le.text().bomLength()).isZero(),
                () -> assertThat(utf32Be.text().bomLength()).isZero());
    }

    @Test
    @DisplayName("a decoder-reported byte range longer than sixteen ends with the documented ellipsis")
    void truncatesLongOffendingByteDetailsWithAnEllipsis() {
        final byte[] bytes = new byte[17];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) index;
        }

        final LoadResult result = SourceLoader.strict()
                .withCharset(new LongMalformedCharset())
                .decode("long-error", bytes);

        assertFailure(result, LoadProblem.Kind.MALFORMED_INPUT, 0,
                "00 01 02 03 04 05 06 07 08 09 0A 0B 0C 0D 0E 0F ...");
    }

    @Test
    @DisplayName("generic UTF-16 and UTF-32 accept and refine both endian marks")
    void genericCharsetsAcceptBothEndianMarks() {
        final SourceLoader utf16 = SourceLoader.strict().withCharset(StandardCharsets.UTF_16);
        final SourceLoader utf32 = SourceLoader.strict().withCharset(Charset.forName("UTF-32"));
        final LoadResult.Loaded utf16Be = loaded(utf16.decode(
                "utf16be", new byte[]{(byte) 0xFE, (byte) 0xFF, 0, 0x61}));
        final LoadResult.Loaded utf16Le = loaded(utf16.decode(
                "utf16le", new byte[]{(byte) 0xFF, (byte) 0xFE, 0x61, 0}));
        final LoadResult.Loaded utf32Be = loaded(utf32.decode(
                "utf32be", new byte[]{0, 0, (byte) 0xFE, (byte) 0xFF, 0, 0, 0, 0x61}));
        final LoadResult.Loaded utf32Le = loaded(utf32.decode(
                "utf32le", new byte[]{(byte) 0xFF, (byte) 0xFE, 0, 0, 0x61, 0, 0, 0}));

        assertAll(
                () -> assertThat(utf16Be.text().asString()).isEqualTo("a"),
                () -> assertThat(utf16Be.charset()).isEqualTo(StandardCharsets.UTF_16BE),
                () -> assertThat(utf16Le.text().asString()).isEqualTo("a"),
                () -> assertThat(utf16Le.charset()).isEqualTo(StandardCharsets.UTF_16LE),
                () -> assertThat(utf32Be.text().asString()).isEqualTo("a"),
                () -> assertThat(utf32Be.charset().name()).isEqualTo("UTF-32BE"),
                () -> assertThat(utf32Le.text().asString()).isEqualTo("a"),
                () -> assertThat(utf32Le.charset().name()).isEqualTo("UTF-32LE"),
                () -> assertThat(utf16Be.text().bomLength()).isEqualTo(2),
                () -> assertThat(utf32Be.text().bomLength()).isEqualTo(4));
    }

    @Test
    @DisplayName("a charset without its own standard mark rejects a leading Unicode mark under stripping")
    void charsetWithoutMarkRejectsUnicodeMark() {
        final LoadResult result = SourceLoader.strict()
                .withCharset(StandardCharsets.ISO_8859_1)
                .decode("latin", new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a'});

        assertFailure(result, LoadProblem.Kind.UNEXPECTED_BYTE_ORDER_MARK, 0,
                "UTF-8 byte order mark, but decoding as ISO-8859-1");
    }

    @Test
    @DisplayName("the byte limit accepts the boundary, rejects one over and handles a zero limit")
    void enforcesDecodeByteLimit() {
        final SourceLoader two = SourceLoader.strict().withMaxBytes(2);
        final LoadResult.Loaded exact = loaded(two.decode("exact", new byte[]{'a', 'b'}));
        final LoadResult over = two.decode("over", new byte[]{'a', 'b', 'c'});
        final SourceLoader zero = SourceLoader.strict().withMaxBytes(0);

        assertAll(
                () -> assertThat(exact.text().asString()).isEqualTo("ab"),
                () -> assertFailure(over, LoadProblem.Kind.TOO_LARGE, 2, "more than 2 bytes"),
                () -> assertThat(loaded(zero.decode("empty", new byte[0])).text().asString()).isEmpty(),
                () -> assertFailure(zero.decode("one", new byte[]{'a'}),
                        LoadProblem.Kind.TOO_LARGE, 0, "more than 0 bytes"));
    }

    @Test
    @DisplayName("stream reading accepts exactly the configured byte limit")
    void streamAcceptsExactByteLimit() {
        final LoadResult.Loaded result = loaded(SourceLoader.strict()
                .withMaxBytes(2)
                .read("stream", new ByteArrayInputStream(new byte[]{'a', 'b'})));

        assertThat(result.text().asString()).isEqualTo("ab");
    }

    @Test
    @DisplayName("loading a file beyond the byte limit returns a size failure")
    void fileOverByteLimitIsRejected() throws IOException {
        final Path file = this.tempDirectory.resolve("oversized.txt");
        Files.write(file, new byte[]{'a', 'b', 'c'});

        final LoadResult result = SourceLoader.strict().withMaxBytes(2).load(file, "oversized-file");

        assertFailure(result, LoadProblem.Kind.TOO_LARGE, 2, "more than 2 bytes");
    }

    @Test
    @DisplayName("a clamped bulk-read capacity uses one scalar size probe only at the maximum limit")
    void checksOneAdditionalByteAfterAClampedBulkRead() throws IOException {
        final InputStream oversized = new ByteArrayInputStream(new byte[]{'x'});
        final InputStream exact = new ByteArrayInputStream(new byte[0]);
        final InputStream ordinary = new ByteArrayInputStream(new byte[]{'x'});

        assertAll(
                () -> assertThat(SourceLoader.hasExtraByteAfterClampedRead(
                        Integer.MAX_VALUE - 8, Integer.MAX_VALUE - 8, Integer.MAX_VALUE - 8, oversized)).isTrue(),
                () -> assertThat(SourceLoader.hasExtraByteAfterClampedRead(
                        Integer.MAX_VALUE - 8, Integer.MAX_VALUE - 8, Integer.MAX_VALUE - 8, exact)).isFalse(),
                () -> assertThat(SourceLoader.hasExtraByteAfterClampedRead(3, 4, 4, ordinary)).isFalse(),
                () -> assertThat(ordinary.read()).isEqualTo('x'));
    }

    @Test
    @Timeout(60)
    @DisplayName("an endless stream stops after reading one byte beyond a small limit")
    void endlessStreamIsBounded() {
        final int[] reads = {0};
        final InputStream endless = new InputStream() {
            /**
             * Supplies one byte when a caller uses the scalar operation.
             *
             * @return the ASCII byte for {@code a}
             */
            @Override
            public int read() {
                reads[0]++;
                return 'a';
            }

            /**
             * Fills every requested position so bounded bulk reads complete deterministically.
             *
             * @param target the destination array
             * @param offset the first destination position
             * @param length the requested byte count
             * @return {@code length}
             */
            @Override
            public int read(@NotNull final byte[] target, final int offset, final int length) {
                for (int index = 0; index < length; index++) {
                    target[offset + index] = 'a';
                }
                reads[0] += length;
                return length;
            }
        };

        final LoadResult result = SourceLoader.strict().withMaxBytes(4).read("endless", endless);

        assertAll(
                () -> assertFailure(result, LoadProblem.Kind.TOO_LARGE, 4, "more than 4 bytes"),
                () -> assertThat(reads[0]).isEqualTo(5));
    }

    @Test
    @DisplayName("decoded-text capacity failures preserve their byte offset and fixed detail")
    void decodedTextCapacityFailureHasStableProblem() {
        final LoadResult.Failed result = SourceLoader.outputTooLarge("decoded", 23);

        assertThat(result.problem()).isEqualTo(new LoadProblem(
                "decoded", LoadProblem.Kind.TOO_LARGE, 23,
                "decoded text exceeds maximum supported length"));
    }

    @Test
    @DisplayName("empty input decodes under every mark and malformed-input policy with a zero limit")
    void emptyInputAlwaysDecodes() {
        for (final BomPolicy bomPolicy : BomPolicy.values()) {
            for (final MalformedInputPolicy malformed : MalformedInputPolicy.values()) {
                final LoadResult.Loaded result = loaded(SourceLoader.strict()
                        .withCharset(StandardCharsets.UTF_16)
                        .withBomPolicy(bomPolicy)
                        .withMalformedInput(malformed)
                        .withMaxBytes(0)
                        .decode("empty", new byte[0]));
                assertAll(
                        () -> assertThat(result.text().asString()).isEmpty(),
                        () -> assertThat(result.text().bomLength()).isZero(),
                        () -> assertThat(result.replacedMalformedInput()).isFalse());
            }
        }
    }

    @Test
    @DisplayName("replacement distinguishes inserted U+FFFD from a correctly encoded U+FFFD")
    void replacementFlagTracksActualErrors() {
        final SourceLoader loader = SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE);
        final LoadResult.Loaded legitimate = loaded(loader.decode(
                "legitimate", new byte[]{'a', (byte) 0xEF, (byte) 0xBF, (byte) 0xBD, 'b'}));
        final LoadResult.Loaded replaced = loaded(loader.decode(
                "replaced", new byte[]{'a', (byte) 0xC3, 'b'}));

        assertAll(
                () -> assertThat(legitimate.text().asString()).isEqualTo("a\uFFFDb"),
                () -> assertThat(legitimate.replacedMalformedInput()).isFalse(),
                () -> assertThat(replaced.text().asString()).isEqualTo("a\uFFFDb"),
                () -> assertThat(replaced.replacedMalformedInput()).isTrue());
    }

    @Test
    @DisplayName("replacement continues past every malformed sequence and preserves an encoded U+FFFD")
    void replacementMatchesDecoderReplacementAcrossMixedInput() {
        final byte[] bytes = {
                'a', (byte) 0xC3, 'b',
                (byte) 0xEF, (byte) 0xBF, (byte) 0xBD,
                'c', (byte) 0xE2, (byte) 0x82, (byte) 0xFF, (byte) 0xFE, 'd'
        };
        final LoadResult.Loaded result = loaded(SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .decode("mixed", bytes));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("a\uFFFDb\uFFFDc\uFFFD\uFFFD\uFFFDd"),
                () -> assertThat(result.replacedMalformedInput()).isTrue());
    }

    @Test
    @DisplayName("strict failure optionally carries full replacement text with the same name and stripped mark")
    void replacementOnFailureCarriesDecodedText() {
        final byte[] bytes = {
                (byte) 0xEF, (byte) 0xBB, (byte) 0xBF,
                'a', (byte) 0xC3, 'b'
        };
        final LoadResult.Failed result = failed(SourceLoader.strict()
                .withReplacementOnFailure(true)
                .decode("memory", bytes));

        assertAll(
                () -> assertThat(result.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(result.problem().byteOffset()).isEqualTo(4),
                () -> assertThat(result.problem().detail()).isEqualTo("C3"),
                () -> assertThat(result.replacement()).isNotNull(),
                () -> assertThat(result.replacement().name()).isEqualTo("memory"),
                () -> assertThat(result.replacement().asString()).isEqualTo("a\uFFFDb"),
                () -> assertThat(result.replacement().bomLength()).isEqualTo(3));
    }

    @Test
    @DisplayName("replacement text remains absent for size, I/O and unexpected-mark failures")
    void replacementDoesNotApplyToNonCodingFailures() {
        final SourceLoader loader = SourceLoader.strict()
                .withMaxBytes(1)
                .withReplacementOnFailure(true);
        final LoadResult.Failed size = failed(loader.decode("size", new byte[]{'a', 'b'}));
        final LoadResult.Failed mark = failed(SourceLoader.strict()
                .withReplacementOnFailure(true)
                .decode("mark", new byte[]{(byte) 0xFF, (byte) 0xFE, 'a', 0}));
        final LoadResult.Failed io = failed(loader.read("io", new ThrowingInputStream()));

        assertAll(
                () -> assertThat(size.replacement()).isNull(),
                () -> assertThat(mark.replacement()).isNull(),
                () -> assertThat(io.replacement()).isNull());
    }

    @Test
    @DisplayName("IBM290 unmappable bytes report or replace when that non-base charset is installed")
    void handlesUnmappableCharacterOutsideJavaBase() {
        Assumptions.assumeTrue(Charset.isSupported("IBM290"), "IBM290 is not installed");
        final Charset charset = Charset.forName("IBM290");
        final byte[] bytes = {0x57};
        final LoadResult reported = SourceLoader.strict().withCharset(charset).decode("ibm", bytes);
        final LoadResult.Loaded replaced = loaded(SourceLoader.strict()
                .withCharset(charset)
                .withMalformedInput(MalformedInputPolicy.REPLACE)
                .decode("ibm", bytes));
        final LoadResult.Failed withReplacement = failed(SourceLoader.strict()
                .withCharset(charset)
                .withReplacementOnFailure(true)
                .decode("ibm", bytes));

        assertAll(
                () -> assertFailure(reported, LoadProblem.Kind.UNMAPPABLE_CHARACTER, 0, "57"),
                () -> assertThat(replaced.text().asString()).isEqualTo("\uFFFD"),
                () -> assertThat(replaced.replacedMalformedInput()).isTrue(),
                () -> assertThat(withReplacement.problem().kind())
                        .isEqualTo(LoadProblem.Kind.UNMAPPABLE_CHARACTER),
                () -> assertThat(withReplacement.replacement()).isNotNull(),
                () -> assertThat(withReplacement.replacement().asString()).isEqualTo("\uFFFD"));
    }

    @Test
    @DisplayName("UTF-16LE reports odd tails and clamps a four-byte malformed surrogate sequence")
    void reportsMalformedUtf16WithoutReadingPastInput() {
        final SourceLoader loader = SourceLoader.strict().withCharset(StandardCharsets.UTF_16LE);

        assertFailure(loader.decode("odd", new byte[]{0x61, 0, 0x62}),
                LoadProblem.Kind.MALFORMED_INPUT, 2, "62");
        assertFailure(loader.decode("surrogate", new byte[]{0, (byte) 0xD8, 0x61, 0}),
                LoadProblem.Kind.MALFORMED_INPUT, 0, "00 D8 61 00");
    }

    @Test
    @DisplayName("a four-byte UTF-8 scalar decodes to two UTF-16 code units")
    void decodesSupplementaryCodePoint() {
        final LoadResult.Loaded result = loaded(SourceLoader.strict().decode(
                "emoji", new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\uD83D\uDE00"),
                () -> assertThat(result.text().length()).isEqualTo(2));
    }

    @Test
    @DisplayName("path loading uses the path or explicit name and returns missing files as values")
    void loadsPathsAndNamesResults() throws IOException {
        final Path file = this.tempDirectory.resolve("source.txt");
        Files.write(file, new byte[]{'o', 'k'});
        final LoadResult.Loaded implicit = loaded(SourceLoader.strict().load(file));
        final LoadResult.Loaded explicit = loaded(SourceLoader.strict().load(file, "shown"));
        final Path missing = this.tempDirectory.resolve("missing.txt");
        final LoadResult.Failed absent = failed(SourceLoader.strict().load(missing, "missing-name"));

        assertAll(
                () -> assertThat(implicit.text().name()).isEqualTo(file.toString()),
                () -> assertThat(implicit.text().asString()).isEqualTo("ok"),
                () -> assertThat(explicit.text().name()).isEqualTo("shown"),
                () -> assertThat(absent.problem()).isEqualTo(new LoadProblem(
                        "missing-name", LoadProblem.Kind.IO, -1, "no such file")));
    }

    @Test
    @DisplayName("loading a directory returns an I/O failure on platforms that reject it while opening or reading")
    void directoryIsAnIoFailure() {
        final LoadResult.Failed result = failed(SourceLoader.strict().load(this.tempDirectory, "directory"));

        assertAll(
                () -> assertThat(result.problem().name()).isEqualTo("directory"),
                () -> assertThat(result.problem().kind()).isEqualTo(LoadProblem.Kind.IO),
                () -> assertThat(result.problem().byteOffset()).isEqualTo(-1),
                () -> assertThat(result.problem().detail()).isNotBlank());
    }

    @Test
    @DisplayName("read returns I/O exceptions with their class and message and does not throw")
    void readConvertsIoException() {
        final LoadResult.Failed result = failed(SourceLoader.strict().read("broken", new ThrowingInputStream()));

        assertThat(result.problem()).isEqualTo(new LoadProblem(
                "broken", LoadProblem.Kind.IO, -1, "IOException: broken read"));
    }

    @Test
    @DisplayName("read never closes its caller-owned stream")
    void readLeavesStreamOpen() {
        final AtomicBoolean closed = new AtomicBoolean();
        final InputStream input = new ByteArrayInputStream(new byte[]{'x'}) {
            /**
             * Records a close call before delegating to the in-memory stream.
             *
             * @throws IOException if the delegated close fails
             */
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };

        final LoadResult.Loaded result = loaded(SourceLoader.strict().read("stream", input));

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("x"),
                () -> assertThat(closed).isFalse());
    }

    @Test
    @DisplayName("load closes its owned stream and returns close failures as I/O problems")
    void loadClosesStreamAndConvertsCloseFailure() {
        final AtomicBoolean closed = new AtomicBoolean();
        final LoadResult.Failed result = failed(SourceLoader.strict().load(
                new InputStreamPath(new CloseFailingInputStream(closed)), "close-failure"));

        assertAll(
                () -> assertThat(closed).isTrue(),
                () -> assertThat(result.problem()).isEqualTo(new LoadProblem(
                        "close-failure", LoadProblem.Kind.IO, -1, "IOException: broken close")));
    }

    @Test
    @DisplayName("decode neither modifies nor retains the caller's byte array")
    void byteArrayIsNeitherModifiedNorRetained() {
        final byte[] bytes = {'a'};
        final byte[] original = bytes.clone();
        final LoadResult.Loaded result = loaded(SourceLoader.strict().decode("memory", bytes));

        assertThat(bytes).containsExactly(original);
        bytes[0] = 'z';
        assertThat(result.text().asString()).isEqualTo("a");
    }

    @Test
    @Timeout(60)
    @DisplayName("one loader produces equal results concurrently without sharing decoder state")
    void decodingIsThreadSafeAndDeterministic() throws InterruptedException {
        final SourceLoader loader = SourceLoader.strict()
                .withMalformedInput(MalformedInputPolicy.REPLACE);
        final byte[] bytes = {'a', (byte) 0xC3, 'b'};
        final LoadResult expected = loader.decode("shared", bytes);
        final CountDownLatch start = new CountDownLatch(1);
        final LoadResult[] results = new LoadResult[8];
        final Throwable[] failures = new Throwable[8];
        final Thread[] threads = new Thread[8];
        for (int index = 0; index < threads.length; index++) {
            final int slot = index;
            threads[index] = Thread.ofPlatform().name("source-loader-" + index).start(() -> {
                try {
                    start.await();
                    results[slot] = loader.decode("shared", bytes);
                } catch (final InterruptedException exception) {
                    failures[slot] = exception;
                    Thread.currentThread().interrupt();
                } catch (final Throwable exception) {
                    failures[slot] = exception;
                }
            });
        }

        start.countDown();
        for (final Thread thread : threads) {
            thread.join();
        }

        assertAll(
                () -> assertThat(failures).containsOnlyNulls(),
                () -> assertThat(results).containsOnly(expected),
                () -> assertThat(loader.decode("shared", bytes)).isEqualTo(expected));
    }

    private static void assertSettings(@NotNull final SourceLoader loader, @NotNull final Charset charset,
                                       @NotNull final BomPolicy bomPolicy,
                                       @NotNull final MalformedInputPolicy malformedInput,
                                       final long maxBytes, final boolean replacementOnFailure) {
        assertAll(
                () -> assertThat(loader.charset()).isEqualTo(charset),
                () -> assertThat(loader.bomPolicy()).isEqualTo(bomPolicy),
                () -> assertThat(loader.malformedInput()).isEqualTo(malformedInput),
                () -> assertThat(loader.maxBytes()).isEqualTo(maxBytes),
                () -> assertThat(loader.replacementOnFailure()).isEqualTo(replacementOnFailure));
    }

    private static void assertFailure(@NotNull final LoadResult result, @NotNull final LoadProblem.Kind kind,
                                      final long offset, @NotNull final String detail) {
        final LoadResult.Failed failed = failed(result);
        assertAll(
                () -> assertThat(failed.problem().kind()).isEqualTo(kind),
                () -> assertThat(failed.problem().byteOffset()).isEqualTo(offset),
                () -> assertThat(failed.problem().detail()).isEqualTo(detail),
                () -> assertThat(failed.replacement()).isNull());
    }

    @NotNull
    private static LoadResult.Loaded loaded(@NotNull final LoadResult result) {
        assertThat(result).isInstanceOf(LoadResult.Loaded.class);
        return (LoadResult.Loaded) result;
    }

    @NotNull
    private static LoadResult.Failed failed(@NotNull final LoadResult result) {
        assertThat(result).isInstanceOf(LoadResult.Failed.class);
        return (LoadResult.Failed) result;
    }

    /**
     * Supplies a path whose provider returns one test-owned input stream.
     *
     * <p>Only {@link #getFileSystem()} participates in {@link Files#newInputStream(Path, OpenOption...)}. Every other
     * operation fails deliberately so the fixture cannot hide an unintended path operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InputStreamPath implements Path {

        /**
         * File system exposing the one stream-producing provider.
         */
        @NotNull
        private final FileSystem fileSystem;

        /**
         * Creates a path backed by the supplied stream.
         *
         * @param input the stream returned by the path's provider
         */
        private InputStreamPath(@NotNull final InputStream input) {
            this.fileSystem = new InputStreamFileSystem(input);
        }

        /**
         * Returns the fixture file system.
         *
         * @return the file system used to open the stream
         */
        @NotNull
        @Override
        public FileSystem getFileSystem() {
            return this.fileSystem;
        }

        /**
         * Reports that this fixture path is relative.
         *
         * @return {@code false} because this fixture has no root
         */
        @Override
        public boolean isAbsolute() {
            return false;
        }

        /**
         * Rejects root lookup outside the stream-opening path.
         *
         * @return no root because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getRoot() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects file-name lookup outside the stream-opening path.
         *
         * @return no file name because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getFileName() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects parent lookup outside the stream-opening path.
         *
         * @return no parent because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getParent() {
            throw unsupportedPathOperation();
        }

        /**
         * Reports that this fixture path has no name elements.
         *
         * @return zero
         */
        @Override
        public int getNameCount() {
            return 0;
        }

        /**
         * Rejects name lookup outside the stream-opening path.
         *
         * @param index the requested name index
         * @return no name because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getName(final int index) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects subpath creation outside the stream-opening path.
         *
         * @param beginIndex the first requested name index
         * @param endIndex the exclusive final requested name index
         * @return no subpath because the operation is unsupported
         */
        @NotNull
        @Override
        public Path subpath(final int beginIndex, final int endIndex) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects prefix comparison outside the stream-opening path.
         *
         * @param other the possible prefix
         * @return no comparison result because the operation is unsupported
         */
        @Override
        public boolean startsWith(@NotNull final Path other) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects suffix comparison outside the stream-opening path.
         *
         * @param other the possible suffix
         * @return no comparison result because the operation is unsupported
         */
        @Override
        public boolean endsWith(@NotNull final Path other) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects normalization outside the stream-opening path.
         *
         * @return no normalized path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path normalize() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects path resolution outside the stream-opening path.
         *
         * @param other the path to resolve
         * @return no resolved path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path resolve(@NotNull final Path other) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects relativization outside the stream-opening path.
         *
         * @param other the target path
         * @return no relative path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path relativize(@NotNull final Path other) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects URI conversion outside the stream-opening path.
         *
         * @return no URI because the operation is unsupported
         */
        @NotNull
        @Override
        public URI toUri() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects absolute-path conversion outside the stream-opening path.
         *
         * @return no absolute path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path toAbsolutePath() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects real-path lookup outside the stream-opening path.
         *
         * @param options the link-handling options
         * @return no real path because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public Path toRealPath(@NotNull final LinkOption... options) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects watch registration outside the stream-opening path.
         *
         * @param watcher the watch service
         * @param events the event kinds to observe
         * @param modifiers the registration modifiers
         * @return no watch key because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public WatchKey register(@NotNull final WatchService watcher,
                                 @NotNull final WatchEvent.Kind<?>[] events,
                                 @NotNull final WatchEvent.Modifier... modifiers) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Returns the empty iterator for a path with no elements.
         *
         * @return an iterator containing no paths
         */
        @NotNull
        @Override
        public Iterator<Path> iterator() {
            return List.<Path>of().iterator();
        }

        /**
         * Rejects ordering comparison outside the stream-opening path.
         *
         * @param other the path to compare
         * @return no ordering result because the operation is unsupported
         */
        @Override
        public int compareTo(@NotNull final Path other) {
            throw unsupportedPathOperation();
        }
    }

    /**
     * Provides the minimum file-system contract needed to route opening through the test provider.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InputStreamFileSystem extends FileSystem {

        /**
         * Provider that supplies the stream owned by the path loader.
         */
        @NotNull
        private final FileSystemProvider provider;

        /**
         * Creates an open fixture file system.
         *
         * @param input the stream supplied when the path is opened
         */
        private InputStreamFileSystem(@NotNull final InputStream input) {
            this.provider = new InputStreamFileSystemProvider(input);
        }

        /**
         * Returns the provider that opens the fixture stream.
         *
         * @return the stream-producing provider
         */
        @NotNull
        @Override
        public FileSystemProvider provider() {
            return this.provider;
        }

        /**
         * Closes no resources because this fixture file system is permanently open.
         *
         */
        @Override
        public void close() {
        }

        /**
         * Reports that this fixture file system remains open.
         *
         * @return {@code true}
         */
        @Override
        public boolean isOpen() {
            return true;
        }

        /**
         * Reports that this fixture file system permits no writes.
         *
         * @return {@code true}
         */
        @Override
        public boolean isReadOnly() {
            return true;
        }

        /**
         * Returns the fixture path separator.
         *
         * @return the slash separator
         */
        @NotNull
        @Override
        public String getSeparator() {
            return "/";
        }

        /**
         * Returns no root directories for this fixture.
         *
         * @return an empty iterable
         */
        @NotNull
        @Override
        public Iterable<Path> getRootDirectories() {
            return List.of();
        }

        /**
         * Returns no file stores for this fixture.
         *
         * @return an empty iterable
         */
        @NotNull
        @Override
        public Iterable<FileStore> getFileStores() {
            return List.of();
        }

        /**
         * Returns no supported attribute views for this fixture.
         *
         * @return an empty set
         */
        @NotNull
        @Override
        public Set<String> supportedFileAttributeViews() {
            return Set.of();
        }

        /**
         * Rejects path creation outside the stream-opening path.
         *
         * @param first the first path component
         * @param more the remaining path components
         * @return no path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getPath(@NotNull final String first, @NotNull final String... more) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects matcher creation outside the stream-opening path.
         *
         * @param syntaxAndPattern the requested matcher expression
         * @return no matcher because the operation is unsupported
         */
        @NotNull
        @Override
        public PathMatcher getPathMatcher(@NotNull final String syntaxAndPattern) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects principal lookup outside the stream-opening path.
         *
         * @return no lookup service because the operation is unsupported
         */
        @NotNull
        @Override
        public UserPrincipalLookupService getUserPrincipalLookupService() {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects watch-service creation outside the stream-opening path.
         *
         * @return no watch service because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public WatchService newWatchService() throws IOException {
            throw unsupportedPathOperation();
        }
    }

    /**
     * Returns a fixed input stream from {@link #newInputStream(Path, OpenOption...)}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InputStreamFileSystemProvider extends FileSystemProvider {

        /**
         * Stream returned by the only supported provider operation.
         */
        @NotNull
        private final InputStream input;

        /**
         * Creates a provider that returns the supplied stream once opened.
         *
         * @param input the stream to return
         */
        private InputStreamFileSystemProvider(@NotNull final InputStream input) {
            this.input = input;
        }

        /**
         * Returns the private scheme identifying this fixture provider.
         *
         * @return the fixture scheme name
         */
        @NotNull
        @Override
        public String getScheme() {
            return "input-stream-test";
        }

        /**
         * Rejects file-system creation outside the stream-opening path.
         *
         * @param uri the requested file-system URI
         * @param environment the provider environment
         * @return no file system because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public FileSystem newFileSystem(@NotNull final URI uri, @NotNull final Map<String, ?> environment)
                throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects file-system lookup outside the stream-opening path.
         *
         * @param uri the requested file-system URI
         * @return no file system because the operation is unsupported
         */
        @NotNull
        @Override
        public FileSystem getFileSystem(@NotNull final URI uri) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects path lookup outside the stream-opening path.
         *
         * @param uri the requested path URI
         * @return no path because the operation is unsupported
         */
        @NotNull
        @Override
        public Path getPath(@NotNull final URI uri) {
            throw unsupportedPathOperation();
        }

        /**
         * Returns the stream supplied to this fixture.
         *
         * @param path the fixture path being opened
         * @param options the requested open options
         * @return the test-owned input stream
         */
        @NotNull
        @Override
        public InputStream newInputStream(@NotNull final Path path, @NotNull final OpenOption... options) {
            return this.input;
        }

        /**
         * Rejects channel opening outside the stream-opening path.
         *
         * @param path the fixture path
         * @param options the requested open options
         * @param attributes the requested file attributes
         * @return no channel because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public SeekableByteChannel newByteChannel(@NotNull final Path path,
                                                  @NotNull final Set<? extends OpenOption> options,
                                                  @NotNull final FileAttribute<?>... attributes) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects directory-stream opening outside the stream-opening path.
         *
         * @param directory the fixture directory
         * @param filter the requested entry filter
         * @return no directory stream because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public DirectoryStream<Path> newDirectoryStream(@NotNull final Path directory,
                                                          @NotNull final DirectoryStream.Filter<? super Path> filter)
                throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects directory creation outside the stream-opening path.
         *
         * @param directory the requested directory
         * @param attributes the requested file attributes
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void createDirectory(@NotNull final Path directory, @NotNull final FileAttribute<?>... attributes)
                throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects deletion outside the stream-opening path.
         *
         * @param path the fixture path
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void delete(@NotNull final Path path) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects copying outside the stream-opening path.
         *
         * @param source the source fixture path
         * @param target the target fixture path
         * @param options the requested copy options
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void copy(@NotNull final Path source, @NotNull final Path target,
                         @NotNull final CopyOption... options) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects moving outside the stream-opening path.
         *
         * @param source the source fixture path
         * @param target the target fixture path
         * @param options the requested move options
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void move(@NotNull final Path source, @NotNull final Path target,
                         @NotNull final CopyOption... options) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects identity comparison outside the stream-opening path.
         *
         * @param first the first fixture path
         * @param second the second fixture path
         * @return no identity result because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @Override
        public boolean isSameFile(@NotNull final Path first, @NotNull final Path second) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects hidden-state lookup outside the stream-opening path.
         *
         * @param path the fixture path
         * @return no hidden-state result because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @Override
        public boolean isHidden(@NotNull final Path path) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects file-store lookup outside the stream-opening path.
         *
         * @param path the fixture path
         * @return no file store because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public FileStore getFileStore(@NotNull final Path path) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects access checks outside the stream-opening path.
         *
         * @param path the fixture path
         * @param modes the requested access modes
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void checkAccess(@NotNull final Path path, @NotNull final AccessMode... modes) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects attribute-view lookup outside the stream-opening path.
         *
         * @param path the fixture path
         * @param type the requested view type
         * @param options the link-handling options
         * @return no view because the operation is unsupported
         */
        @Nullable
        @Override
        public <V extends FileAttributeView> V getFileAttributeView(@NotNull final Path path,
                                                                      @NotNull final Class<V> type,
                                                                      @NotNull final LinkOption... options) {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects typed attribute reads outside the stream-opening path.
         *
         * @param path the fixture path
         * @param type the requested attributes type
         * @param options the link-handling options
         * @return no attributes because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public <A extends BasicFileAttributes> A readAttributes(@NotNull final Path path,
                                                                 @NotNull final Class<A> type,
                                                                 @NotNull final LinkOption... options)
                throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects named attribute reads outside the stream-opening path.
         *
         * @param path the fixture path
         * @param attributes the requested attribute names
         * @param options the link-handling options
         * @return no attributes because the operation is unsupported
         * @throws IOException if a provider failure occurs
         */
        @NotNull
        @Override
        public Map<String, Object> readAttributes(@NotNull final Path path, @NotNull final String attributes,
                                                  @NotNull final LinkOption... options) throws IOException {
            throw unsupportedPathOperation();
        }

        /**
         * Rejects attribute writes outside the stream-opening path.
         *
         * @param path the fixture path
         * @param attribute the attribute name
         * @param value the requested value
         * @param options the link-handling options
         * @throws IOException if a provider failure occurs
         */
        @Override
        public void setAttribute(@NotNull final Path path, @NotNull final String attribute,
                                 @NotNull final Object value, @NotNull final LinkOption... options) throws IOException {
            throw unsupportedPathOperation();
        }
    }

    /**
     * Marks close calls and then throws a deterministic close-time failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CloseFailingInputStream extends ByteArrayInputStream {

        /**
         * Flag set before the close failure is thrown.
         */
        @NotNull
        private final AtomicBoolean closed;

        /**
         * Creates a stream containing one successfully readable byte.
         *
         * @param closed the flag set when closing begins
         */
        private CloseFailingInputStream(@NotNull final AtomicBoolean closed) {
            super(new byte[]{'x'});
            this.closed = closed;
        }

        /**
         * Marks the stream closed and throws the fixed failure.
         *
         * @throws IOException always with the fixed detail
         */
        @Override
        public void close() throws IOException {
            this.closed.set(true);
            throw new IOException("broken close");
        }
    }

    /**
     * Supplies a decoder that reports malformed input only after consuming all input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlushErrorCharset extends Charset {

        /**
         * Creates the test-only charset.
         */
        private FlushErrorCharset() {
            super("X-AETHER-FLUSH-ERROR", new String[0]);
        }

        /**
         * Reports whether this charset contains the supplied charset.
         *
         * @param charset the charset to inspect
         * @return {@code true} only for this test charset type
         */
        @Override
        public boolean contains(@NotNull final Charset charset) {
            return charset instanceof FlushErrorCharset;
        }

        /**
         * Creates a decoder that fails while flushing after consuming its input.
         *
         * @return the deterministic flush-failing decoder
         */
        @NotNull
        @Override
        public CharsetDecoder newDecoder() {
            return new FlushErrorDecoder(this);
        }

        /**
         * Rejects encoding because this fixture exercises decoding only.
         *
         * @return no encoder because encoding is outside this fixture's contract
         * @throws UnsupportedOperationException always because encoding is not used by this test
         */
        @NotNull
        @Override
        public CharsetEncoder newEncoder() {
            throw unsupportedPathOperation();
        }
    }

    /**
     * Consumes input normally and reports a deferred malformed sequence while flushing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FlushErrorDecoder extends CharsetDecoder {

        /**
         * Creates a decoder for the supplied test charset.
         *
         * @param charset the charset represented by this decoder
         */
        private FlushErrorDecoder(@NotNull final Charset charset) {
            super(charset, 1.0F, 1.0F);
        }

        /**
         * Copies input bytes as ASCII characters until input or output is exhausted.
         *
         * @param input the byte input to consume
         * @param output the character output to fill
         * @return underflow after all input is consumed, otherwise overflow
         */
        @NotNull
        @Override
        protected CoderResult decodeLoop(@NotNull final ByteBuffer input, @NotNull final CharBuffer output) {
            while (input.hasRemaining() && output.hasRemaining()) {
                output.put((char) (input.get() & 0xFF));
            }
            return input.hasRemaining() ? CoderResult.OVERFLOW : CoderResult.UNDERFLOW;
        }

        /**
         * Reports a malformed pending state after decoding reaches end of input.
         *
         * @param output the output buffer, which this fixture leaves unchanged
         * @return a deterministic malformed result of length one
         */
        @NotNull
        @Override
        protected CoderResult implFlush(@NotNull final CharBuffer output) {
            return CoderResult.malformedForLength(1);
        }
    }

    /**
     * Supplies a decoder that reports one malformed sequence longer than the rendered byte limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LongMalformedCharset extends Charset {

        /**
         * Creates the test-only charset.
         */
        private LongMalformedCharset() {
            super("X-AETHER-LONG-MALFORMED", new String[0]);
        }

        /**
         * Reports whether this charset contains the supplied charset.
         *
         * @param charset the charset to inspect
         * @return {@code true} only for this test charset type
         */
        @Override
        public boolean contains(@NotNull final Charset charset) {
            return charset instanceof LongMalformedCharset;
        }

        /**
         * Creates a decoder that reports a sequence of seventeen malformed bytes.
         *
         * @return the deterministic malformed-input decoder
         */
        @NotNull
        @Override
        public CharsetDecoder newDecoder() {
            return new LongMalformedDecoder(this);
        }

        /**
         * Rejects encoding because this fixture exercises decoding only.
         *
         * @return no encoder because encoding is outside this fixture's contract
         * @throws UnsupportedOperationException always because encoding is not used by this test
         */
        @NotNull
        @Override
        public CharsetEncoder newEncoder() {
            throw unsupportedPathOperation();
        }
    }

    /**
     * Reports one malformed sequence without consuming its input.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LongMalformedDecoder extends CharsetDecoder {

        /**
         * Creates a decoder for the supplied test charset.
         *
         * @param charset the charset represented by this decoder
         */
        private LongMalformedDecoder(@NotNull final Charset charset) {
            super(charset, 1.0F, 1.0F);
        }

        /**
         * Reports the complete test input as one malformed sequence.
         *
         * @param input the byte input left untouched for error reporting
         * @param output the output buffer, which this fixture leaves unchanged
         * @return a malformed result of length seventeen
         */
        @NotNull
        @Override
        protected CoderResult decodeLoop(@NotNull final ByteBuffer input, @NotNull final CharBuffer output) {
            return CoderResult.malformedForLength(17);
        }
    }

    /**
     * Reports that a fixture operation outside the loading path was called.
     *
     * @return an exception describing the unsupported fixture operation
     */
    @NotNull
    private static UnsupportedOperationException unsupportedPathOperation() {
        return new UnsupportedOperationException("not used by this test");
    }

    /**
     * Supplies a deterministic checked failure from its first read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ThrowingInputStream extends InputStream {

        /**
         * Throws the fixed read failure.
         *
         * @return no value because the operation always fails
         * @throws IOException always with the fixed detail
         */
        @Override
        public int read() throws IOException {
            throw new IOException("broken read");
        }

        /**
         * Throws the fixed read failure for bulk reads.
         *
         * @param target the unused destination array
         * @param offset the unused destination offset
         * @param length the unused requested length
         * @return no value because the operation always fails
         * @throws IOException always with the fixed detail
         */
        @Override
        public int read(@NotNull final byte[] target, final int offset, final int length)
                throws IOException {
            throw new IOException("broken read");
        }
    }
}
