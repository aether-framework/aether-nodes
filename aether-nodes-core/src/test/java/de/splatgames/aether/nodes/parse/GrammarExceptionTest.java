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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.Span;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies grammar exceptions retain complete diagnostics and actionable source context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GrammarExceptionTest {

    @Test
    @DisplayName("no-progress failures retain code, position, anchor, help and actionable message context")
    void carriesNoProgressDiagnostic() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "abc")), ParseOptions.defaults());
        final GrammarException exception = catchGrammar(() -> parser.requireAdvanced(0));

        assertAll(
                () -> assertThat(exception.code()).isSameAs(ParseCodes.NO_PROGRESS),
                () -> assertThat(exception.position()).isZero(),
                () -> assertThat(exception.diagnostic().severity()).isSameAs(Severity.BUG),
                () -> assertThat(exception.diagnostic().code()).isSameAs(ParseCodes.NO_PROGRESS),
                () -> assertThat(exception.diagnostic().anchorSpan()).isEqualTo(Span.of(0, 0, 3)),
                () -> assertThat(exception.diagnostic().notes()).hasSize(1),
                () -> assertThat(exception.diagnostic().notes().getFirst().message().toPlainString())
                        .contains("consume"),
                () -> assertThat(exception.getMessage())
                        .contains("AN0290", "position 0", "offset 0", "token `abc`"));
    }

    @Test
    @DisplayName("fuel exhaustion binds the configured lookup count into AN0291")
    void carriesFuelDiagnostic() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            parser.current();
        }
        final GrammarException exception = catchGrammar(parser::current);

        assertAll(
                () -> assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL),
                () -> assertThat(exception.diagnostic().message().toPlainString())
                        .isEqualTo("grammar ran out of fuel at `a` after 16 non-consuming lookups"),
                () -> assertThat(exception.getMessage()).contains("AN0291", "position 0"));
    }

    @Test
    @DisplayName("contract failures name every currently open marker")
    void namesOpenMarkers() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker first = parser.open();
        parser.open();
        final GrammarException exception = catchGrammar(
                () -> first.complete(TestParsers.kind(ParseKind.IDENT)));

        assertAll(
                () -> assertThat(exception.code()).isSameAs(ParseCodes.GRAMMAR_CONTRACT_VIOLATED),
                () -> assertThat(exception.diagnostic().severity()).isSameAs(Severity.BUG),
                () -> assertThat(exception.getMessage()).contains("open markers [0, 1]"));
    }

    @Test
    @DisplayName("event-limit failures retain an ERROR diagnostic regardless of grammar-bug policy")
    void carriesInputLimitDiagnostic() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withMaxEvents(ParseOptions.MIN_MAX_EVENTS));
        for (int index = 0; index < ParseOptions.MIN_MAX_EVENTS / 2; index++) {
            parser.open().complete(TestParsers.kind(ParseKind.EXPR));
        }
        final GrammarException exception = catchGrammar(parser::open);

        assertAll(
                () -> assertThat(exception.code()).isSameAs(ParseCodes.INPUT_TOO_LARGE),
                () -> assertThat(exception.diagnostic().severity()).isSameAs(Severity.ERROR),
                () -> assertThat(exception.diagnostic().message().toPlainString())
                        .isEqualTo("input is too large to parse (limit 1024 events)"),
                () -> assertThat(exception.getMessage()).contains("AN0206", "event limit"));
    }

    /**
     * Captures one expected grammar exception while preserving its concrete type.
     *
     * @param action the failing grammar operation
     * @return the thrown grammar exception
     */
    @NotNull
    private static GrammarException catchGrammar(@NotNull final ThrowingCallable action) {
        final GrammarException[] captured = new GrammarException[1];
        assertThatThrownBy(action).isInstanceOfSatisfying(
                GrammarException.class, exception -> captured[0] = exception);
        return captured[0];
    }
}
