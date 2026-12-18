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

package de.splatgames.aether.nodes.testkit.dump;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.Checkpoint;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.ParseTracer;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.SyntaxError;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable recovery traces, indentation repair and optional token text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TraceDumpTest {

    @Test
    @DisplayName("recovery trace omits positions, peeks and token text by default")
    void recordsKindOnlyRecovery() {
        final StringBuilder trace = new StringBuilder();

        TinyLanguage.parse("a + ?\n", TraceDump.recorder(trace));

        assertThat(trace.toString()).isEqualTo("""
                open
                  bump IDENT
                  bump PLUS
                  open
                    error[AN0201]: stray token
                    bump UNKNOWN
                  complete ERROR
                complete ROOT
                """);
    }

    @Test
    @DisplayName("token-aware recovery trace includes escaped significant-token text")
    void recordsRecoveryWithText() {
        final TokenBuffer tokens = TinyLanguage.tokens("a + ?\n");
        final StringBuilder trace = new StringBuilder();

        TinyLanguage.parse("a + ?\n", TraceDump.recorder(trace, tokens));

        assertThat(trace.toString()).isEqualTo("""
                open
                  bump IDENT "a"
                  bump PLUS "+"
                  open
                    error[AN0201]: stray token
                    bump UNKNOWN "?"
                  complete ERROR
                complete ROOT
                """);
    }

    @Test
    @DisplayName("token-aware traces refresh their spelling map after parser relexing")
    void relexRefreshesTokenTextMapping() {
        final TokenBuffer tokens = TinyLanguage.tokens("x ab");
        final Lexer perCharacter = context -> {
            if (context.eatIf(de.splatgames.aether.nodes.lex.CharClass.PATTERN_WHITE_SPACE)) {
                return TinyLanguage.kind(TinyLanguage.TinyKind.WHITESPACE);
            }
            context.advance();
            return TinyLanguage.kind(TinyLanguage.TinyKind.NUMBER);
        };
        final StringBuilder trace = new StringBuilder();
        final ParseOptions options = ParseOptions.tree().withRelexing(true)
                .withTracer(TraceDump.recorder(trace, tokens));

        final ParseResult<Void> result = Parsing.parseTree(tokens, TinyLanguage.kind(TinyLanguage.TinyKind.ROOT),
                options, Diagnostics.create(), parser -> parser, parser -> {
                    parser.bump();
                    parser.relexFrom(LexOptions.defaults().initialModes(), perCharacter);
                    while (!parser.atEof()) {
                        parser.bump();
                    }
                });

        assertThat(result.events()).isNotNull();
        assertThat(trace.toString()).isEqualTo("""
                open
                  bump IDENT "x"
                  bump NUMBER "a"
                  bump NUMBER "b"
                complete ROOT
                """);
    }

    @Test
    @DisplayName("a glued bump concatenates all consumed significant-token text")
    void gluedBumpConcatenatesText() {
        final TokenBuffer tokens = TinyLanguage.tokens("a+b");
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace, tokens);

        recorder.open(0);
        recorder.consume(0, TinyLanguage.kind(TinyLanguage.TinyKind.PLUS), 2);
        recorder.complete(0, TinyLanguage.kind(TinyLanguage.TinyKind.ROOT));

        assertThat(trace.toString()).isEqualTo("""
                open
                  bump PLUS "a+"
                complete ROOT
                """);
    }

    @Test
    @DisplayName("abandon closes its marker at the marker indentation")
    void recordsAbandon() {
        final StringBuilder trace = new StringBuilder();

        TinyLanguage.parse("a", TraceDump.recorder(trace), ParseOptions.defaults(), parser -> {
            final Marker marker = parser.open();
            marker.abandon();
            parser.bump();
        });

        assertThat(trace.toString()).isEqualTo("""
                open
                  open
                  abandon
                  bump IDENT
                complete ROOT
                """);
    }

    @Test
    @DisplayName("a following open repairs indentation after checkpoint rewind")
    void openRepairsIndentationAfterRewind() {
        final StringBuilder trace = new StringBuilder();

        TinyLanguage.parse("a", TraceDump.recorder(trace), ParseOptions.defaults(), parser -> {
            try (Checkpoint checkpoint = parser.checkpoint()) {
                parser.open();
                parser.bump();
                parser.rewind(checkpoint);
            }
            final Marker replacement = parser.open();
            parser.bump();
            replacement.complete(TinyLanguage.kind(TinyLanguage.TinyKind.ERROR));
        });

        assertThat(trace.toString()).isEqualTo("""
                open
                  checkpoint
                  open
                    bump IDENT
                    rewind
                  open
                    bump IDENT
                  complete ERROR
                complete ROOT
                """);
    }

    @Test
    @DisplayName("value mode uses a clamped depth counter for minus-one event indices")
    void valueModeNeverUsesNegativeIndentation() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        TinyLanguage.parseValue("a", recorder, parser -> {
            final Marker root = parser.open();
            parser.bump();
            root.complete(TinyLanguage.kind(TinyLanguage.TinyKind.ROOT));
        });
        recorder.abandon(-1);

        assertThat(trace.toString()).isEqualTo("""
                open
                  bump IDENT
                complete ROOT
                abandon
                """);
    }

    @Test
    @DisplayName("value-mode rewinds retain indentation for an unreported discarded marker")
    void valueModeRewindCanLeaveLaterLinesOverIndented() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        TinyLanguage.parseValue("a", recorder, parser -> {
            try (Checkpoint checkpoint = parser.checkpoint()) {
                parser.open();
                parser.bump();
                parser.rewind(checkpoint);
            }
            parser.bump();
        });

        assertThat(trace.toString()).isEqualTo("""
                checkpoint
                open
                  bump IDENT
                  rewind
                  bump IDENT
                """);
    }

    @Test
    @DisplayName("suppressed errors are marked and diagnostic quotes are escaped")
    void recordsSuppressedAndEscapedError() {
        final StringBuilder trace = new StringBuilder();

        TinyLanguage.parse("a", TraceDump.recorder(trace), ParseOptions.defaults(), parser -> {
            parser.error("first error");
            parser.error("quoted \"error\"");
            parser.bump();
        });

        assertThat(trace.toString()).isEqualTo("""
                open
                  error[AN0201]: first error
                  error[AN0201]: quoted \\\"error\\\" (suppressed)
                  bump IDENT
                complete ROOT
                """);
    }

    @Test
    @DisplayName("peek callbacks produce no trace output")
    void ignoresPeek() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        recorder.open(0);
        recorder.peek(0, TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), true);
        recorder.complete(0, TinyLanguage.kind(TinyLanguage.TinyKind.ROOT));

        assertThat(trace.toString()).isEqualTo("open\ncomplete ROOT\n");
    }

    @Test
    @DisplayName("reusing one recorder appends a second parse")
    void reuseAppends() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        TinyLanguage.parse("a", recorder);
        final String first = trace.toString();
        TinyLanguage.parse("a", recorder);

        assertThat(trace.toString()).isEqualTo(first + first);
    }

    @Test
    @DisplayName("out-of-range token positions omit text instead of breaking tracing")
    void mismatchedTokenInputOmitsText() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace, TinyLanguage.tokens(""));

        recorder.consume(5, TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), 1);

        assertThat(trace.toString()).isEqualTo("bump IDENT\n");
    }

    @Test
    @DisplayName("unknown marker completion and abandonment leave current depth intact")
    void unknownMarkersLeaveDepthIntact() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        recorder.open(2);
        recorder.complete(99, TinyLanguage.kind(TinyLanguage.TinyKind.NODE));
        recorder.abandon(99);
        recorder.complete(2, TinyLanguage.kind(TinyLanguage.TinyKind.ROOT));

        assertThat(trace.toString()).isEqualTo("""
                open
                  complete NODE
                  abandon
                complete ROOT
                """);
    }

    @Test
    @DisplayName("precede records the new marker and preserves subsequent nesting")
    void recordsPrecede() {
        final StringBuilder trace = new StringBuilder();
        final ParseTracer recorder = TraceDump.recorder(trace);

        recorder.open(0);
        recorder.precede(0, 3);
        recorder.consume(0, TinyLanguage.kind(TinyLanguage.TinyKind.IDENT), 1);
        recorder.complete(3, TinyLanguage.kind(TinyLanguage.TinyKind.NODE));
        recorder.complete(0, TinyLanguage.kind(TinyLanguage.TinyKind.ROOT));

        assertThat(trace.toString()).isEqualTo("""
                open
                  precede
                    bump IDENT
                  complete NODE
                complete ROOT
                """);
    }

    @Test
    @DisplayName("factories and callback reference parameters reject null by name")
    void rejectsNullArguments() {
        final ParseTracer recorder = TraceDump.recorder(new StringBuilder());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> TraceDump.recorder(null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TraceDump.recorder(new StringBuilder(), null))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> recorder.consume(0, null, 1))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> recorder.relex(null))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() -> recorder.complete(0, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> recorder.error((SyntaxError) null))
                        .withMessage("error"));
    }

    @Test
    @DisplayName("utility class is final with one private constructor")
    void utilityShapeIsClosed() {
        final Constructor<?>[] constructors = TraceDump.class.getDeclaredConstructors();

        assertAll(
                () -> assertThat(Modifier.isFinal(TraceDump.class.getModifiers())).isTrue(),
                () -> assertThat(constructors).hasSize(1),
                () -> assertThat(Modifier.isPrivate(constructors[0].getModifiers())).isTrue());
    }
}
