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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token-buffer builder invariants, metadata columns and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferBuilderTest {

    @Test
    @DisplayName("empty source builds one zero-width EOF token")
    void buildsEmptyRange() {
        final TokenBuffer buffer = builder("").build(0);

        assertAll(
                () -> assertThat(buffer.size()).isEqualTo(1),
                () -> assertThat(buffer.kind(0)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(buffer.start(0)).isZero(),
                () -> assertThat(buffer.end(0)).isZero(),
                () -> assertThat(buffer.indexAt(0)).isZero(),
                () -> assertThat(buffer.flags(0)).isEqualTo(TokenFlags.AT_LINE_START),
                () -> assertThat(buffer.dump()).isEqualTo("EOF@0..0 \"\" [AT_LINE_START]\n"));
    }

    @Test
    @DisplayName("builder rejects start offsets outside captured source text")
    void rejectsInvalidStartOffsets() {
        final SourceUnit unit = unit("abc");
        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), 4)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenBuffer.builder(null, LexKind.KINDS.vocabulary())).withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, null)).withMessage("vocabulary"));
    }

    @Test
    @DisplayName("builder accepts a start offset at the captured source-text end")
    void acceptsStartOffsetAtSourceTextEnd() {
        final TokenBuffer buffer = TokenBuffer.builder(unit("x"), LexKind.KINDS.vocabulary(), 1).build(1);

        assertAll(
                () -> assertThat(buffer.startOffset()).isEqualTo(1),
                () -> assertThat(buffer.endOffset()).isEqualTo(1),
                () -> assertThat(buffer.start(0)).isEqualTo(1),
                () -> assertThat(buffer.end(0)).isEqualTo(1),
                () -> assertThat(buffer.flags(0)).isZero());
    }

    @Test
    @DisplayName("build rejects decreasing starts as T2 at the second token")
    void rejectsDecreasingStarts() {
        final TokenBuffer.Builder builder = builder("abc")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NUMBER), 2, 0)
                .add(kind(LexKind.IDENT), 1, 0);

        assertThatIllegalStateException().isThrownBy(() -> builder.build(3))
                .withMessageContaining("T2").withMessageContaining("token 2");
    }

    @Test
    @DisplayName("build rejects gaps caused by an empty token list over a non-empty range as T2")
    void rejectsUncoveredNonEmptyRange() {
        assertThatIllegalStateException().isThrownBy(() -> builder("abc").build(3))
                .withMessageContaining("T2").withMessageContaining("token 0");
    }

    @Test
    @DisplayName("build rejects node kinds and foreign registry token kinds as T5")
    void rejectsKindsOutsideVocabularyTokens() {
        final SyntaxKind foreign = KindRegistry.create().register("foreign", "IDENT", KindSpec.token());
        final TokenBuffer.Builder node = builder("a").add(kind(LexKind.FILE), 0, 0);
        final TokenBuffer.Builder otherRegistry = builder("a").add(foreign, 0, 0);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> node.build(1))
                        .withMessageContaining("T5").withMessageContaining("token 0"),
                () -> assertThatIllegalStateException().isThrownBy(() -> otherRegistry.build(1))
                        .withMessageContaining("T5").withMessageContaining("token 0"));
    }

    @Test
    @DisplayName("build rejects zero-width ordinary tokens but accepts zero-width virtual tokens")
    void validatesZeroWidthTokens() {
        final TokenBuffer.Builder ordinary = builder("a")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NUMBER), 0, 0);
        final TokenBuffer virtual = builder("a")
                .add(kind(LexKind.INDENT), 0, 0)
                .add(kind(LexKind.IDENT), 0, 0)
                .build(1);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> ordinary.build(1))
                        .withMessageContaining("T3").withMessageContaining("token 0"),
                () -> assertThat(virtual.kind(0)).isSameAs(kind(LexKind.INDENT)),
                () -> assertThat(virtual.start(0)).isEqualTo(virtual.end(0)));
    }

    @Test
    @DisplayName("build rejects caller-added EOF before its own final EOF as T1")
    void rejectsEarlyEof() {
        final TokenBuffer.Builder builder = builder("a")
                .add(kind(LexKind.EOF), 0, 0)
                .add(kind(LexKind.IDENT), 0, 0);

        assertThatIllegalStateException().isThrownBy(() -> builder.build(1))
                .withMessageContaining("T1").withMessageContaining("token 0");
    }

    @Test
    @DisplayName("add accepts only lexer-settable flags and sentinel-bounded metadata")
    void validatesAddArguments() {
        final TokenBuffer.Builder builder = builder("a");
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.add(kind(LexKind.IDENT), 0, TokenFlags.JOINT_WITH_NEXT))
                        .withMessageContaining("0x4"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.add(kind(LexKind.IDENT), -1, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.add(kind(LexKind.IDENT), 0, 0, -2, -1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.add(kind(LexKind.IDENT), 0, 0, -1, -2)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.add(null, 0, 0))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("metadata values require their columns and columns require pre-token one-time configuration")
    void validatesMetadataConfiguration() {
        final ModeTable table = ModeTable.create(ModeStack.of(new Mode(0)));
        final TokenBuffer.Builder noColumns = builder("a");
        final TokenBuffer.Builder afterToken = builder("a").add(kind(LexKind.IDENT), 0, 0);
        final TokenBuffer.Builder configured = builder("a").recordStates(table).recordLookahead();

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> noColumns.add(kind(LexKind.IDENT), 0, 0, 0, -1))
                        .withMessageContaining("states"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> noColumns.add(kind(LexKind.IDENT), 0, 0, -1, 1))
                        .withMessageContaining("lookahead"),
                () -> assertThatIllegalStateException().isThrownBy(() -> afterToken.recordStates(table)),
                () -> assertThatIllegalStateException().isThrownBy(afterToken::recordLookahead),
                () -> assertThatIllegalStateException().isThrownBy(() -> configured.recordStates(table)),
                () -> assertThatIllegalStateException().isThrownBy(configured::recordLookahead),
                () -> assertThatNullPointerException().isThrownBy(() -> builder("a").recordStates(null))
                        .withMessage("table"));
    }

    @Test
    @DisplayName("recorded states and default lookahead values survive build including EOF sentinels")
    void recordsOptionalColumns() {
        final ModeStack base = ModeStack.of(new Mode(0));
        final ModeTable table = ModeTable.create(base);
        final TokenBuffer buffer = builder("ab")
                .recordStates(table)
                .recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, 0, 2)
                .add(kind(LexKind.IDENT), 1, 0)
                .build(2);

        assertAll(
                () -> assertThat(buffer.hasStates()).isTrue(),
                () -> assertThat(buffer.modeTable()).isSameAs(table),
                () -> assertThat(buffer.state(0)).isZero(),
                () -> assertThat(buffer.state(1)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(buffer.state(2)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(buffer.hasLookahead()).isTrue(),
                () -> assertThat(buffer.lookaheadEnd(0)).isEqualTo(2),
                () -> assertThat(buffer.lookaheadEnd(1)).isEqualTo(2),
                () -> assertThat(buffer.lookaheadEnd(2)).isEqualTo(2));
    }

    @Test
    @DisplayName("recorded optional columns grow beyond their initial capacity")
    void growsOptionalColumns() {
        final ModeTable table = ModeTable.create(ModeStack.of(new Mode(0)));
        final TokenBuffer.Builder builder = builder("abcdefghijklmnopqrst")
                .recordStates(table)
                .recordLookahead();
        for (int index = 0; index < 20; index++) {
            builder.add(kind(LexKind.IDENT), index, 0, 0, index + 1);
        }
        final TokenBuffer buffer = builder.build(20);

        assertAll(
                () -> assertThat(buffer.state(16)).isZero(),
                () -> assertThat(buffer.state(19)).isZero(),
                () -> assertThat(buffer.state(20)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(buffer.lookaheadEnd(16)).isEqualTo(17),
                () -> assertThat(buffer.lookaheadEnd(19)).isEqualTo(20),
                () -> assertThat(buffer.lookaheadEnd(20)).isEqualTo(20));
    }

    @Test
    @DisplayName("absent optional columns report absence and reject access")
    void reportsAbsentOptionalColumns() {
        final TokenBuffer buffer = builder("a").add(kind(LexKind.IDENT), 0, 0).build(1);

        assertAll(
                () -> assertThat(buffer.hasStates()).isFalse(),
                () -> assertThat(buffer.modeTable()).isNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> buffer.state(0))
                        .withMessage("mode states were not recorded"),
                () -> assertThat(buffer.hasLookahead()).isFalse(),
                () -> assertThatIllegalStateException().isThrownBy(() -> buffer.lookaheadEnd(0))
                        .withMessage("lookahead extents were not recorded"));
    }

    @Test
    @DisplayName("build rejects lookahead before token end and beyond covered end plus one")
    void validatesLookaheadExtents() {
        final TokenBuffer.Builder below = builder("ab").recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, -1, 0)
                .add(kind(LexKind.IDENT), 1, 0, -1, 2);
        final TokenBuffer.Builder above = builder("ab").recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, -1, 4)
                .add(kind(LexKind.IDENT), 1, 0, -1, 2);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> below.build(2))
                        .withMessageContaining("token 0"),
                () -> assertThatIllegalStateException().isThrownBy(() -> above.build(2))
                        .withMessageContaining("token 0"));
    }

    @Test
    @DisplayName("diagnostics require a token and retain attachment order")
    void attachesDiagnostics() {
        final Diagnostic first = Diagnostic.builder(Severity.ERROR, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(Severity.WARNING, Message.text("second")).build();
        final TokenBuffer.Builder empty = builder("a");
        final TokenBuffer buffer = builder("a")
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(first)
                .diagnostic(second)
                .build(1);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> empty.diagnostic(first)),
                () -> assertThatNullPointerException().isThrownBy(() -> empty.diagnostic(null))
                        .withMessage("diagnostic"),
                () -> assertThat(buffer.hasDiagnostics()).isTrue(),
                () -> assertThat(buffer.diagnostics(0)).containsExactly(first, second).isUnmodifiable(),
                () -> assertThat(buffer.diagnostics()).containsExactly(first, second).isUnmodifiable(),
                () -> assertThat(buffer.diagnostics(1)).isEmpty());
    }

    @Test
    @DisplayName("deferred EOF diagnostics attach after EOF is appended")
    void attachesDeferredEofDiagnostics() {
        final Diagnostic first = Diagnostic.builder(Severity.ERROR, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(Severity.WARNING, Message.text("second")).build();
        final TokenBuffer.Builder builder = builder("");
        builder.eofDiagnostic(first);
        builder.eofDiagnostic(second);

        final TokenBuffer buffer = builder.build(0);

        assertAll(
                () -> assertThat(buffer.size()).isEqualTo(1),
                () -> assertThat(buffer.kind(0)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(buffer.diagnostics(0)).containsExactly(first, second),
                () -> assertThat(buffer.diagnostics()).containsExactly(first, second));
    }

    @Test
    @DisplayName("deferred EOF diagnostics reject null and use the builder lifecycle")
    void validatesDeferredEofDiagnostics() {
        final TokenBuffer.Builder builder = builder("");

        assertThatNullPointerException().isThrownBy(() -> builder.eofDiagnostic(null))
                .withMessage("diagnostic");
        final TokenBuffer built = builder.build(0);
        assertThat(built.size()).isEqualTo(1);
        assertThatIllegalStateException().isThrownBy(() -> builder.eofDiagnostic(
                Diagnostic.builder(Severity.ERROR, Message.text("late")).build()))
                .withMessage("token buffer builder was already built");
    }

    @Test
    @DisplayName("build consumes the builder and all later mutations fail")
    void enforcesSingleUseLifecycle() {
        final ModeTable table = ModeTable.create(ModeStack.of(new Mode(0)));
        final TokenBuffer.Builder builder = builder("a").add(kind(LexKind.IDENT), 0, 0);
        final TokenBuffer buffer = builder.build(1);
        final TokenBuffer.Builder failed = builder("a")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.NUMBER), 0, 0);
        assertThatIllegalStateException().isThrownBy(() -> failed.build(1)).withMessageContaining("T3");

        assertAll(
                () -> assertThat(buffer.size()).isEqualTo(2),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.build(1))
                        .withMessage("token buffer builder was already built"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> builder.add(kind(LexKind.IDENT), 0, 0)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> builder.diagnostic(
                                Diagnostic.builder(Severity.ERROR, Message.text("late")).build())),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.recordStates(table)),
                () -> assertThatIllegalStateException().isThrownBy(builder::recordLookahead),
                () -> assertThatIllegalStateException().isThrownBy(() -> failed.add(kind(LexKind.IDENT), 0, 0))
                        .withMessage("token buffer builder was already built"));
    }

    @Test
    @DisplayName("an invalid covered end consumes the builder")
    void invalidEndOffsetConsumesBuilder() {
        final TokenBuffer.Builder builder = builder("a").add(kind(LexKind.IDENT), 0, 0);

        assertThatIllegalArgumentException().isThrownBy(() -> builder.build(2));

        assertThatIllegalStateException().isThrownBy(() -> builder.add(kind(LexKind.IDENT), 0, 0))
                .withMessage("token buffer builder was already built");
    }

    @Test
    @DisplayName("build validates covered end bounds and exposes builder summary")
    void validatesEndAndRendersBuilder() {
        final TokenBuffer.Builder beforeStart = TokenBuffer.builder(
                unit("abc"), LexKind.KINDS.vocabulary(), 1).add(kind(LexKind.IDENT), 1, 0);
        final TokenBuffer.Builder beyondText = builder("abc").add(kind(LexKind.IDENT), 0, 0);
        final TokenBuffer.Builder summary = builder("abc").add(kind(LexKind.IDENT), 0, 0);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> beforeStart.build(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> beyondText.build(4)),
                () -> assertThat(summary).hasToString("TokenBuffer.Builder[unit=0, tokens=1, from=0]"));
    }

    /**
     * Creates a builder over one standalone source.
     *
     * @param text the complete source text
     * @return the empty builder
     */
    @NotNull
    private static TokenBuffer.Builder builder(@NotNull final String text) {
        return TokenBuffer.builder(unit(text), LexKind.KINDS.vocabulary());
    }

    /**
     * Creates one standalone source unit.
     *
     * @param text the complete source text
     * @return a new unit whose dense id is zero
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.lex", text));
    }

    /**
     * Resolves a test declaration to its interned kind.
     *
     * @param declaration the enum declaration
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }

    /**
     * Supplies a structural mode value.
     *
     * @param value the state payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mode(int value) implements LexMode {
    }
}
