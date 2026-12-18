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

package de.splatgames.aether.nodes.examples.mote;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies Mote evaluation semantics, guest failures and cooperative runtime limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
@DisplayName("Mote interpreter")
final class MoteInterpreterTest {

    /**
     * Directory containing complete-language Mote samples.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/mote");

    @Test
    @DisplayName("the Fibonacci program prints the first ten values")
    void runsFibonacciProgram() throws IOException {
        final String text = Files.readString(CORPUS.resolve("ok/fib.mote"), StandardCharsets.UTF_8);
        final MoteRunner.Outcome outcome = run(text);

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals("""
                0 0
                1 1
                2 1
                3 2
                4 3
                5 5
                6 8
                7 13
                8 21
                9 34
                """, outcome.output());
        assertSame(MoteInterpreter.Unit.UNIT, outcome.value());
    }

    @Test
    @DisplayName("print separates values and the last top-level expression becomes the result")
    void printsValuesAndReturnsLastExpression() {
        final MoteRunner.Outcome outcome = run("""
                let name = "Mote";
                print("hello, " + name + "!", 1 + 2 * 3, true);
                if name == "Mote" { "yes" } else { "no" }
                """);

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals("hello, Mote! 7 true\n", outcome.output());
        assertEquals("yes", outcome.value());
    }

    @Test
    @DisplayName("arithmetic uses precedence, wrapping longs and integer division")
    void evaluatesIntegerArithmetic() {
        assertEquals(-1L, run("1 + 2 * (3 - 4)").value());
        assertEquals(Long.MIN_VALUE, run("9223372036854775807 + 1").value());
        assertEquals(3L, run("7 / 2").value());
    }

    @Test
    @DisplayName("blocks return a final bare expression and otherwise return unit")
    void evaluatesBlockValues() {
        assertEquals(1L, run("{ 1 }").value());
        assertSame(MoteInterpreter.Unit.UNIT, run("{ 1; }").value());
        assertSame(MoteInterpreter.Unit.UNIT, run("{ }").value());
        assertEquals(3L, run("{ if true { 1 } else { 2 } 3 }").value());
    }

    @Test
    @DisplayName("conditionals return the selected branch or unit without an alternative")
    void evaluatesConditionals() {
        assertEquals(1L, run("if true { 1 }").value());
        assertSame(MoteInterpreter.Unit.UNIT, run("if false { 1 }").value());
        assertEquals(2L, run("if false { 1 } else { 2 }").value());
    }

    @Test
    @DisplayName("while loops mutate var bindings and return unit")
    void evaluatesLoopsAndMutableBindings() {
        final MoteRunner.Outcome outcome = run("""
                var count = 3;
                while count > 0 { count = count - 1; }
                count
                """);

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals(0L, outcome.value());
    }

    @Test
    @DisplayName("while loops distinguish a block condition from their body")
    void evaluatesBlockConditionsWithTheirOwnBodies() {
        final MoteRunner.Outcome outcome = run("var i = 0; while { i < 3 } { i = i + 1; } i");

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals(3L, outcome.value());
    }

    @Test
    @DisplayName("same-scope and nested bindings shadow earlier values")
    void evaluatesShadowing() throws IOException {
        final String text = Files.readString(CORPUS.resolve("ok/shadow.mote"), StandardCharsets.UTF_8);
        final MoteRunner.Outcome outcome = run(text);

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals(2L, outcome.value());
    }

    @Test
    @DisplayName("functions may be called before declaration and read executed global bindings")
    void resolvesFunctionsAndGlobals() {
        final MoteRunner.Outcome outcome = run("""
                let answer = twice(base);
                let base = 21;
                fn twice(n: Int): Int { n * 2 }
                twice(base)
                """);

        assertFalse(outcome.succeeded());
        assertEquals("MT0101", code(outcome));
        final MoteRunner.Outcome afterBinding = run("""
                let base = 21;
                let answer = twice(base);
                fn twice(n: Int): Int { n * 2 }
                answer
                """);
        assertEquals(42L, afterBinding.value());
    }

    @Test
    @DisplayName("a user function named print overrides the built-in")
    void prefersUserPrintFunction() {
        final MoteRunner.Outcome outcome = run("fn print(n: Int): Int { n + 1 }\nprint(1)");

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals("", outcome.output());
        assertEquals(2L, outcome.value());
    }

    @Test
    @DisplayName("function calls see globals and parameters but not caller locals")
    void isolatesCallerLocals() {
        final MoteRunner.Outcome outcome = run("""
                fn read(): Int { local }
                fn outer(): Int { let local = 1; read() }
                outer()
                """);

        assertFalse(outcome.succeeded());
        assertEquals("MT0101", code(outcome));
    }

    @Test
    @DisplayName("logical operators short-circuit their right operand")
    void shortCircuitsLogicalOperators() {
        assertEquals(Boolean.FALSE, run("false && missing").value());
        assertEquals(Boolean.TRUE, run("true || missing").value());
    }

    @Test
    @DisplayName("equality accepts unlike types and concatenation is left-string directed")
    void evaluatesEqualityAndConcatenation() {
        assertEquals(Boolean.FALSE, run("1 == \"1\"").value());
        assertEquals(Boolean.TRUE, run("1 != \"1\"").value());
        assertEquals("a1", run("\"a\" + 1").value());
        assertEquals("MT0102", code(run("1 + \"a\"")));
    }

    @Test
    @DisplayName("documented runtime edge cases retain their Mote semantics")
    void evaluatesDocumentedRuntimeEdgeCases() {
        assertEquals("MT0102", code(run("1(2)")));
        assertEquals("\\q", run("\"\\q\"").value());
        assertEquals("MT0105", code(run("fn change(n: Int): Int { n = 2 } change(1)")));
        assertEquals("MT0102", code(run("if 1 { 2 }")));
        assertEquals("MT0102", code(run("while 1 { }")));
        final MoteRunner.Outcome printed = run("print()");
        assertEquals("\n", printed.output());
        assertTrue(printed.isUnit());
        assertEquals(2L, run("fn second(n: Int, n: Int): Int { n } second(1, 2)").value());
    }

    @Test
    @DisplayName("a block-like statement ends before a following unary expression")
    void terminatesBlockLikeStatements() {
        final MoteRunner.Outcome loop = run("var i = 0; while i < 1 { i = i + 1; }\n-i");
        final MoteRunner.Outcome conditional = run("var x = 0; if true { x = 1; }\n-x");

        assertEquals(-1L, loop.value());
        assertEquals(-1L, conditional.value());
    }

    @Test
    @DisplayName("runtime evaluation ignores parsed type annotations")
    void ignoresTypeAnnotations() {
        final MoteRunner.Outcome outcome = run("fn id(value: String): Bool { value }\nid(1)");

        assertTrue(outcome.succeeded(), outcome::rendered);
        assertEquals(1L, outcome.value());
    }

    @Test
    @DisplayName("call arguments evaluate left to right before an unknown callee fails")
    void evaluatesArgumentsBeforeCalleeLookup() {
        final MoteRunner.Outcome outcome = run("missing(print(1), print(2))");

        assertEquals("1\n2\n", outcome.output());
        assertEquals("MT0101", code(outcome));
    }

    @Test
    @DisplayName("MT0101 labels the unknown name")
    void reportsUnknownNameSpan() throws IOException {
        assertRuntimeFailure("unknown", "MT0101", 6, 11);
    }

    @Test
    @DisplayName("MT0102 labels the value with the wrong type")
    void reportsTypeMismatchSpan() throws IOException {
        assertRuntimeFailure("types", "MT0102", 12, 16);
    }

    @Test
    @DisplayName("MT0103 labels the zero divisor and renders its confirmed golden text")
    void reportsDivisionByZeroSpan() throws IOException {
        final MoteRunner.Outcome outcome = runtimeSample("div");

        assertDiagnostic(outcome, "MT0103", 36, 41);
        assertTrue(outcome.rendered().contains("error[MT0103]: division by zero"));
        assertTrue(outcome.rendered().contains("2 | print(\"ratio:\", 10 / scale);"));
    }

    @Test
    @DisplayName("MT0104 labels the complete call with the wrong argument count")
    void reportsArgumentCountSpan() throws IOException {
        assertRuntimeFailure("argc", "MT0104", 32, 43);
    }

    @Test
    @DisplayName("MT0105 labels the immutable assignment target")
    void reportsImmutableBindingSpan() throws IOException {
        assertRuntimeFailure("immutable", "MT0105", 15, 20);
    }

    @Test
    @DisplayName("the step limit becomes AN0650 with the configured limit")
    void reportsStepLimit() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxSteps(500L);
        final MoteRunner.Outcome outcome = MoteRunner.run(
                "steps.mote", "var n = 0;\nwhile true { n = n + 1; }", limits);

        assertEquals("AN0650", code(outcome));
        assertTrue(outcome.rendered().contains("step limit of 500"));
        assertNull(outcome.value());
    }

    @Test
    @DisplayName("the default call-depth limit becomes AN0651 without a host stack overflow")
    void reportsCallDepthLimit() {
        final MoteRunner.Outcome outcome = run("fn down(n: Int): Int { down(n + 1) }\ndown(0)");

        assertEquals("AN0651", code(outcome));
        assertTrue(outcome.rendered().contains("call depth limit of 10000"));
    }

    @Test
    @DisplayName("the output limit becomes AN0655 after preserving prior output")
    void reportsOutputLimit() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(8L);
        final MoteRunner.Outcome outcome = MoteRunner.run(
                "output.mote", "while true { print(1); }", limits);

        assertEquals("AN0655", code(outcome));
        assertTrue(outcome.rendered().contains("output limit of 8 characters"));
        assertEquals("1\n1\n1\n1\n", outcome.output());
    }

    @Test
    @DisplayName("one over-limit print line is rejected before it reaches the output")
    void rejectsAnOverLimitSingleOutputLine() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxOutputChars(8L);
        final MoteRunner.Outcome outcome = MoteRunner.run(
                "output-line.mote", "print(\"12345678\")", limits);

        assertEquals("AN0655", code(outcome));
        assertTrue(outcome.rendered().contains("output limit of 8 characters"));
        assertEquals("", outcome.output());
    }

    @Test
    @DisplayName("one print line charges its allocated text before construction")
    void chargesSingleOutputLineAllocationBeforeConstruction() {
        final ExecutionLimits limits = ExecutionLimits.DEFAULTS.withMaxAllocationUnits(8L);
        final MoteRunner.Outcome outcome = MoteRunner.run(
                "output-allocation.mote", "print(\"12345678\")", limits);

        assertEquals("AN0653", code(outcome));
        assertTrue(outcome.rendered().contains("allocation limit of 8"));
        assertEquals("", outcome.output());
    }

    @Test
    @DisplayName("the command-line example uses the restrictive resource preset")
    void usesRestrictiveCommandLineLimits() {
        assertSame(ExecutionLimits.RESTRICTIVE, MoteRunner.LIMITS);
    }

    /**
     * Runs one source under the standard execution limits.
     */
    @NotNull
    private static MoteRunner.Outcome run(@NotNull final String text) {
        return MoteRunner.run("test.mote", text, ExecutionLimits.DEFAULTS);
    }

