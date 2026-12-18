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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic token dumps, escaping, truncation, optional fields and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferDumpTest {

    @Test
    @DisplayName("dump emits one fixed-format newline-terminated line per token")
    void dumpsSimpleBuffer() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("dump.lex", " x"));
        final TokenBuffer buffer = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), 1)
                .add(kind(LexKind.IDENT), 1, 0)
                .build(2);

        assertThat(buffer.dump()).isEqualTo("""
                IDENT@1..2 "x" [JOINT_WITH_NEXT]
                EOF@2..2 ""
                """);
    }

    @Test
    @DisplayName("dump truncates after forty UTF-16 units and never splits a surrogate pair")
    void truncatesExcerptsWithoutSplittingPairs() {
        final TokenBuffer plain = builder("a".repeat(41))
                .add(kind(LexKind.STRING), 0, 0)
                .build(41);
        final String pairedText = "a".repeat(39) + Character.toString(0x1F642);
        final TokenBuffer paired = builder(pairedText)
                .add(kind(LexKind.STRING), 0, 0)
                .build(41);

        assertAll(
                () -> assertThat(plain.dump()).startsWith(
                        "STRING@0..41 \"" + "a".repeat(40) + "...\""),
                () -> assertThat(paired.dump()).startsWith(
                        "STRING@0..41 \"" + "a".repeat(39) + "...\""),
                () -> assertThat(paired.dump()).doesNotContain(String.valueOf((char) 0xD83D)));
    }

    @Test
    @DisplayName("dump uses short escapes braced hex escapes and literal astral characters")
    void escapesExcerptCharacters() {
        final String astral = Character.toString(0x1F642);
        final String text = "\"\\\n\r\t" + Character.toString(0)
                + Character.toString(0x202E) + Character.toString(0xFEFF)
                + String.valueOf((char) 0xD800) + astral;
        final TokenBuffer buffer = builder(text).add(kind(LexKind.STRING), 0, 0).build(text.length());
        final String expected = "STRING@0..11 \"\\\"\\\\\\n\\r\\t\\u{0000}\\u{202E}\\u{FEFF}"
                + "\\u{D800}" + astral + "\" [JOINT_WITH_NEXT,AT_LINE_START]\nEOF@11..11 \"\"\n";

        assertThat(buffer.dump()).isEqualTo(expected);
    }

    @Test
    @DisplayName("dump includes non-default state and lookahead fields only")
    void dumpsOptionalMetadata() {
        final ModeTable table = ModeTable.create(ModeStack.of(new Mode(0)));
        final TokenBuffer buffer = builder("a")
                .recordStates(table)
                .recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, 1, 2)
                .build(1);

        assertThat(buffer.dump()).isEqualTo("""
                IDENT@0..1 "a" [JOINT_WITH_NEXT,AT_LINE_START] {state=1} {lookahead=2}
                EOF@1..1 "" {state=-1}
                """);
    }

    @Test
    @DisplayName("diagnostics follow their token in attachment order with two-space indentation")
    void dumpsDiagnostics() {
        final Diagnostic first = Diagnostic.builder(Severity.ERROR, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(Severity.WARNING, Message.text("second")).build();
        final TokenBuffer buffer = builder("a")
                .add(kind(LexKind.ERROR_TOKEN), 0, TokenFlags.MALFORMED)
                .diagnostic(first)
                .diagnostic(second)
                .build(1);

        assertThat(buffer.dump()).isEqualTo("""
                ERROR_TOKEN@0..1 "a" [MALFORMED,JOINT_WITH_NEXT,AT_LINE_START]
                  error "first"
                  warning "second"
                EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("pre-cancelled dump aborts without a partial result while ordinary dump completes")
    void observesCancellationAtBoundedInterval() {
        final TokenBuffer.Builder builder = builder("");
        for (int index = 0; index < 100_000; index++) {
            builder.add(kind(LexKind.INDENT), 0, 0);
        }
        final TokenBuffer buffer = builder.build(0);
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertAll(
                () -> assertThatThrownBy(() -> buffer.dump(source.token()))
                        .isInstanceOf(CancelledException.class),
                () -> assertThat(buffer.dump()).startsWith("INDENT@0..0"),
                () -> assertThatNullPointerException().isThrownBy(() -> buffer.dump(null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("cancellation requested after the first poll aborts at the next bounded poll")
    void observesCancellationAfterDumpBegins() {
        final TokenBuffer.Builder builder = builder("");
        for (int index = 0; index < 65_537; index++) {
            builder.add(kind(LexKind.INDENT), 0, 0);
        }
        final TokenBuffer buffer = builder.build(0);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() > 1;

        assertThatThrownBy(() -> buffer.dump(cancellation)).isInstanceOf(CancelledException.class);

        assertThat(polls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("identical buffers produce byte-for-byte identical dumps")
    void dumpsDeterministically() {
        final TokenBuffer first = builder(" a")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 1, TokenFlags.USER_2)
                .build(2);
        final TokenBuffer second = builder(" a")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 1, TokenFlags.USER_2)
                .build(2);

        assertThat(first.dump()).isEqualTo(second.dump());
    }

    /**
     * Creates a builder over standalone source text.
     *
     * @param text the complete source text
     * @return the empty builder
     */
    @NotNull
    private static TokenBuffer.Builder builder(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("dump.lex", text));
        return TokenBuffer.builder(unit, LexKind.KINDS.vocabulary());
    }

    /**
     * Resolves a test kind declaration.
     *
     * @param declaration the declaration
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }

    /**
     * Supplies a structural mode value.
     *
     * @param value the mode payload
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Mode(int value) implements LexMode {
    }
}
