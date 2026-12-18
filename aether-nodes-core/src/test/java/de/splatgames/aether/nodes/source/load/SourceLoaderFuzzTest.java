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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded source decoding across charsets and every policy combination.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLoaderFuzzTest {

    /**
     * Unicode and single-byte charsets available from the Java base module.
     */
    @NotNull
    private static final Charset[] CHARSETS = {
            StandardCharsets.UTF_8,
            StandardCharsets.UTF_16,
            StandardCharsets.UTF_16LE,
            StandardCharsets.UTF_16BE,
            Charset.forName("UTF-32"),
            Charset.forName("UTF-32LE"),
            Charset.forName("UTF-32BE"),
            StandardCharsets.ISO_8859_1
    };

    @FuzzTest
    @DisplayName("arbitrary bounded bytes produce deterministic loading values without escaping decoding failures")
    void decodeInvariants(@NotNull final FuzzedDataProvider data) {
        final Charset charset = CHARSETS[data.consumeInt(0, CHARSETS.length - 1)];
        final BomPolicy bomPolicy = switch (data.consumeInt(0, 2)) {
            case 0 -> BomPolicy.STRIP_MATCHING;
            case 1 -> BomPolicy.DETECT;
            default -> BomPolicy.KEEP;
        };
        final MalformedInputPolicy malformed = data.consumeBoolean()
                ? MalformedInputPolicy.REPORT
                : MalformedInputPolicy.REPLACE;
        final boolean replacementOnFailure = data.consumeBoolean();
        final int maxBytes = data.consumeInt(0, 4_096);
        final byte[] bytes = data.consumeBytes(4_096);
        final SourceLoader loader = SourceLoader.strict()
                .withCharset(charset)
                .withBomPolicy(bomPolicy)
                .withMalformedInput(malformed)
                .withReplacementOnFailure(replacementOnFailure)
                .withMaxBytes(maxBytes);

        final LoadResult result = loader.decode("fuzz", bytes);
        final LoadResult repeated = loader.decode("fuzz", bytes);

        if (!result.equals(repeated)) {
            throw new AssertionError("repeated decoding produced a different result");
        }
        switch (result) {
            case LoadResult.Loaded loaded -> checkLoaded(loaded, bytes.length);
            case LoadResult.Failed failed -> checkFailed(
                    failed, bytes.length, malformed, replacementOnFailure);
        }
    }

    @Test
    @DisplayName("committed raw regression inputs retain their named decoding behavior")
    void regressionInputsRetainNamedBehavior() throws IOException {
        final byte[] utf8Bom = regressionInput("utf8-bom");
        final byte[] malformedTail = regressionInput("malformed-tail");
        final byte[] utf16leBom = regressionInput("utf16le-bom");
        final LoadResult.Loaded utf8 = (LoadResult.Loaded) SourceLoader.strict().decode("utf8", utf8Bom);
        final LoadResult.Failed malformed = (LoadResult.Failed) SourceLoader.strict()
                .decode("malformed", malformedTail);
        final LoadResult.Loaded utf16 = (LoadResult.Loaded) SourceLoader.strict()
                .withBomPolicy(BomPolicy.DETECT)
                .decode("utf16", utf16leBom);

        assertAll(
                () -> assertThat(utf8.text().asString()).isEqualTo("a"),
                () -> assertThat(utf8.text().bomLength()).isEqualTo(3),
                () -> assertThat(malformed.problem().kind()).isEqualTo(LoadProblem.Kind.MALFORMED_INPUT),
                () -> assertThat(malformed.problem().byteOffset()).isEqualTo(1),
                () -> assertThat(utf16.text().asString()).isEqualTo("a"),
                () -> assertThat(utf16.charset()).isEqualTo(StandardCharsets.UTF_16LE));
    }

    private static void checkLoaded(@NotNull final LoadResult.Loaded loaded, final int byteLength) {
        final int bomLength = loaded.text().bomLength();
        if (bomLength != 0 && bomLength != 2 && bomLength != 3 && bomLength != 4) {
            throw new AssertionError("unsupported byte-order-mark length " + bomLength);
        }
        if (bomLength > byteLength) {
            throw new AssertionError("stripped mark exceeds input length");
        }
        if (!loaded.text().name().equals("fuzz")) {
            throw new AssertionError("loaded text lost its display name");
        }
    }

    private static void checkFailed(@NotNull final LoadResult.Failed failed, final int byteLength,
                                    @NotNull final MalformedInputPolicy malformed,
                                    final boolean replacementOnFailure) {
        final LoadProblem problem = failed.problem();
        final long offset = problem.byteOffset();
        if (offset != -1 && (offset < 0 || offset > byteLength)) {
            throw new AssertionError("failure byte offset lies outside input");
        }
        final boolean codingFailure = problem.kind() == LoadProblem.Kind.MALFORMED_INPUT
                || problem.kind() == LoadProblem.Kind.UNMAPPABLE_CHARACTER;
        if (malformed == MalformedInputPolicy.REPLACE && codingFailure) {
            throw new AssertionError("replacement policy returned a character-coding failure");
        }
        final boolean expectedReplacement = malformed == MalformedInputPolicy.REPORT
                && replacementOnFailure
                && codingFailure;
        if ((failed.replacement() != null) != expectedReplacement) {
            throw new AssertionError("replacement presence disagrees with policy and failure kind");
        }
    }

    @NotNull
    private static byte[] regressionInput(@NotNull final String name) throws IOException {
        final String resource = "SourceLoaderFuzzTestInputs/decodeInvariants/" + name;
        try (InputStream input = Objects.requireNonNull(
                SourceLoaderFuzzTest.class.getResourceAsStream(resource), "input")) {
            return input.readAllBytes();
        }
    }
}
