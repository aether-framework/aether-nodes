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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.StructureTestLanguage;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.TokenAtOffset;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies tree-derived selection chains including comments and caret boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DefaultSelectionRangesTest {

    @Test
    @DisplayName("derives literal token, comment, ancestor and root chains")
    void derivesExpectedChains() {
        final SyntaxNode root = parse(StructureTestLanguage.TEXT);

        assertThat(ranges(root, 5)).containsExactly(TextRange.of(4, 8), TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 0)).containsExactly(TextRange.of(0, 1), TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 1)).containsExactly(TextRange.of(0, 1), TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 2)).containsExactly(TextRange.of(2, 3), TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 10)).containsExactly(TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 12)).containsExactly(
                TextRange.of(11, 12), TextRange.of(11, 18), TextRange.of(0, 20), TextRange.of(0, 39));
        assertThat(ranges(root, 23)).containsExactly(TextRange.of(21, 31), TextRange.of(0, 39));
        assertThat(ranges(root, 39)).containsExactly(TextRange.of(0, 39));
        assertThat(ranges(parse(""), 0)).containsExactly(TextRange.of(0, 0));
    }

    @Test
    @DisplayName("prefers the primary token over a comment that only touches the caret")
    void prefersPrimaryTokenOverTouchingComment() {
        assertThat(ranges(parse("/*c*/b"), 5)).containsExactly(TextRange.of(5, 6), TextRange.of(0, 6));
        assertThat(ranges(parse("a/*c*/"), 1)).containsExactly(TextRange.of(0, 1), TextRange.of(0, 6));
    }

    @Test
    @DisplayName("matches semantic ancestors for seeded malformed texts")
    void matchesSemanticAncestorsForMalformedTexts() {
        final SplittableRandom random = new SplittableRandom(0x5E1EC710L);
        final char[] alphabet = {'{', '}', 'a', ' ', '\n', '#'};
        for (int sample = 0; sample < 500; sample++) {
            final int length = random.nextInt(81);
            final StringBuilder text = new StringBuilder(length);
            for (int index = 0; index < length; index++) {
                text.append(alphabet[random.nextInt(alphabet.length)]);
            }
            final SyntaxNode root = parse(text.toString());
            final int offset = random.nextInt(length + 1);

            assertThat(DefaultSelectionRanges.chain(root, offset, Cancellation.NONE).ranges())
                    .as("sample %s at offset %s in %s", sample, offset, text)
                    .containsExactlyElementsOf(expectedRanges(root, offset));
        }
    }

    /**
     * Builds an independent chain oracle from each ancestor's semantic range.
     *
     * <p>The production walk derives ancestors from sibling token edges to avoid a quadratic repeated range walk. This
     * oracle deliberately asks each red ancestor for its semantic range, which makes a skipped sibling or trivia range
     * visible in the comparison.
     *
     * @param root the parsed root
     * @param offset the caret offset
     * @return expected innermost-to-outermost ranges
     */
    @NotNull
    private static List<TextRange> expectedRanges(@NotNull final SyntaxNode root, final int offset) {
        final SyntaxToken primary = expectedPrimary(root.tokenAtOffset(offset), offset);
        if (primary == null) {
            return List.of(root.fullRange());
        }
        final ArrayList<TextRange> expected = new ArrayList<>();
        final TextRange primaryRange = primary.range();
        final boolean primaryContainsOffset = !primaryRange.isEmpty() && closedContains(primaryRange, offset);
        addExpectedRange(expected, expectedCommentRange(primary, offset, primaryContainsOffset), offset);
        addExpectedRange(expected, primaryRange, offset);
        SyntaxNode ancestor = primary.parent();
        while (ancestor != null) {
            addExpectedRange(expected, ancestor.range(), offset);
            ancestor = ancestor.parent();
        }
        addExpectedRange(expected, root.fullRange(), offset);
        return expected.isEmpty() ? List.of(root.fullRange()) : List.copyOf(expected);
    }

    /**
     * Chooses the token that owns a caret with the same documented boundary preference.
     *
     * @param at the adjacent tokens at the caret
     * @param offset the caret offset
     * @return the primary token, or {@code null} for a token-less tree
     */
    @Nullable
    private static SyntaxToken expectedPrimary(@NotNull final TokenAtOffset at, final int offset) {
        if (at.right() != null && closedContains(at.right().range(), offset)) {
            return at.right();
        }
        if (at.left() != null && closedContains(at.left().range(), offset)) {
            return at.left();
        }
        return at.right() != null ? at.right() : at.left();
    }

    /**
     * Finds the independently calculated comment candidate before the primary token range.
     *
     * @param token the selected primary token
     * @param offset the caret offset
     * @param primaryContainsOffset whether the token owns the caret
     * @return the eligible comment range, or {@code null}
     */
    @Nullable
    private static TextRange expectedCommentRange(@NotNull final SyntaxToken token,
                                                  final int offset,
                                                  final boolean primaryContainsOffset) {
        final GreenToken green = token.green();
        int position = token.fullRange().start();
        for (final GreenTrivia trivia : green.leadingTrivia()) {
            final int end = position + trivia.text().length();
            if (eligibleComment(position, end, trivia, offset, primaryContainsOffset)) {
                return TextRange.of(position, end);
            }
            position = end;
        }
        position += green.tokenText().length();
        for (final GreenTrivia trivia : green.trailingTrivia()) {
            final int end = position + trivia.text().length();
            if (eligibleComment(position, end, trivia, offset, primaryContainsOffset)) {
                return TextRange.of(position, end);
            }
            position = end;
        }
        return null;
    }

    /**
     * Tests a comment candidate under the documented closed caret containment rule.
     *
     * @param start the candidate start
     * @param end the candidate end
     * @param trivia the inspected trivia
     * @param offset the caret offset
     * @param primaryContainsOffset whether the primary token owns the caret
     * @return {@code true} when the comment precedes the token in the chain
     */
    private static boolean eligibleComment(final int start,
                                           final int end,
                                           @NotNull final GreenTrivia trivia,
                                           final int offset,
                                           final boolean primaryContainsOffset) {
        return start < end
                && trivia.kind().isComment()
                && start <= offset
                && offset <= end
                && (!primaryContainsOffset || (start < offset && offset < end));
    }

    /**
     * Adds one strictly growing candidate accepted by the chain contract.
     *
     * @param ranges the expected chain under construction
     * @param candidate the candidate range, or {@code null}
     * @param offset the caret offset
     */
    private static void addExpectedRange(@NotNull final List<TextRange> ranges,
                                         @Nullable final TextRange candidate,
                                         final int offset) {
        if (candidate == null || candidate.isEmpty() || !closedContains(candidate, offset)) {
            return;
        }
        if (!ranges.isEmpty()) {
            final TextRange previous = ranges.getLast();
            if (candidate.equals(previous) || !candidate.contains(previous)) {
                return;
            }
        }
        ranges.add(candidate);
    }

    /**
     * Tests caret containment with an inclusive range end.
     *
     * @param range the half-open range
     * @param offset the caret offset
     * @return {@code true} when the closed containment test succeeds
     */
    private static boolean closedContains(@NotNull final TextRange range, final int offset) {
        return range.start() <= offset && offset <= range.end();
    }

    /**
     * Returns one chain's ranges.
     *
     * @param root the parsed root
     * @param offset the caret offset
     * @return immutable selection ranges
     */
    @NotNull
    private static List<TextRange> ranges(@NotNull final SyntaxNode root, final int offset) {
        return DefaultSelectionRanges.chain(root, offset, Cancellation.NONE).ranges();
    }

    /**
     * Parses one fixture text through the real analysis host.
     *
     * @param text the source text
     * @return the detached-valid syntax root
     */
    @NotNull
    private static SyntaxNode parse(@NotNull final String text) {
        final LanguageFeatures features = LanguageFeatures.builder("structure")
                .syntax(StructureTestLanguage.SYNTAX)
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///selection.st");
            final FileId file = StructureTestLanguage.open(host, path, text);
            final Analysis analysis = host.snapshot();
            final ParsedFile parsed = Objects.requireNonNull(analysis.parse(file, Cancellation.NONE));
            return parsed.tree().root();
        }
    }
}
