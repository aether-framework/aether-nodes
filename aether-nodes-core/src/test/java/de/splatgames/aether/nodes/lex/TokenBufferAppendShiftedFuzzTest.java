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

package de.splatgames.aether.nodes.lex;

import com.code_intelligence.jazzer.api.CannedFuzzedDataProvider;
import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes shifted token reuse against complete simple-language tokenization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferAppendShiftedFuzzTest {

    @FuzzTest
    @DisplayName("copying a complete arbitrary buffer reproduces all incremental metadata")
    void copyingEverythingReproducesTheBuffer(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("fuzz.lex", text));
        final ModeStack base = TestLexers.baseModes();
        final ModeTable modes = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(base)
                .withStates(modes)
                .withLookahead(true);
        final TokenBuffer source = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);

        final TokenBuffer copied = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .recordLookahead()
                .appendShifted(source, 0, source.size(), 0)
                .build(text.length());

        assertAll(
                () -> assertThat(copied.dump()).isEqualTo(source.dump()),
                () -> assertThat(copied.diagnostics()).isEqualTo(source.diagnostics()),
                () -> assertThat(copied.size()).isEqualTo(source.size()));
        for (int index = 0; index < source.size(); index++) {
            final int current = index;
            assertAll(
                    () -> assertThat(copied.state(current)).isEqualTo(source.state(current)),
                    () -> assertThat(copied.lookaheadEnd(current)).isEqualTo(source.lookaheadEnd(current)));
        }
    }

    @Test
    @DisplayName("the full-lex comparison accepts a tail beginning with horizontal space")
    void acceptsTailBeginningWithHorizontalSpace() {
        final FuzzedDataProvider data = CannedFuzzedDataProvider.create(List.of(1, " a"));

        this.shiftingBehindAPrefixEqualsAFullLex(data);
    }

    @FuzzTest
    @DisplayName("shifting arbitrary text behind a separated prefix equals complete lexing")
    void shiftingBehindAPrefixEqualsAFullLex(@NotNull final FuzzedDataProvider data) {
        final int separators = data.consumeInt(1, 8);
        final String text = data.consumeRemainingAsString();
        final String pad = "1" + "+".repeat(separators);
        final SourceUnit oldUnit = SourceUnit.standalone(SourceText.of("old.lex", text));
        final SourceUnit newUnit = SourceUnit.standalone(SourceText.of("new.lex", pad + text));
        final ModeStack base = TestLexers.baseModes();
        final ModeTable modes = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(base)
                .withStates(modes)
                .withLookahead(true);
        final TokenBuffer old = Tokenizer.tokenize(
                oldUnit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final TokenBuffer full = Tokenizer.tokenize(
                newUnit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final TokenBuffer.Builder builder = TokenBuffer.builder(newUnit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .recordLookahead()
                .add(TestLexers.kind(LexKind.NUMBER), 0, 0, 0, 2);
        for (int index = 1; index < pad.length(); index++) {
            builder.add(TestLexers.kind(LexKind.PLUS), index, 0, 0, -1);
        }
        builder.appendShifted(old, 0, old.size(), pad.length());

        final TokenBuffer incremental;
        try {
            incremental = builder.build(pad.length() + text.length());
        } catch (final IllegalStateException failure) {
            assertThat(failure).hasMessageContaining("token buffer invariant T");
            return;
        }

        assertAll(
                () -> assertThat(incremental.dump()).isEqualTo(full.dump()),
                () -> assertThat(incremental.diagnostics()).isEqualTo(full.diagnostics()),
                () -> assertThat(incremental.size()).isEqualTo(full.size()));
        for (int index = 0; index < full.size(); index++) {
            final int current = index;
            assertAll(
                    () -> assertThat(incremental.state(current)).isEqualTo(full.state(current)),
                    () -> assertThat(incremental.lookaheadEnd(current)).isEqualTo(full.lookaheadEnd(current)));
        }
    }
}
