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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.runtime.AbortKind;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.EvaluationStats;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies calculator tree interpretation, runtime limits, rendering and parser integration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalcInterpreterTest {

    /**
     * Zero-valued statistics used to construct non-running evaluator outcomes.
     */
    @NotNull
    private static final EvaluationStats ZERO_STATS =
            new EvaluationStats(0L, 0, 0L, 0L, Duration.ZERO);

    @Test
    @DisplayName("a parsed calculator expression evaluates to decimal text")
    void evaluatesParsedExpressionToText() {
        final TextResult result = evaluateText("(4 - 1) * 3", Cancellation.NONE);

        assertEquals("9", result.text());
        assertTrue(result.diagnostics().isEmpty());
    }

    @Test
    @DisplayName("malformed calculator text returns null and keeps the parser diagnostic")
    void malformedTextReturnsParserDiagnostic() {
        final TextResult result = evaluateText("1 + * 2", Cancellation.NONE);

        assertNull(result.text());
        assertTrue(result.diagnostics().hasErrors());
    }

    @Test
    @DisplayName("deep calculator tree parsing reports the nesting limit without exhausting the native stack")
    void deepTreeParsingStaysBounded() {
        final TextResult result = evaluateText("(".repeat(512) + "1", Cancellation.NONE);

        assertAll(
                () -> assertNull(result.text()),
                () -> assertEquals(1, result.diagnostics().all().size()),
                () -> assertEquals("AN0202",
                        Objects.requireNonNull(result.diagnostics().all().getFirst().code()).id()));
    }

    @Test
    @DisplayName("calculator text accepts 511 groups and rejects the 512th group")
    void nestingLimitIsExact() {
        final TextResult accepted = evaluateText("(".repeat(511) + "1" + ")".repeat(511), Cancellation.NONE);
        final TextResult rejected = evaluateText("(".repeat(512) + "1" + ")".repeat(512), Cancellation.NONE);

        assertAll(
                () -> assertEquals("1", accepted.text()),
                () -> assertTrue(accepted.diagnostics().isEmpty()),
                () -> assertNull(rejected.text()),
                () -> assertEquals(1, rejected.diagnostics().all().size()),
                () -> assertEquals("AN0202",
                        Objects.requireNonNull(rejected.diagnostics().all().getFirst().code()).id()));
    }

    @Test
    @DisplayName("calculator text far beyond the nesting limit returns a parser diagnostic without overflowing")
    void nestingBeyondLimitDoesNotOverflow() {
        final TextResult result = evaluateText("(".repeat(512) + "1" + ")".repeat(512), Cancellation.NONE);

        assertAll(
                () -> assertNull(result.text()),
                () -> assertEquals(1, result.diagnostics().all().size()),
                () -> assertEquals("AN0202",
                        Objects.requireNonNull(result.diagnostics().all().getFirst().code()).id()));
    }

    @Test
    @DisplayName("the interpreter charges exactly one step per calculator node")
    void chargesOneStepPerNode() {
        final CalcTrees.Expr chain = CalcTrees.chain(100);
        final EvaluationResult<Long> rejected = CalcInterpreter.evaluate(
                chain, ExecutionLimits.RESTRICTIVE.withMaxSteps(200).withDeadline(null));
        final EvaluationResult<Long> accepted = CalcInterpreter.evaluate(
                chain, ExecutionLimits.RESTRICTIVE.withMaxSteps(201).withDeadline(null));

        assertAll(
                () -> assertEquals(AbortKind.STEPS,
                        assertInstanceOf(EvaluationResult.Aborted.class, rejected).abort().kind()),
                () -> assertEquals("AN0650", Objects.requireNonNull(rejected.toDiagnostic().code()).id()),
                () -> assertEquals(100L,
                        assertInstanceOf(EvaluationResult.Completed.class, accepted).value()));
    }

    @Test
    @DisplayName("a deeply left-nested calculator tree evaluates on the large-stack thread")
    void evaluatesDeepTree() {
        final EvaluationResult<Long> result = CalcInterpreter.evaluate(
                CalcTrees.chain(100_000),
                ExecutionLimits.RESTRICTIVE.withMaxSteps(200_001).withDeadline(null));

        assertEquals(100_000L, assertInstanceOf(EvaluationResult.Completed.class, result).value());
    }

    @Test
    @DisplayName("describe handles completed, aborted, failed and unresponsive outcomes")
    void describesEveryOutcomeShape() {
        final EvaluationResult<Long> completed = new EvaluationResult.Completed<>(9L, ZERO_STATS);
        final EvaluationResult<Long> aborted = CalcInterpreter.evaluate(
                CalcTrees.chain(1), ExecutionLimits.RESTRICTIVE.withMaxSteps(0).withDeadline(null));
        final EvaluationResult<Long> failed = new EvaluationResult.Failed<>(
                new IllegalStateException("broken"), ZERO_STATS);
        final EvaluationResult<Long> unresponsive = new EvaluationResult.Unresponsive<>(
                Duration.ofSeconds(1), AbortKind.CANCELLED);

        assertAll(
                () -> assertEquals("9", CalcInterpreter.describe(completed)),
                () -> assertTrue(CalcInterpreter.describe(aborted).contains("step limit")),
                () -> assertEquals("failed: IllegalStateException", CalcInterpreter.describe(failed)),
                () -> assertEquals("stuck", CalcInterpreter.describe(unresponsive)));
    }

    @Test
    @DisplayName("the interpreter matches every existing successful calculator golden input")
    void matchesCalculatorGoldenInputs() throws IOException {
        final Path directory = Path.of("src/test/resources/examples/calc/ok");
        try (Stream<Path> paths = Files.walk(directory)) {
            for (final Path path : paths.filter(file -> file.toString().endsWith(".calc")).toList()) {
                final String source = Files.readString(path);
                final LanguageResult<Long> reference = Calculator.evaluate(source);
                final TextResult interpreted = evaluateText(source, Cancellation.NONE);
                assertEquals(
                        Long.toString(Objects.requireNonNull(reference.value())),
                        interpreted.text(),
                        path::toString);
                assertTrue(interpreted.diagnostics().isEmpty(), path::toString);
            }
        }
    }

    @Test
    @DisplayName("a cancelled token stops calculator parsing")
    void cancellationStopsParsing() {
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();
            assertThrows(CancelledException.class,
                    () -> evaluateText("1 + 2", cancellation.token()));
        }
    }

    @Test
    @DisplayName("interpreter entry points reject null")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void rejectsNulls() {
        final CalcTrees.Expr root = CalcTrees.chain(1);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(
                SourceText.of("null.calc", "1"), ResourceId.parse("mem:/null.calc"));
        final Diagnostics diagnostics = Calculator.CALC.newDiagnostics();

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.evaluate(null, ExecutionLimits.RESTRICTIVE)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.evaluate(root, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.evaluateToText(null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.evaluateToText(unit, null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.evaluateToText(unit, diagnostics, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.describe(null)),
                () -> assertThrows(NullPointerException.class,
                        () -> CalcInterpreter.main(null)));
    }

    /**
     * Parses and interprets one in-memory calculator source.
     *
     * @param text source text
     * @param cancellation parse cancellation signal
     * @return result text and finished diagnostics
     */
    @NotNull
    private static TextResult evaluateText(@NotNull final String text,
                                           @NotNull final Cancellation cancellation) {
        final SourceMap sources = SourceMap.create(Calculator.CALC.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("test.calc", text), ResourceId.parse("mem:/test.calc"));
        final Diagnostics diagnostics = Calculator.CALC.newDiagnostics();
        final String result = CalcInterpreter.evaluateToText(unit, diagnostics, cancellation);
        return new TextResult(result, diagnostics.finish());
    }

    /**
     * Retains calculator text evaluation observations.
     *
     * @param text decimal result or {@code null}
     * @param diagnostics finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TextResult(@Nullable String text, @NotNull DiagnosticList diagnostics) {
    }
}
