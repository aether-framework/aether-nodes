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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes mode-state restarts, pull streaming and suffix relexing for interpolation-like input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerModesFuzzTest {

    /**
     * Maximum generated input length, keeping all-boundary differential checks bounded.
     */
    private static final int MAX_TEXT_LENGTH = 64;

    /**
     * Frequently selected mode delimiters and ordinary token characters.
     */
    @NotNull
    private static final char[] MODE_UNITS = {'{', '}', 'a', '0', ' ', '\r', '\n'};

    @FuzzTest
    @DisplayName("every restartable state reproduces its stream and relexed suffix")
    void restartAndRelexRemainEquivalent(@NotNull final FuzzedDataProvider data) {
        final String text = modeText(data);
        final ModeStack base = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(base);
        final LexOptions options = LexOptions.defaults()
                .withInitialModes(base)
                .withStates(table)
                .withLookahead(true);
        final TokenBuffer tokens = Tokenizer.tokenize(
                TestLexers.unit(text), LexKind.KINDS.vocabulary(), TestLexers.MODES, options);

        TokenizerFuzzTest.assertBufferInvariants(tokens, text);
        for (int index = 0; index < tokens.size(); index++) {
            final int state = tokens.state(index);
            if (state == ModeTable.UNINTERNED) {
                continue;
            }
            final ModeStack modes = table.stack(state);
            if (!TestLexers.MODES.isRestartable(modes)) {
                continue;
            }
            assertStreamSuffix(tokens, index, modes, options);
            final TokenBuffer relexed = Tokenizer.relexFrom(
                    tokens, index, modes, TestLexers.MODES, options);
            TokenizerFuzzTest.assertEquivalent(tokens, relexed);
        }
    }

    /**
     * Generates mode-oriented text with occasional arbitrary UTF-16 code units.
     *
     * @param data the fuzz-data source
     * @return bounded arbitrary interpolation-like input
     */
    @NotNull
    private static String modeText(@NotNull final FuzzedDataProvider data) {
        final int length = data.consumeInt(0, MAX_TEXT_LENGTH);
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            result.append(data.consumeBoolean()
                    ? MODE_UNITS[data.consumeInt(0, MODE_UNITS.length - 1)]
                    : data.consumeChar());
        }
        return result.toString();
    }

    /**
     * Restarts a pull stream at one token and compares every emitted suffix token.
     *
     * @param tokens the original fully recorded buffer
     * @param tokenIndex the restart token index
     * @param modes the recorded modes at the restart offset
     * @param options the original recording settings
     */
    private static void assertStreamSuffix(@NotNull final TokenBuffer tokens, final int tokenIndex,
                                           @NotNull final ModeStack modes, @NotNull final LexOptions options) {
        final LexOptions suffixOptions = options
                .withRange(tokens.start(tokenIndex), tokens.endOffset())
                .withInitialModes(modes);
        final TokenStream stream = Tokenizer.stream(
                tokens.unit(), tokens.vocabulary(), TestLexers.MODES, suffixOptions);
        int index = tokenIndex;
        while (stream.advance()) {
            final int current = index;
            assertAll(
                    () -> assertThat(stream.kind()).isSameAs(tokens.kind(current)),
                    () -> assertThat(stream.start()).isEqualTo(tokens.start(current)),
                    () -> assertThat(stream.end()).isEqualTo(tokens.end(current)),
                    () -> assertThat(stream.flags())
                            .isEqualTo(tokens.flags(current) & TokenFlags.LEXER_SETTABLE),
                    () -> assertThat(stream.lookaheadEnd()).isEqualTo(tokens.lookaheadEnd(current)),
                    () -> assertThat(stream.diagnostics()).isEqualTo(tokens.diagnostics(current)));
            assertThat(stream.state()).isEqualTo(tokens.state(current));
            if (!stream.kind().isEof()) {
                assertThat(stream.modes()).isEqualTo(tokens.modeTable().stack(tokens.state(current)));
            }
            index++;
        }
        assertThat(index).isEqualTo(tokens.size());
    }
}
