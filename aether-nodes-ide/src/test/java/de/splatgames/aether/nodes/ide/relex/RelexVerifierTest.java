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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies complete observable token-buffer comparison.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelexVerifierTest {

    @Test
    @DisplayName("identical buffers have no difference")
    void acceptsIdenticalBuffers() {
        final SourceUnit unit = RelexResultTest.unit("same", "a");
        final ModeTable table = table();
        final TokenBuffer first = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{2});
        final TokenBuffer second = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{2});

        assertThat(RelexVerifier.firstDifference(first, second)).isNull();
    }

    @Test
    @DisplayName("null buffers are rejected by parameter name")
    void rejectsNullBuffers() {
        final TokenBuffer tokens = RelexResultTest.buffer("a", false, false, 0, -1);

        assertThatNullPointerException()
                .isThrownBy(() -> RelexVerifier.firstDifference(null, tokens))
                .withMessage("incremental");
        assertThatNullPointerException()
                .isThrownBy(() -> RelexVerifier.firstDifference(tokens, null))
                .withMessage("full");
    }

    @Test
    @DisplayName("unit and vocabulary differences are reported before token columns")
    void reportsBufferIdentityDifferences() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit firstSource = sources.addRoot(SourceText.of("first", "a"));
        final SourceUnit secondSource = sources.addRoot(SourceText.of("second", "a"));
        final TokenBuffer firstUnit = buffer(firstSource, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{-1});
        final TokenBuffer secondUnit = buffer(secondSource, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{-1});
        final SourceUnit sharedUnit = RelexResultTest.unit("vocabulary", "a");
        final TokenBuffer firstVocabulary = buffer(sharedUnit, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{-1});
        final EnumKinds<RelexResultTest.TestKind> otherKinds = EnumKinds.of(RelexResultTest.TestKind.class);
        final TokenBuffer secondVocabulary = buffer(sharedUnit, otherKinds, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{-1});

        assertThat(RelexVerifier.firstDifference(firstUnit, secondUnit))
                .isEqualTo("unit differs: incremental=#0, full=#1");
        assertThat(RelexVerifier.firstDifference(firstVocabulary, secondVocabulary))
                .isEqualTo("vocabulary differs");
    }

    @Test
    @DisplayName("optional-column presence and mode-table identity have exact messages")
    void reportsOptionalColumnDifferences() {
        final SourceUnit unit = RelexResultTest.unit("columns", "a");
        final ModeTable firstTable = table();
        final ModeTable secondTable = table();
        final TokenBuffer noColumns = buffer(unit, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{-1});
        final TokenBuffer states = buffer(unit, RelexResultTest.KINDS, firstTable, true, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{-1});
        final TokenBuffer lookahead = buffer(unit, RelexResultTest.KINDS, null, false, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{-1}, new int[]{2});
        final TokenBuffer otherTable = buffer(unit, RelexResultTest.KINDS, secondTable, true, false,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{-1});

        assertThat(RelexVerifier.firstDifference(noColumns, states))
                .isEqualTo("states recorded differs: incremental=false, full=true");
        assertThat(RelexVerifier.firstDifference(noColumns, lookahead))
                .isEqualTo("lookahead recorded differs: incremental=false, full=true");
        assertThat(RelexVerifier.firstDifference(states, otherTable)).isEqualTo("mode table differs");
    }

    @Test
    @DisplayName("kind, start, state and lookahead differences identify their first token")
    void reportsTokenColumns() {
        final SourceUnit unit = RelexResultTest.unit("columns", "ab");
        final ModeTable table = table();
        final TokenBuffer baseline = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{2});
        final TokenBuffer kind = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.PLUS), new int[]{0}, new int[]{0}, new int[]{2});
        final TokenBuffer start = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{1}, new int[]{0}, new int[]{2});
        final SourceUnit startUnit = RelexResultTest.unit("starts", "abc");
        final TokenBuffer tokenStartFirst = buffer(startUnit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT, RelexResultTest.TestKind.PLUS),
                new int[]{0, 1}, new int[]{0, 0}, new int[]{4, 4});
        final TokenBuffer tokenStartSecond = buffer(startUnit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT, RelexResultTest.TestKind.PLUS),
                new int[]{0, 2}, new int[]{0, 0}, new int[]{4, 4});
        final TokenBuffer state = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{ModeTable.UNINTERNED}, new int[]{2});
        final TokenBuffer lookahead = buffer(unit, RelexResultTest.KINDS, table, true, true,
                List.of(RelexResultTest.TestKind.IDENT), new int[]{0}, new int[]{0}, new int[]{3});

        assertThat(RelexVerifier.firstDifference(baseline, kind))
                .isEqualTo("kind differs at token 0: incremental=IDENT, full=PLUS");
        assertThat(RelexVerifier.firstDifference(baseline, start))
                .isEqualTo("startOffset differs: incremental=0, full=1");
        assertThat(RelexVerifier.firstDifference(tokenStartFirst, tokenStartSecond))
                .isEqualTo("start differs at token 1: incremental=1, full=2");
        assertThat(RelexVerifier.firstDifference(baseline, state))
                .isEqualTo("state differs at token 0: incremental=0, full=-1");
        assertThat(RelexVerifier.firstDifference(baseline, lookahead))
                .isEqualTo("lookaheadEnd differs at token 0: incremental=2, full=3");
    }

    @Test
    @DisplayName("diagnostic differences are one line")
    void reportsDiagnosticsOnOneLine() {
        final SourceUnit unit = RelexResultTest.unit("diagnostics", "a");
        final TokenBuffer without = bufferWithDiagnostics(unit, List.of());
        final TokenBuffer with = bufferWithDiagnostics(
                unit, List.of("one\ntwo\rthree\u0085four five six"));

        assertThat(RelexVerifier.firstDifference(without, with)).isEqualTo(
                "diagnostics differs at token 0: incremental=[], "
                        + "full=[error \"one\\ntwo\\rthree\\u0085four five six\" @#0:0..1]");
    }

    @Test
    @DisplayName("long differences are capped without splitting surrogate pairs")
    void capsLongDescriptions() {
        final SourceUnit unit = RelexResultTest.unit("long", "a");
        final TokenBuffer without = bufferWithDiagnostics(unit, List.of());
        final TokenBuffer with = bufferWithDiagnostics(unit, List.of(
                "😀".repeat(200), "😀".repeat(200), "😀".repeat(200), "😀".repeat(200), "😀".repeat(200)));

        final String difference = RelexVerifier.firstDifference(without, with);
        assertThat(difference).isNotNull().hasSize(1_000).endsWith("...");
        assertThat(hasUnpairedSurrogate(difference)).isFalse();
    }

    @Test
    @DisplayName("a truncation boundary before a low surrogate drops the high surrogate")
    void dropsHighSurrogateAtTruncationBoundary() {
        final SourceUnit unit = RelexResultTest.unit("surrogate boundary", "a");
        final TokenBuffer without = bufferWithDiagnostics(unit, List.of());
        final TokenBuffer with = bufferWithDiagnostics(unit, List.of(
                "a".repeat(120), "a".repeat(120), "a".repeat(120), "a".repeat(120), "a".repeat(120),
                "a".repeat(240) + "😀"));

        final String difference = RelexVerifier.firstDifference(without, with);

        assertThat(difference).isNotNull().hasSize(999).endsWith("...");
        assertThat(hasUnpairedSurrogate(difference)).isFalse();
    }

    @Test
    @DisplayName("derived flag differences are rendered by TokenFlags")
    void reportsFlags() {
        final SourceUnit unit = RelexResultTest.unit("flags", "ab");
        final TokenBuffer joint = buffer(unit, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT, RelexResultTest.TestKind.PLUS),
                new int[]{0, 1}, new int[]{-1, -1}, new int[]{-1, -1});
        final TokenBuffer separated = buffer(unit, RelexResultTest.KINDS, null, false, false,
                List.of(RelexResultTest.TestKind.IDENT, RelexResultTest.TestKind.WHITESPACE),
                new int[]{0, 1}, new int[]{-1, -1}, new int[]{-1, -1});

        assertThat(RelexVerifier.firstDifference(joint, separated))
                .isEqualTo("flags differs at token 0: incremental=JOINT_WITH_NEXT,AT_LINE_START, "
                        + "full=AT_LINE_START");
    }

    /**
     * Builds one token and attaches each diagnostic message to it in order.
     *
     * @param unit the source unit
     * @param messages the diagnostic messages
     * @return the complete buffer
     */
    @NotNull
    private static TokenBuffer bufferWithDiagnostics(@NotNull final SourceUnit unit,
                                                     @NotNull final List<String> messages) {
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, RelexResultTest.KINDS.vocabulary());
        builder.add(RelexResultTest.KINDS.kind(RelexResultTest.TestKind.IDENT), 0, 0);
        for (final String message : messages) {
            builder.diagnostic(Diagnostic.error(unit.span(0, 1), message));
        }
        return builder.build(unit.length());
    }

    /**
     * Reports whether a string contains an unpaired UTF-16 surrogate.
     *
     * @param value the string to inspect
     * @return {@code true} when a surrogate does not have its required partner
     */
    private static boolean hasUnpairedSurrogate(@NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    return true;
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Creates a mode table containing the default base stack.
     *
     * @return a fresh mode table
     */
    @NotNull
    private static ModeTable table() {
        return ModeTable.create(LexOptions.defaults().initialModes());
    }

    /**
     * Builds a complete buffer from literal token columns.
     *
     * @param unit the source unit
     * @param kinds the vocabulary mapping
     * @param table the optional mode table
     * @param states whether to record mode states
     * @param lookahead whether to record lookahead extents
     * @param declarations the non-EOF token declarations
     * @param starts the token starts
     * @param stateValues the token states
     * @param lookaheadEnds the token lookahead ends
     * @return a complete immutable buffer
     */
    @NotNull
    private static TokenBuffer buffer(@NotNull final SourceUnit unit,
                                      @NotNull final EnumKinds<RelexResultTest.TestKind> kinds,
                                      @Nullable final ModeTable table, final boolean states, final boolean lookahead,
                                      @NotNull final List<RelexResultTest.TestKind> declarations,
                                      @NotNull final int[] starts, @NotNull final int[] stateValues,
                                      @NotNull final int[] lookaheadEnds) {
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, kinds.vocabulary(), starts[0]);
        if (states) {
            builder.recordStates(Objects.requireNonNull(table, "table"));
        }
        if (lookahead) {
            builder.recordLookahead();
        }
        for (int index = 0; index < declarations.size(); index++) {
            final SyntaxKind kind = kinds.kind(declarations.get(index));
            builder.add(kind, starts[index], 0, stateValues[index], lookaheadEnds[index]);
        }
        return builder.build(unit.length());
    }
}
