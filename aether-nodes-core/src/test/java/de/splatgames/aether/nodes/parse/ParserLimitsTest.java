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
import de.splatgames.aether.nodes.diagnostic.Severity;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser fuel, progress, event and cancellation limits at exact boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserLimitsTest {

    @Test
    @DisplayName("the lookup that reaches zero fuel raises AN0291 at the configured exact count")
    void exhaustsFuelAtExactCount() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.at(TestParsers.kind(ParseKind.IDENT))).isTrue();
        }

        assertThatThrownBy(() -> parser.at(TestParsers.kind(ParseKind.IDENT)))
                .isInstanceOfSatisfying(GrammarException.class, exception -> {
                    assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL);
                    assertThat(exception.position()).isZero();
                });
    }

    @Test
    @DisplayName("fuel remains exhausted after an out-of-fuel exception is caught")
    void keepsFuelExhaustedAfterException() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.EOF));
        }

        assertThatThrownBy(parser::current)
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL));
        assertThatThrownBy(parser::current)
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL));
    }

    @Test
    @DisplayName("raw position, EOF and absolute kind scans do not burn fuel")
    void rawScanDoesNotBurnFuel() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < 50_000; index++) {
            assertThat(parser.position()).isZero();
            assertThat(parser.atEof()).isTrue();
            assertThat(parser.kindAt(index)).isSameAs(TestParsers.kind(ParseKind.EOF));
        }

        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(parser.current()).isSameAs(TestParsers.kind(ParseKind.EOF));
        }
    }

    @Test
    @DisplayName("eating at EOF burns fuel and observes lookup cancellation")
    void eatingAtEofBurnsFuelAndObservesCancellation() {
        final Parser fuelParser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));
        for (int index = 0; index < ParseOptions.MIN_FUEL - 1; index++) {
            assertThat(fuelParser.eat(TestParsers.kind(ParseKind.IDENT))).isFalse();
        }
        assertThatThrownBy(() -> fuelParser.eat(TestParsers.kind(ParseKind.IDENT)))
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL));

        final AtomicBoolean cancelled = new AtomicBoolean();
        final Parser cancellationParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults()
                .withFuel(ParseOptions.LOOKUP_CANCELLATION_INTERVAL + 1)
                .withCancellation(cancelled::get));
        cancelled.set(true);
        for (int index = 0; index < ParseOptions.LOOKUP_CANCELLATION_INTERVAL - 1; index++) {
            assertThat(cancellationParser.eat(TestParsers.kind(ParseKind.IDENT))).isFalse();
        }
        assertThatThrownBy(() -> cancellationParser.eat(TestParsers.kind(ParseKind.IDENT)))
                .isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("successful consumption resets fuel to the configured budget")
    void consumptionResetsFuel() {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[32];
        Arrays.fill(pieces, TestParsers.piece(ParseKind.IDENT, "a"));
        final Parser parser = TestParsers.parser(TestParsers.buffer(pieces),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));

        for (int token = 0; token < pieces.length; token++) {
            for (int lookup = 0; lookup < ParseOptions.MIN_FUEL - 1; lookup++) {
                assertThat(parser.at(TestParsers.kind(ParseKind.IDENT))).isTrue();
            }
            parser.bump();
        }

        assertThat(parser.atEof()).isTrue();
    }

    @Test
    @DisplayName("requireAdvanced rejects invalid marks and reports AN0290 when no token moved")
    void requiresProgress() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());
        final int mark = parser.position();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.requireAdvanced(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> parser.requireAdvanced(1)),
                () -> assertThatThrownBy(() -> parser.requireAdvanced(mark))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code()).isSameAs(ParseCodes.NO_PROGRESS)));
        parser.bump();
        parser.requireAdvanced(mark);
    }

    @Test
    @DisplayName("event appending accepts the exact limit and rejects the next event with AN0206")
    void limitsEventsDuringParsing() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withMaxEvents(ParseOptions.MIN_MAX_EVENTS));
        for (int index = 0; index < ParseOptions.MIN_MAX_EVENTS / 2; index++) {
            parser.open().complete(TestParsers.kind(ParseKind.EXPR));
        }

        assertThatThrownBy(parser::open)
                .isInstanceOfSatisfying(GrammarException.class, exception -> {
                    assertThat(exception.code()).isSameAs(ParseCodes.INPUT_TOO_LARGE);
                    assertThat(exception.diagnostic().severity()).isSameAs(Severity.ERROR);
                });
    }

    @Test
    @DisplayName("finish reports AN0206 when EOF insertion would exceed an exactly filled event limit")
    void limitsFinishInsertion() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withMaxEvents(ParseOptions.MIN_MAX_EVENTS));
        final Marker[] markers = new Marker[ParseOptions.MIN_MAX_EVENTS / 2];
        for (int index = 0; index < markers.length; index++) {
            markers[index] = parser.open();
        }
        for (int index = markers.length - 1; index >= 0; index--) {
            markers[index].complete(TestParsers.kind(ParseKind.EXPR));
        }

        assertThatThrownBy(parser::finish)
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.INPUT_TOO_LARGE));
    }

    @Test
    @DisplayName("finish observes cancellation before scanning or mutating the event stream")
    void observesFinishCancellation() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final ParseOptions options = ParseOptions.tree().withCancellation(cancelled::get);
        final Parser parser = TestParsers.parser(TestParsers.buffer(), options);
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        cancelled.set(true);

        assertAll(
                () -> assertThatThrownBy(parser::finish).isSameAs(CancelledException.shared()),
                () -> assertThatIllegalStateException().isThrownBy(parser::finish)
                        .withMessage("parser already finished"),
                () -> assertThat(parser.toString()).contains("events=2", "mode=EVENTS"));
    }

    @Test
    @DisplayName("finish polls again while scanning a large event stream")
    void cancelsDuringFinishScan() {
        final AtomicBoolean armed = new AtomicBoolean();
        final AtomicInteger polls = new AtomicInteger();
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree()
                .withCancellation(() -> armed.get() && polls.incrementAndGet() >= 2));
        final Marker root = parser.open();
        for (int index = 0; index < 3_000; index++) {
            parser.open().complete(TestParsers.kind(ParseKind.EXPR));
        }
        root.complete(TestParsers.kind(ParseKind.ROOT));
        armed.set(true);

        assertThatThrownBy(parser::finish).isSameAs(CancelledException.shared());
        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("consume cancellation is checked when the 4096th significant token would be consumed")
    void cancelsAtConsumeInterval() {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[ParseOptions.CONSUME_CANCELLATION_INTERVAL];
        Arrays.fill(pieces, TestParsers.piece(ParseKind.IDENT, "a"));
        final AtomicBoolean cancelled = new AtomicBoolean();
        final Parser parser = TestParsers.parser(TestParsers.buffer(pieces),
                ParseOptions.defaults().withCancellation(cancelled::get));
        cancelled.set(true);
        for (int index = 0; index < ParseOptions.CONSUME_CANCELLATION_INTERVAL - 1; index++) {
            parser.bump();
        }

        assertThatThrownBy(parser::bump).isSameAs(CancelledException.shared());
        assertThat(parser.position()).isEqualTo(ParseOptions.CONSUME_CANCELLATION_INTERVAL - 1);
    }

    @Test
    @DisplayName("lookup cancellation is checked when the 65536th fuel-burning query begins")
    void cancelsAtLookupInterval() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withCancellation(cancelled::get));
        cancelled.set(true);
        for (int index = 0; index < ParseOptions.LOOKUP_CANCELLATION_INTERVAL - 1; index++) {
            parser.at(TestParsers.kind(ParseKind.IDENT));
        }

        assertThatThrownBy(() -> parser.at(TestParsers.kind(ParseKind.IDENT)))
                .isSameAs(CancelledException.shared());
        assertThat(parser.position()).isZero();
    }

    @Test
    @DisplayName("the repeated-error threshold accepts the limit and rejects the next entry")
    void limitsRepeatedErrorsAtOnePosition() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withRepeatedErrorThreshold(2));
        parser.error("first");
        parser.error("second");

        assertAll(
                () -> assertThat(parser.syntaxErrors()).hasSize(2),
                () -> assertThatThrownBy(() -> parser.error("third"))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS)));
    }

    @Test
    @DisplayName("grammar-reported and cascade-suppressed entries count toward the repeated-error threshold")
    void countsEveryRepeatedErrorEntry() {
        final Parser suppressed = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withRepeatedErrorThreshold(2));
        suppressed.error("first");
        suppressed.error("suppressed");
        final Parser reported = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withRepeatedErrorThreshold(2));
        final de.splatgames.aether.nodes.diagnostic.Diagnostic diagnostic =
                de.splatgames.aether.nodes.diagnostic.Diagnostic.builder(
                        Severity.ERROR, de.splatgames.aether.nodes.diagnostic.message.Message.text("reported")).build();
        reported.report(diagnostic);
        reported.report(diagnostic);

        assertAll(
                () -> assertThatThrownBy(() -> suppressed.error("third"))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS)),
                () -> assertThatThrownBy(() -> reported.report(diagnostic))
                        .isInstanceOfSatisfying(GrammarException.class,
                                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS)));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {51, 100, 511, 512})
    @DisplayName("unwinding nesting levels at one position does not exhaust the repeated-error bound")
    void allowsErrorsWhileUnwindingNesting(final int depth) {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.defaults());
        final NestingScope[] scopes = new NestingScope[depth];
        for (int index = 0; index < depth; index++) {
            scopes[index] = parser.nest();
        }

        for (int index = depth - 1; index >= 0; index--) {
            scopes[index].close();
            parser.error("missing closer");
        }

        assertAll(
                () -> assertThat(parser.syntaxErrors()).hasSize(depth),
                () -> assertThat(parser.submittedDiagnostics()).singleElement().satisfies(
                        diagnostic -> assertThat(diagnostic.code()).isSameAs(ParseCodes.UNEXPECTED_TOKEN)));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(TreeMode.class)
    @DisplayName("a same-position error loop is stopped in every tree mode")
    void boundsErrorLoopsInEveryTreeMode(@NotNull final TreeMode treeMode) {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(), ParseOptions.defaults().withTreeMode(treeMode));

        assertThatThrownBy(() -> {
            while (true) {
                parser.error("loop");
            }
        }).isInstanceOfSatisfying(GrammarException.class,
                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(TreeMode.class)
    @DisplayName("a same-position loop that enters and leaves nesting is stopped in every tree mode")
    void boundsDepthAlternatingErrorLoopsInEveryTreeMode(@NotNull final TreeMode treeMode) {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(), ParseOptions.defaults().withTreeMode(treeMode));

        assertThatThrownBy(() -> {
            for (int index = 0; index <= ParseOptions.DEFAULT_REPEATED_ERROR_THRESHOLD; index++) {
                try (NestingScope scope = parser.nest()) {
                    parser.error("inner");
                }
                parser.error("outer");
            }
        }).isInstanceOfSatisfying(GrammarException.class,
                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(TreeMode.class)
    @DisplayName("a same-position expect loop is stopped in every tree mode")
    void boundsExpectLoopsInEveryTreeMode(@NotNull final TreeMode treeMode) {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withTreeMode(treeMode));

        assertThatThrownBy(() -> {
            while (true) {
                parser.expect(TestParsers.kind(ParseKind.NUMBER));
            }
        }).isInstanceOfSatisfying(GrammarException.class,
                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(TreeMode.class)
    @DisplayName("a same-position marker and error loop is stopped in every tree mode")
    void boundsMarkerErrorLoopsInEveryTreeMode(@NotNull final TreeMode treeMode) {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(), ParseOptions.defaults().withTreeMode(treeMode));

        assertThatThrownBy(() -> {
            while (true) {
                parser.open().complete(TestParsers.kind(ParseKind.EXPR));
                parser.error("loop");
            }
        }).isInstanceOfSatisfying(GrammarException.class,
                exception -> assertThat(exception.code()).isSameAs(ParseCodes.REPEATED_ERRORS));
    }

    @Test
    @DisplayName("repeated consume-and-rewind speculation exhausts fuel")
    void boundsSpeculationLoops() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")),
                ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL));

        assertThatThrownBy(() -> {
            while (true) {
                try (Checkpoint checkpoint = parser.checkpoint()) {
                    parser.bump();
                    parser.rewind(checkpoint);
                }
            }
        }).isInstanceOfSatisfying(GrammarException.class,
                exception -> assertThat(exception.code()).isSameAs(ParseCodes.OUT_OF_FUEL));
    }

}
