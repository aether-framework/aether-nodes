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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes complete lexer runs across arbitrary UTF-16 text, ranges and recording settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenizerFuzzTest {

    /**
     * Maximum generated UTF-16 length per fuzz invocation.
     */
    private static final int MAX_TEXT_LENGTH = 128;

    /**
     * Code units emphasized in addition to arbitrary UTF-16 values.
     */
    @NotNull
    private static final char[] SPECIAL_UNITS = {
            '\0', '\r', '\n', '﻿',
            (char) 0xD800, (char) 0xDBFF, (char) 0xDC00, (char) 0xDFFF,
            (char) 0x202A, (char) 0x202B, (char) 0x202D, (char) 0x202E,
            (char) 0x2066, (char) 0x2067, (char) 0x2068, (char) 0x2069
    };

    @FuzzTest
    @DisplayName("arbitrary text and options preserve lossless deterministic token-buffer invariants")
    void tokenizationPreservesInvariants(@NotNull final FuzzedDataProvider data) {
        final String text = arbitraryText(data, MAX_TEXT_LENGTH);
        final SourceUnit unit = TestLexers.unit(text);
        final int first = data.consumeInt(0, text.length());
        final int second = data.consumeInt(0, text.length());
        final int start = Math.min(first, second);
        final int end = Math.max(first, second);
        final ModeStack base = TestLexers.baseModes();
        LexOptions options = LexOptions.defaults()
                .withRange(start, end)
                .withInitialModes(base)
                .withLookahead(data.consumeBoolean())
                .withMaxTokens(data.consumeInt(1, Math.max(1, Math.min(64, end - start + 1))))
                .withMaxModeDepth(data.consumeInt(1, 16))
                .withContractPolicy(data.consumeBoolean() ? GrammarBugPolicy.REPORT : GrammarBugPolicy.THROW);
        if (data.consumeBoolean()) {
            options = options.withStates(ModeTable.create(base));
        }

        final TokenBuffer firstRun = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final TokenBuffer secondRun = Tokenizer.tokenize(
                unit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);

        assertBufferInvariants(firstRun, text.substring(start, end));
        assertBufferInvariants(secondRun, text.substring(start, end));
        assertEquivalent(firstRun, secondRun);
    }

    /**
     * Generates bounded arbitrary text while frequently injecting lexer-sensitive code units.
     *
     * @param data the fuzz-data source
     * @param maximumLength the inclusive generation bound
     * @return an arbitrary UTF-16 string
     */
    @NotNull
    static String arbitraryText(@NotNull final FuzzedDataProvider data, final int maximumLength) {
        final int length = data.consumeInt(0, maximumLength);
        final StringBuilder result = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            if (data.consumeBoolean()) {
                result.append(SPECIAL_UNITS[data.consumeInt(0, SPECIAL_UNITS.length - 1)]);
            } else {
                result.append(data.consumeChar());
            }
        }
        return result.toString();
    }

    /**
     * Verifies the token-storage and lossless-coverage invariants of one completed driver run.
     *
     * @param buffer the completed token buffer
     * @param coveredText the exact selected source range
     */
    static void assertBufferInvariants(@NotNull final TokenBuffer buffer, @NotNull final String coveredText) {
        assertAll(
                () -> assertThat(buffer.size()).isPositive(),
                () -> assertThat(buffer.kind(buffer.size() - 1)).isSameAs(buffer.vocabulary().eof()),
                () -> assertThat(buffer.start(0)).isEqualTo(buffer.startOffset()),
                () -> assertThat(buffer.start(buffer.size() - 1)).isEqualTo(buffer.endOffset()),
                () -> assertThat(buffer.isContiguous()).isTrue());

        final StringBuilder reconstructed = new StringBuilder(coveredText.length());
        final List<Diagnostic> orderedDiagnostics = new ArrayList<>();
        int previousStart = buffer.startOffset();
        for (int index = 0; index < buffer.size(); index++) {
            final int start = buffer.start(index);
            final int end = buffer.end(index);
            assertThat(start).isGreaterThanOrEqualTo(previousStart);
            assertThat(start).isGreaterThanOrEqualTo(buffer.startOffset());
            assertThat(end).isLessThanOrEqualTo(buffer.endOffset());
            assertThat(start).isLessThanOrEqualTo(end);
            assertThat(buffer.kind(index).isToken()).isTrue();
            assertThat(buffer.kind(index).registry()).isSameAs(buffer.vocabulary().registry());
            assertThat(buffer.flags(index) & ~TokenFlags.ALL).isZero();
            if (!buffer.kind(index).isVirtual() && !buffer.kind(index).isEof()) {
                assertThat(end).isGreaterThan(start);
            }
            if (buffer.hasStates()) {
                final int state = buffer.state(index);
                assertThat(state).isBetween(ModeTable.UNINTERNED, buffer.modeTable().size() - 1);
            }
            if (buffer.hasLookahead()) {
                assertThat(buffer.lookaheadEnd(index)).isBetween(end, buffer.endOffset() + 1);
            }
            reconstructed.append(buffer.text(index));
            orderedDiagnostics.addAll(buffer.diagnostics(index));
            previousStart = start;
        }
        assertAll(
                () -> assertThat(reconstructed.toString()).isEqualTo(coveredText),
                () -> assertThat(orderedDiagnostics).isEqualTo(buffer.diagnostics()));
    }

    /**
     * Compares every enabled token-buffer column and diagnostics for deterministic equality.
     *
     * @param expected the first completed run
     * @param actual the repeated completed run
     */
    static void assertEquivalent(@NotNull final TokenBuffer expected, @NotNull final TokenBuffer actual) {
        assertAll(
                () -> assertThat(actual.startOffset()).isEqualTo(expected.startOffset()),
                () -> assertThat(actual.endOffset()).isEqualTo(expected.endOffset()),
                () -> assertThat(actual.size()).isEqualTo(expected.size()),
                () -> assertThat(actual.dump()).isEqualTo(expected.dump()),
                () -> assertThat(actual.hasStates()).isEqualTo(expected.hasStates()),
                () -> assertThat(actual.hasLookahead()).isEqualTo(expected.hasLookahead()),
                () -> assertThat(actual.diagnostics()).isEqualTo(expected.diagnostics()));
        for (int index = 0; index < expected.size(); index++) {
            assertThat(actual.kind(index)).isSameAs(expected.kind(index));
            assertThat(actual.start(index)).isEqualTo(expected.start(index));
            assertThat(actual.end(index)).isEqualTo(expected.end(index));
            assertThat(actual.flags(index)).isEqualTo(expected.flags(index));
            assertThat(actual.diagnostics(index)).isEqualTo(expected.diagnostics(index));
            if (expected.hasStates()) {
                assertThat(actual.state(index)).isEqualTo(expected.state(index));
            }
            if (expected.hasLookahead()) {
                assertThat(actual.lookaheadEnd(index)).isEqualTo(expected.lookaheadEnd(index));
            }
        }
    }
}