    /**
     * Loads and runs one committed runtime-error sample.
     */
    @NotNull
    private static MoteRunner.Outcome runtimeSample(@NotNull final String stem) throws IOException {
        final String text = Files.readString(CORPUS.resolve("err").resolve(stem + ".mote"), StandardCharsets.UTF_8);
        return MoteRunner.run(stem + ".mote", text, ExecutionLimits.DEFAULTS);
    }

    /**
     * Asserts the code and literal primary UTF-16 range of one committed runtime sample.
     */
    private static void assertRuntimeFailure(@NotNull final String stem, @NotNull final String expectedCode,
                                             final int start, final int end) throws IOException {
        assertDiagnostic(runtimeSample(stem), expectedCode, start, end);
    }

    /**
     * Asserts one outcome's sole diagnostic code and primary UTF-16 range.
     */
    private static void assertDiagnostic(@NotNull final MoteRunner.Outcome outcome,
                                         @NotNull final String expectedCode, final int start, final int end) {
        assertFalse(outcome.succeeded());
        assertEquals(1, outcome.diagnostics().all().size());
        final Diagnostic diagnostic = outcome.diagnostics().all().getFirst();
        assertEquals(expectedCode, Objects.requireNonNull(diagnostic.code()).id());
        final Span span = Objects.requireNonNull(diagnostic.anchorSpan());
        assertEquals(start, span.start());
        assertEquals(end, span.end());
    }

    /**
     * Returns the sole diagnostic code of one failed outcome.
     */
    @NotNull
    private static String code(@NotNull final MoteRunner.Outcome outcome) {
        assertFalse(outcome.succeeded());
        assertEquals(1, outcome.diagnostics().all().size());
        return Objects.requireNonNull(outcome.diagnostics().all().getFirst().code()).id();
    }
}
