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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.parse.TestParsers.buffer;
import static de.splatgames.aether.nodes.parse.TestParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable parser results, fail-fast conversion and event replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseResultTest {

    @Test
    @DisplayName("the constructor snapshots lists and accessors expose literal state")
    void snapshotsState() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final Diagnostic suppressed = Diagnostic.builder(Severity.ERROR, Message.text("suppressed")).build();
        final List<Diagnostic> diagnostics = new ArrayList<>(List.of(warning));
        final List<Diagnostic> suppressedDiagnostics = new ArrayList<>(List.of(suppressed));
        final TokenBuffer tokens = buffer(piece(ParseKind.IDENT, "x"));
        final ParseResult<String> result = new ParseResult<>("value", null, tokens, diagnostics,
                suppressedDiagnostics, null, InputStatus.COMPLETE, false, 1);
        diagnostics.clear();
        suppressedDiagnostics.clear();

        assertAll(
                () -> assertThat(result.value()).isEqualTo("value"),
                () -> assertThat(result.events()).isNull(),
                () -> assertThat(result.tokens()).isSameAs(tokens),
                () -> assertThat(result.diagnostics()).containsExactly(warning).isUnmodifiable(),
                () -> assertThat(result.suppressedDiagnostics()).containsExactly(suppressed).isUnmodifiable(),
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.errorReported()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE),
                () -> assertThat(result.aborted()).isFalse(),
                () -> assertThat(result.endPosition()).isEqualTo(1),
                () -> assertThat(result.toString()).isEqualTo(
                        "ParseResult[status=COMPLETE, diagnostics=1, suppressed=1, value=present, endPosition=1]"));
    }

    @Test
    @DisplayName("valueOrThrow returns through warnings and rejects a null success value")
    void convertsSuccessfulValues() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final TokenBuffer tokens = buffer();
        final ParseResult<String> withWarning = new ParseResult<>("value", null, tokens, List.of(warning), List.of(),
                null, InputStatus.EMPTY, false, 0);
        final ParseResult<String> nullValue = new ParseResult<>(null, null, tokens, List.of(), List.of(),
                null, InputStatus.EMPTY, false, 0);

        assertAll(
                () -> assertThat(withWarning.valueOrThrow()).isEqualTo("value"),
                () -> assertThatIllegalStateException().isThrownBy(nullValue::valueOrThrow)
                        .withMessage("the parse produced no value and reported no error"));
    }

    @Test
    @DisplayName("valueOrThrow carries every submitted diagnostic when an error exists")
    void convertsDiagnosticFailure() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final Diagnostic error = Diagnostic.builder(Severity.ERROR, Message.text("error")).build();
        final ParseResult<String> result = new ParseResult<>("value", null, buffer(), List.of(warning, error),
                List.of(), null, InputStatus.INVALID, false, 0);

        assertThatThrownBy(result::valueOrThrow)
                .isInstanceOfSatisfying(DiagnosticException.class, failure ->
                        assertThat(failure.diagnostics()).containsExactly(warning, error));
    }

    @Test
    @DisplayName("an aborted result without an error still fails loudly")
    void guardsAbortedInvariant() {
        final ParseResult<String> result = new ParseResult<>(null, null, buffer(), List.of(), List.of(),
                null, InputStatus.INVALID, true, 0);

        assertThatThrownBy(result::valueOrThrow)
                .isInstanceOf(DiagnosticException.class)
                .hasMessage("compilation failed without diagnostics");
    }

    @Test
    @DisplayName("replay delegates in both modes and rejects value-mode results")
    void replaysEvents() {
        final ParseResult<Void> result = TestParsers.treeResult(
                buffer(piece(ParseKind.IDENT, "x")), ParseOptions.tree(), Parser::bump);
        final ParseResult<String> valueResult = Parsing.parse(buffer(), parser -> parser, parser -> "value");
        final String expected = """
                ROOT@0..1
                  IDENT@0..1 "x"
                  EOF@1..1 ""
                """;

        assertAll(
                () -> assertThat(result.replay(new DumpSink(result.tokens()))).isEqualTo(expected),
                () -> assertThat(result.replay(new DumpSink(result.tokens()), () -> false)).isEqualTo(expected),
                () -> assertThatThrownBy(() -> result.replay(new DumpSink(result.tokens()), () -> true))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> valueResult.replay(new DumpSink(valueResult.tokens())))
                        .withMessage("this parse recorded no events: use TreeMode.EVENTS"));
    }

    @Test
    @DisplayName("constructor and replay reject invalid arguments")
    void rejectsInvalidArguments() {
        final TokenBuffer tokens = buffer();
        final ParseResult<String> result = new ParseResult<>("value", null, tokens, List.of(), List.of(),
                null, InputStatus.EMPTY, false, 0);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new ParseResult<>("value", null, null, List.of(), List.of(), null,
                                InputStatus.EMPTY, false, 0)).withMessage("tokens"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new ParseResult<>("value", null, tokens, null, List.of(), null,
                                InputStatus.EMPTY, false, 0)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new ParseResult<>("value", null, tokens, List.of(), null, null,
                                InputStatus.EMPTY, false, 0)),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        new ParseResult<>("value", null, tokens, List.of(), List.of(), null,
                                null, false, 0)).withMessage("status"),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new ParseResult<>("value", null, tokens, List.of(), List.of(), null,
                                InputStatus.EMPTY, false, -1)).withMessageContaining("endPosition"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> result.replay(null)).withMessage("sink"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> result.replay(new DumpSink(tokens), null))
                        .withMessage("cancellation"));
    }
}
