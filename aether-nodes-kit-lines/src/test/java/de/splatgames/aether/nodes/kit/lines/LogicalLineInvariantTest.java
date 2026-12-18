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

import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.SplittableRandom;

/**
 * Exercises logical-line invariants over seeded arbitrary text, strategies and small limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineInvariantTest {

    /**
     * Text atoms used by the deterministic generator.
     */
    @NotNull
    private static final String[] ALPHABET = {
            "a", " ", "\t", "\\", "#", ";", "=", "[", "]", "\"", "\r", "\n", "😀"
    };

    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {
            0x0L,
            0x1357_9BDFL,
            0x2468_ACE0L,
            0x5EED_1234L,
            0x7FFF_FFFFL,
            0x9E37_79B9L,
            0xCAFE_BABEL,
            0xFFFF_FFFFL
    })
    @DisplayName("seeded arbitrary texts satisfy partition, mapping, limit and determinism invariants")
    void checksSeededInputs(final long seed) {
        final CommentSyntax comments = CommentSyntax.lineComments("#", ";");
        final List<Continuation> strategies = List.of(
                Continuation.none(),
                Continuation.backslash(),
                BackslashContinuation.builder()
                        .joiner(" ")
                        .backslashRun(BackslashContinuation.Run.ODD)
                        .trailingWhitespace(BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING)
                        .skipCommentLines(comments)
                        .stripLeadingWhitespace(true)
                        .build(),
                BackslashContinuation.builder()
                        .skipCommentLines(comments)
                        .markerOnCommentLines(false)
                        .build(),
                Continuation.indentation(),
                IndentationContinuation.builder()
                        .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                        .commentLines(comments, IndentationContinuation.CommentLines.SKIP)
                        .build(),
                IndentationContinuation.builder()
                        .commentLines(comments, IndentationContinuation.CommentLines.CONTENT)
                        .stripPieces(false)
                        .build());
        final List<LineLimits> limits = List.of(LineLimits.defaults(), new LineLimits(12, 3));
        final SplittableRandom random = new SplittableRandom(seed);
        for (int sample = 0; sample < 1_000; sample++) {
            final String text = generate(random);
            for (final Continuation strategy : strategies) {
                for (final LineLimits configuredLimits : limits) {
                    LogicalLineInvariants.verify(text, strategy, configuredLimits);
                }
            }
        }
    }

    /**
     * Generates one text of zero to 120 atoms.
     *
     * @param random the deterministic random stream
     * @return the generated text
     */
    @NotNull
    private static String generate(@NotNull final SplittableRandom random) {
        final int length = random.nextInt(121);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(ALPHABET[random.nextInt(ALPHABET.length)]);
        }
        return text.toString();
    }
}
