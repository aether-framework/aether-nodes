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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies relative semantic-token encoding and line splitting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SemanticTokensEncoderTest {

    @Test
    @DisplayName("encodes sorted highlights as relative UTF-16 tuples")
    void encodesRelativeTuples() {
        final SourceText text = SourceText.of("tokens", "ab cd\nef");
        final List<HighlightToken> tokens = List.of(
                token(0, 2, HighlightKind.KEYWORD, 0),
                token(3, 5, HighlightKind.VARIABLE, 1),
                token(6, 8, HighlightKind.NUMBER, 0));

        final int[] encoded = SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());

        assertThat(encoded).containsExactly(0, 0, 2, 15, 0, 0, 3, 2, 8, 1, 1, 0, 2, 19, 0);
    }

    @Test
    @DisplayName("splits multiline tokens at CRLF and preserves following relative positions")
    void splitsCrLf() {
        final SourceText text = SourceText.of("tokens", "x /*a\r\nbc*/ y");
        final List<HighlightToken> tokens = List.of(
                token(0, 1, HighlightKind.VARIABLE, 0),
                token(2, 11, HighlightKind.COMMENT, 0),
                token(12, 13, HighlightKind.VARIABLE, 0));

        final int[] encoded = SemanticTokensEncoder.encode(tokens, text, HighlightLegend.standard());

        assertThat(encoded).containsExactly(
                0, 0, 1, 8, 0,
                0, 2, 3, 17, 0,
                1, 0, 4, 17, 0,
                0, 5, 1, 8, 0);
    }

    @Test
    @DisplayName("splits lone carriage returns and omits terminator-only tokens")
    void handlesLineTerminators() {
        final int type = HighlightLegend.standard().indexOf(HighlightKind.COMMENT);

        assertThat(SemanticTokensEncoder.encode(
                List.of(token(0, 3, HighlightKind.COMMENT, 0)),
                SourceText.of("tokens", "a\rb"), HighlightLegend.standard()))
                .containsExactly(0, 0, 1, type, 0, 1, 0, 1, type, 0);
        assertThat(SemanticTokensEncoder.encode(
                List.of(token(1, 2, HighlightKind.COMMENT, 0)),
                SourceText.of("tokens", "a\nb"), HighlightLegend.standard())).isEmpty();
        assertThat(SemanticTokensEncoder.encode(
                List.of(token(2, 4, HighlightKind.COMMENT, 0)),
                SourceText.of("tokens", "a\r\nb"), HighlightLegend.standard()))
                .containsExactly(1, 0, 1, type, 0);
    }

    @Test
    @DisplayName("measures columns and lengths in UTF-16 code units")
    void preservesUtf16Units() {
        final SourceText text = SourceText.of("tokens", "a😀b");
        final int type = HighlightLegend.standard().indexOf(HighlightKind.VARIABLE);

        assertThat(SemanticTokensEncoder.encode(List.of(
                        token(0, 1, HighlightKind.VARIABLE, 0),
                        token(3, 4, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard()))
                .containsExactly(0, 0, 1, type, 0, 0, 3, 1, type, 0);
        assertThat(SemanticTokensEncoder.encode(
                List.of(token(1, 3, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard()))
                .containsExactly(0, 1, 2, type, 0);
    }

    @Test
    @DisplayName("skips empty tokens and accepts an empty list")
    void skipsEmptyTokens() {
        final SourceText text = SourceText.of("tokens", "a");

        assertThat(SemanticTokensEncoder.encode(
                List.of(token(0, 0, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard())).isEmpty();
        assertThat(SemanticTokensEncoder.encode(List.of(), text, HighlightLegend.standard())).isEmpty();
    }

    @Test
    @DisplayName("uses custom kind indices and preserves modifier masks")
    void usesLegendAndModifiers() {
        final HighlightKind custom = HighlightKind.custom("domainType", HighlightKind.TYPE);
        final HighlightLegend legend = HighlightLegend.of(List.of(custom));

        final int[] encoded = SemanticTokensEncoder.encode(
                List.of(token(0, 1, custom, 0x201)), SourceText.of("tokens", "x"), legend);

        assertThat(encoded).containsExactly(0, 0, 1, 24, 0x201);
    }

    @Test
    @DisplayName("rejects overlapping, unsorted and out-of-bounds tokens with their index")
    void rejectsInvalidRanges() {
        final SourceText text = SourceText.of("tokens", "abcdefgh");

        assertThatIllegalArgumentException().isThrownBy(() -> SemanticTokensEncoder.encode(List.of(
                        token(0, 6, HighlightKind.VARIABLE, 0),
                        token(4, 5, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard()))
                .withMessage("tokens[1] starts at 4 before the previous end 6");
        assertThatIllegalArgumentException().isThrownBy(() -> SemanticTokensEncoder.encode(List.of(
                        token(4, 5, HighlightKind.VARIABLE, 0),
                        token(3, 4, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard()))
                .withMessage("tokens[1] starts at 3 before the previous end 5");
        assertThatIllegalArgumentException().isThrownBy(() -> SemanticTokensEncoder.encode(List.of(
                        token(0, 1, HighlightKind.VARIABLE, 0),
                        token(8, 9, HighlightKind.VARIABLE, 0)), text, HighlightLegend.standard()))
                .withMessage("tokens[1] ends at 9 beyond text length 8");
    }

    @Test
    @DisplayName("rejects a kind absent from the legend")
    void rejectsUnregisteredKind() {
        final HighlightKind custom = HighlightKind.custom("domainType", HighlightKind.TYPE);

        assertThatIllegalArgumentException().isThrownBy(() -> SemanticTokensEncoder.encode(
                        List.of(token(0, 1, custom, 0)), SourceText.of("tokens", "x"),
                        HighlightLegend.standard()))
                .withMessageContaining("domainType")
                .withMessageContaining("not registered");
    }

    @Test
    @DisplayName("rejects null arguments and token elements")
    void rejectsNulls() {
        final SourceText text = SourceText.of("tokens", "x");
        final HighlightLegend legend = HighlightLegend.standard();
        final List<HighlightToken> withNull = new ArrayList<>();
        withNull.add(null);

        assertThatNullPointerException().isThrownBy(() -> SemanticTokensEncoder.encode(null, text, legend))
                .withMessage("tokens");
        assertThatNullPointerException().isThrownBy(() -> SemanticTokensEncoder.encode(List.of(), null, legend))
                .withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> SemanticTokensEncoder.encode(List.of(), text, null))
                .withMessage("legend");
        assertThatNullPointerException().isThrownBy(
                        () -> SemanticTokensEncoder.encode(List.of(), text, legend, null))
                .withMessage("cancellation");
        assertThatNullPointerException().isThrownBy(() -> SemanticTokensEncoder.encode(withNull, text, legend))
                .withMessage("tokens[0]");
    }

    @Test
    @DisplayName("observes cancellation before encoding the first token")
    void observesCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> SemanticTokensEncoder.encode(
                    List.of(token(0, 1, HighlightKind.VARIABLE, 0)), SourceText.of("tokens", "x"),
                    HighlightLegend.standard(), source.token())).isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("observes cancellation while traversing terminator-only multiline tokens")
    void observesCancellationAcrossEmptyLinePieces() {
        final SourceText text = SourceText.of("tokens", "\n".repeat(2_048));
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> SemanticTokensEncoder.encode(
                List.of(token(0, text.length(), HighlightKind.COMMENT, 0)), text,
                HighlightLegend.standard(), cancellation)).isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(2);
    }

    /**
     * Creates one highlight token while keeping fixture calls compact.
     *
     * @param start inclusive UTF-16 start
     * @param end exclusive UTF-16 end
     * @param kind highlight kind
     * @param modifiers modifier bit mask
     * @return a new token
     */
    @NotNull
    private static HighlightToken token(final int start, final int end,
                                        @NotNull final HighlightKind kind, final int modifiers) {
        return new HighlightToken(start, end, kind, modifiers);
    }
}
