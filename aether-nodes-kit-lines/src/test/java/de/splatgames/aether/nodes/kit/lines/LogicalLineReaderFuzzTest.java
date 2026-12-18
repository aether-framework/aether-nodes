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

package de.splatgames.aether.nodes.kit.lines;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded logical-line decoding through every built-in strategy configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineReaderFuzzTest {

    /**
     * Text atoms addressed by arbitrary input bytes.
     */
    @NotNull
    private static final String[] ALPHABET = {
            "a", " ", "\t", "\\", "#", ";", "=", "[", "]", "\"", "\r", "\n", "😀"
    };

    /**
     * Comment syntax shared by immutable strategy fixtures.
     */
    @NotNull
    private static final CommentSyntax COMMENTS = CommentSyntax.lineComments("#", ";");

    /**
     * Seven strategy configurations selected by the first input byte.
     */
    @NotNull
    private static final Continuation[] STRATEGIES = {
            Continuation.none(),
            Continuation.backslash(),
            BackslashContinuation.builder()
                    .joiner(" ")
                    .backslashRun(BackslashContinuation.Run.ODD)
                    .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                    .skipCommentLines(COMMENTS)
                    .stripLeadingWhitespace(true)
                    .build(),
            BackslashContinuation.builder()
                    .skipCommentLines(COMMENTS)
                    .markerOnCommentLines(false)
                    .build(),
            Continuation.indentation(),
            IndentationContinuation.builder()
                    .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                    .commentLines(COMMENTS, IndentationContinuation.CommentLines.SKIP)
                    .build(),
            IndentationContinuation.builder()
                    .commentLines(COMMENTS, IndentationContinuation.CommentLines.CONTENT)
                    .stripPieces(false)
                    .build()
    };

    /**
     * Classpath directory containing committed replay seeds.
     */
    @NotNull
    private static final String SEED_RESOURCE_DIRECTORY = "LogicalLineReaderFuzzTestInputs/readsArbitraryText/";

    @FuzzTest
    @DisplayName("arbitrary byte input preserves logical-line invariants")
    void readsArbitraryText(@NotNull final byte[] input) {
        final Decoded decoded = decode(input);
        LogicalLineInvariants.verify(decoded.text(), decoded.continuation(), decoded.limits());
    }

    @Test
    @DisplayName("replay seed recipes reach join, skip, rollback, limit and empty-input shapes")
    void seedRecipesReachExpectedShapes() {
        final Decoded empty = decode(readSeed("empty"));
        final Decoded joined = decode(readSeed("backslash-join"));
        final Decoded skipped = decode(readSeed("skip-comments"));
        final Decoded rollback = decode(readSeed("indentation-rollback"));
        final Decoded overflow = decode(readSeed("limit-overflow"));
        final LogicalLineInvariants.Verification emptyResult = verify(empty);
        final LogicalLineInvariants.Verification joinedResult = verify(joined);
        final LogicalLineInvariants.Verification skippedResult = verify(skipped);
        final LogicalLineInvariants.Verification rollbackResult = verify(rollback);
        final LogicalLineInvariants.Verification overflowResult = verify(overflow);

        assertAll(
                () -> assertThat(emptyResult.lines()).isEmpty(),
                () -> assertThat(joinedResult.lines()).hasSize(1),
                () -> assertThat(joinedResult.lines().getFirst().pieceCount()).isEqualTo(2),
                () -> assertThat(skippedResult.lines().getFirst().skippedLineCount()).isEqualTo(1),
                () -> assertThat(rollbackResult.lines().stream().map(LogicalLine::text))
                        .containsExactly("a", "", "a"),
                () -> assertThat(codeIds(overflowResult)).containsExactly("AN1002"));
    }

    /**
     * Reads one committed Jazzer replay seed from the matching classpath resource.
     *
     * @param name the seed file name below {@link #SEED_RESOURCE_DIRECTORY}
     * @return the exact committed seed bytes
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws AssertionError if the resource is absent or cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) {
        final String path = SEED_RESOURCE_DIRECTORY + Objects.requireNonNull(name, "name");
        try (InputStream input = Objects.requireNonNull(
                LogicalLineReaderFuzzTest.class.getResourceAsStream(path), "missing fuzz seed: " + path)) {
            return input.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed: " + path, exception);
        }
    }

    /**
     * Runs the shared invariant oracle for one decoded seed.
     *
     * @param decoded the decoded text, strategy and limits
     * @return the first deterministic read
     */
    @NotNull
    private static LogicalLineInvariants.Verification verify(@NotNull final Decoded decoded) {
        return LogicalLineInvariants.verify(decoded.text(), decoded.continuation(), decoded.limits());
    }

    /**
     * Extracts diagnostic identifiers in emission order.
     *
     * @param verification the completed read
     * @return the ordered identifiers
     */
    @NotNull
    private static List<String> codeIds(@NotNull final LogicalLineInvariants.Verification verification) {
        return verification.diagnostics().all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "coded diagnostic").id())
                .toList();
    }

    /**
     * Decodes raw bytes without loading Jazzer's driver implementation.
     *
     * @param input the arbitrary bytes
     * @return bounded text, one shared strategy and limits
     */
    @NotNull
    private static Decoded decode(@NotNull final byte[] input) {
        Objects.requireNonNull(input, "input");
        final int strategyIndex = input.length == 0 ? 0 : Byte.toUnsignedInt(input[0]) % STRATEGIES.length;
        final int lengthSelector = input.length < 2 ? 0 : Byte.toUnsignedInt(input[1]);
        final int pieceSelector = input.length < 3 ? 0 : Byte.toUnsignedInt(input[2]);
        final int maxLength = lengthSelector % 4 == 0
                ? LineLimits.DEFAULT_MAX_LOGICAL_LINE_LENGTH
                : 1 + lengthSelector % 16;
        final int maxPieces = pieceSelector % 4 == 0
                ? LineLimits.DEFAULT_MAX_PIECES_PER_LINE
                : 1 + pieceSelector % 4;
        final StringBuilder text = new StringBuilder(Math.max(0, input.length - 3));
        for (int index = 3; index < input.length; index++) {
            text.append(ALPHABET[Byte.toUnsignedInt(input[index]) % ALPHABET.length]);
        }
        return new Decoded(
                text.toString(),
                STRATEGIES[strategyIndex],
                new LineLimits(maxLength, maxPieces));
    }

    /**
     * Holds one bounded fuzz decoding.
     *
     * @param text the decoded physical text
     * @param continuation the selected strategy
     * @param limits the selected limits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Decoded(@NotNull String text,
            @NotNull Continuation continuation,
            @NotNull LineLimits limits
    ) {
    }
}
