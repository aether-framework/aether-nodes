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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.runtime.AbortKind;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies compilation, lazy execution, capabilities, limits and wire conversion for computed scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfScriptsTest {

    /**
     * Default finite limits without a machine-time deadline.
     */
    @NotNull
    private static final ExecutionLimits LIMITS = ExecutionLimits.RESTRICTIVE.withDeadline(null);

    @Test
    @DisplayName("arithmetic follows precedence and comparison rules in definition order")
    void evaluatesArithmeticWithPrecedence() {
        final Outcome outcome = evaluate("""
                let a = 1 + 2 * 3
                let b = (1 + 2) * 3
                let c = -a - -b
                let d = 2 * 3 == 6
                let e = 1 < 2
                """);

        assertEquals(
                Map.of("a", 7L, "b", 9L, "c", 2L, "d", true, "e", true),
                outcome.values());
        assertIterableEquals(List.of("a", "b", "c", "d", "e"), outcome.values().keySet());
        assertEquals("", outcome.rendered());
    }

    @Test
    @DisplayName("lazy values resolve forward references and retain definition order")
    void resolvesForwardReferencesLazily() {
        final Outcome outcome = evaluate("let a = b + 1\nlet b = 41\n");

        assertIterableEquals(List.of("a", "b"), outcome.values().keySet());
        assertEquals(Map.of("a", 42L, "b", 41L), outcome.values());
    }

    @Test
    @DisplayName("recursive and mutually recursive functions resolve through the global environment")
    void evaluatesRecursiveAndMutuallyRecursiveFunctions() {
        final Outcome outcome = evaluate("""
                let even(n) = if n == 0 then 0 == 0 else odd(n - 1)
                let odd(n) = if n == 0 then 0 == 1 else even(n - 1)
                let fact(n) = if n < 2 then 1 else n * fact(n - 1)
                let e = even(10)
                let f = fact(10)
                """);

        assertEquals(Map.of("e", true, "f", 3_628_800L), outcome.values());
        assertEquals("", outcome.rendered());
    }

    @Test
    @DisplayName("a parameter shadows a global definition")
    void parameterShadowsGlobal() {
        final Outcome outcome = evaluate("let x = 1\nlet id(x) = x\nlet y = id(7)\n");

        assertEquals(Map.of("x", 1L, "y", 7L), outcome.values());
    }

    @Test
    @DisplayName("a guest error in an unused function is harmless")
    void unusedFunctionWithGuestErrorIsHarmless() {
        final Outcome outcome = evaluate("let bad(n) = n + server.host\nlet ok = 1\n");

        assertEquals(Map.of("ok", 1L), outcome.values());
        assertEquals("", outcome.rendered());
    }

    @Test
    @DisplayName("integer string and boolean bindings participate in expressions")
    void readsBindings() {
        final Outcome outcome = evaluate("""
                let port = server.port + 1
                let host = server.host
                let secure = server.port == 443
                let label = if debug then 1 else 2
                """);

        assertEquals(
                Map.of("port", 8081L, "host", "example.org", "secure", false, "label", 2L),
                outcome.values());
    }

    @Test
    @DisplayName("integer arithmetic wraps and repeated prefix negation is deterministic")
    void wrapsIntegerOverflow() {
        final Outcome outcome = evaluate("""
                let minimum = 9223372036854775807 + 1
                let five = --5
                """);

        assertEquals(Map.of("minimum", Long.MIN_VALUE, "five", 5L), outcome.values());
    }

    @Test
    @DisplayName("direct and indirect lazy cycles report AN0658 on every program execution")
    void reportsThunkCycle() {
        final ConfScripts.Program direct = Objects.requireNonNull(compile("let a = a\n").program());
        final ConfScripts.Program indirect = Objects.requireNonNull(compile("let a = b\nlet b = a\n").program());
        final EvaluationResult<Map<String, Object>> directResult = ConfScripts.run(
                direct, LIMITS, outputCapabilities(new StringBuilder()), Cancellation.NONE);
        final EvaluationResult<Map<String, Object>> firstIndirect = ConfScripts.run(
                indirect, LIMITS, outputCapabilities(new StringBuilder()), Cancellation.NONE);
        final EvaluationResult<Map<String, Object>> secondIndirect = ConfScripts.run(
                indirect, LIMITS, outputCapabilities(new StringBuilder()), Cancellation.NONE);

        assertAll(
                () -> assertEquals(AbortKind.CYCLE,
                        assertInstanceOf(EvaluationResult.Aborted.class, directResult).abort().kind()),
                () -> assertEquals(AbortKind.CYCLE,
                        assertInstanceOf(EvaluationResult.Aborted.class, firstIndirect).abort().kind()),
                () -> assertEquals(AbortKind.CYCLE,
                        assertInstanceOf(EvaluationResult.Aborted.class, secondIndirect).abort().kind()),
                () -> assertEquals("AN0658", Objects.requireNonNull(directResult.toDiagnostic().code()).id()),
                () -> assertEquals("AN0658", Objects.requireNonNull(firstIndirect.toDiagnostic().code()).id()),
                () -> assertEquals("AN0658", Objects.requireNonNull(secondIndirect.toDiagnostic().code()).id()));
    }

    @Test
    @DisplayName("runaway recursion stops at the configured call depth")
    void stopsRunawayRecursionAtCallDepth() {
        final Outcome outcome = evaluate(
                "let f(n) = f(n + 1)\nlet x = f(0)\n",
                bindings(),
                LIMITS.withMaxCallDepth(50),
                outputCapabilities(new StringBuilder()));

        final EvaluationResult.Aborted<?> aborted =
                assertInstanceOf(EvaluationResult.Aborted.class, outcome.result());
        assertEquals(AbortKind.CALL_DEPTH, aborted.abort().kind());
        assertEquals(List.of("AN0651"), codes(outcome.diagnostics()));
    }

    @Test
    @DisplayName("exponential recursion stops at the configured step limit")
    void stopsAtStepLimit() {
        final Outcome outcome = evaluate(
                "let fib(n) = if n < 2 then n else fib(n - 1) + fib(n - 2)\nlet x = fib(40)\n",
                bindings(),
                LIMITS.withMaxSteps(10_000),
                outputCapabilities(new StringBuilder()));

        final EvaluationResult.Aborted<?> aborted =
                assertInstanceOf(EvaluationResult.Aborted.class, outcome.result());
        assertEquals(AbortKind.STEPS, aborted.abort().kind());
        assertEquals(List.of("AN0650"), codes(outcome.diagnostics()));
    }

    @Test
    @DisplayName("operator and conditional type errors retain the offending operand span")
    void reportsGuestTypeErrors() {
        final Outcome operator = evaluate("let x = 1 + server.host\n");
        final Outcome condition = evaluate("let x = if 1 then 2 else 3\n");
        final Outcome prefixCondition = evaluate("let x = if -1 then 2 else 3\n");
        final Outcome compoundPrefixCondition = evaluate("let x = if -1 + 2 then 2 else 3\n");
        final Outcome subtract = evaluate("let x = 1 - server.host\n");
        final Outcome multiply = evaluate("let x = 1 * server.host\n");
        final Outcome less = evaluate("let x = 1 < server.host\n");
        final Outcome prefix = evaluate("let x = -server.host\n");
        final EvaluationResult.Failed<?> operatorFailure =
                assertInstanceOf(EvaluationResult.Failed.class, operator.result());
        final Diagnostic operatorDiagnostic = operator.diagnostics().all().getFirst();
        final Diagnostic conditionDiagnostic = condition.diagnostics().all().getFirst();
        final Diagnostic prefixConditionDiagnostic = prefixCondition.diagnostics().all().getFirst();
        final Diagnostic compoundPrefixConditionDiagnostic = compoundPrefixCondition.diagnostics().all().getFirst();

        assertAll(
                () -> assertTrue(ConfScripts.isGuestError(operatorFailure.failure())),
                () -> assertFalse(ConfScripts.isGuestError(new IllegalStateException("unexpected"))),
                () -> assertEquals("`+` expects integers, found string",
                        operatorDiagnostic.message().toPlainString()),
                () -> assertEquals("server.host", operator.sources().text(operatorDiagnostic.anchorSpan())),
                () -> assertEquals("condition must be a boolean, found integer",
                        conditionDiagnostic.message().toPlainString()),
                () -> assertEquals("1", condition.sources().text(conditionDiagnostic.anchorSpan())),
                () -> assertEquals("-1", prefixCondition.sources().text(prefixConditionDiagnostic.anchorSpan())),
                () -> assertEquals("-1 + 2",
                        compoundPrefixCondition.sources().text(compoundPrefixConditionDiagnostic.anchorSpan())),
                () -> assertEquals("`-` expects integers, found string",
                        subtract.diagnostics().all().getFirst().message().toPlainString()),
                () -> assertEquals("`*` expects integers, found string",
                        multiply.diagnostics().all().getFirst().message().toPlainString()),
                () -> assertEquals("`<` expects integers, found string",
                        less.diagnostics().all().getFirst().message().toPlainString()),
                () -> assertEquals("`-` expects integers, found string",
                        prefix.diagnostics().all().getFirst().message().toPlainString()));
    }

    @Test
    @DisplayName("print writes through the output capability and returns its argument")
    void printUsesTheOutputCapability() {
        final StringBuilder output = new StringBuilder();
        final Outcome outcome = evaluate(
                "let x = print(2) + 1\n", bindings(), LIMITS, outputCapabilities(output));

        assertEquals(Map.of("x", 3L), outcome.values());
        assertEquals("2\n", output.toString());
    }

    @Test
    @DisplayName("print without its capability reports AN0659 at the call")
    void printWithoutCapabilityIsDenied() {
        final Outcome outcome = evaluate(
                "let x = print(2)\n", bindings(), LIMITS, CapabilitySet.none());

        assertEquals(List.of("AN0659"), codes(outcome.diagnostics()));
        assertEquals("print(2)", outcome.sources().text(outcome.diagnostics().all().getFirst().anchorSpan()));
    }

    @Test
    @DisplayName("the output limit stops print before delivery")
    void outputLimitStopsPrint() {
        final StringBuilder output = new StringBuilder();
        final Outcome outcome = evaluate(
                "let x = print(2)\n",
                bindings(),
                LIMITS.withMaxOutputChars(1),
                outputCapabilities(output));

        assertEquals(List.of("AN0655"), codes(outcome.diagnostics()));
        assertEquals("", output.toString());
    }

    @Test
    @DisplayName("seeded random values are reproducible and stay below their bound")
    void randomIsSeededAndBounded() {
        final Outcome first = evaluate(
                "let r = random(6)\n", bindings(), LIMITS, randomCapabilities(7L));
        final Outcome second = evaluate(
                "let r = random(6)\n", bindings(), LIMITS, randomCapabilities(7L));
        final long value = (Long) first.values().get("r");

        assertTrue(value >= 0 && value < 6);
        assertEquals(first.values(), second.values());
        final Outcome invalid = evaluate(
                "let r = random(0)\n", bindings(), LIMITS, randomCapabilities(7L));
        final Outcome nonInteger = evaluate(
                "let r = random(server.host)\n", bindings(), LIMITS, randomCapabilities(7L));
        final Outcome tooLarge = evaluate(
                "let r = random(2147483648)\n", bindings(), LIMITS, randomCapabilities(7L));

        assertAll(
                () -> assertEquals("random expects a bound from 1 to 2147483647, found 0",
                        invalid.diagnostics().all().getFirst().message().toPlainString()),
                () -> assertEquals("0", invalid.sources().text(invalid.diagnostics().all().getFirst().anchorSpan())),
                () -> assertEquals("random expects an integer, found string",
                        nonInteger.diagnostics().all().getFirst().message().toPlainString()),
                () -> assertEquals("server.host",
                        nonInteger.sources().text(nonInteger.diagnostics().all().getFirst().anchorSpan())),
                () -> assertEquals("2147483648",
                        tooLarge.sources().text(tooLarge.diagnostics().all().getFirst().anchorSpan())));
    }

    @Test
    @DisplayName("every semantic name and arity mistake reports its specified message and span")
    void reportsSemanticErrors() {
        final List<SemanticCase> cases = List.of(
                new SemanticCase(
                        "let x = 1\nlet x = 2\n",
                        "duplicate definition of `x`", "x"),
                new SemanticCase(
                        "let server.port = 1\n",
                        "`server.port` is bound by the configuration", "server.port"),
                new SemanticCase(
                        "let print = 1\n",
                        "`print` is a built-in function", "print"),
                new SemanticCase(
                        "let random(a) = a\n",
                        "`random` is a built-in function", "random"),
                new SemanticCase(
                        "let f(p, p) = p\n",
                        "duplicate parameter `p`", "p"),
                new SemanticCase(
                        "let x = missing\n",
                        "unknown name `missing`", "missing"),
                new SemanticCase(
                        "let x = missing()\n",
                        "unknown function `missing`", "missing"),
                new SemanticCase(
                        "let x = 1\nlet y = x()\n",
                        "`x` is not a function", "x"),
                new SemanticCase(
                        "let f(g) = g(1)\n",
                        "`g` is not a function", "g"),
                new SemanticCase(
                        "let x = server.port()\n",
                        "`server.port` is not a function", "server.port"),
                new SemanticCase(
                        "let f(a, b) = a\nlet x = f\n",
                        "`f` is a function and needs 2 arguments", "f"),
                new SemanticCase(
                        "let x = print\n",
                        "`print` is a function and needs 1 arguments", "print"),
                new SemanticCase(
                        "let f(a, b) = a\nlet x = f(1, 2, 3)\n",
                        "function `f` takes 2 arguments, found 3", "f(1, 2, 3)"),
                new SemanticCase(
                        "let x = print(1, 2)\n",
                        "function `print` takes 1 arguments, found 2", "print(1, 2)"));

        for (final SemanticCase testCase : cases) {
            final Compiled compiled = compile(testCase.text());
            assertNull(compiled.program(), testCase.message());
            assertEquals(1, compiled.diagnostics().size(), testCase.message());
            final Diagnostic diagnostic = compiled.diagnostics().all().getFirst();
            assertEquals(testCase.message(), diagnostic.message().toPlainString());
            assertEquals(testCase.spanText(), compiled.sources().text(diagnostic.anchorSpan()));
        }
    }

    @Test
    @DisplayName("malformed definitions recover at the following let without throwing")
    void recoversFromSyntaxErrors() {
        final List<String> texts = List.of(
                "let",
                "let x",
                "let x =",
                "let f( = 1",
                "let f(a,) = 1",
                "x = 1",
                "let x = (1",
                "let x = 1 2");
        for (final String text : texts) {
            final Compiled compiled = compile(text);
            assertNull(compiled.program(), text);
            assertTrue(compiled.diagnostics().hasErrors(), text);
            assertTrue(codes(compiled.diagnostics()).stream()
                    .allMatch(code -> "AN0200".equals(code) || "AN0201".equals(code)), text);
        }
        final Compiled continued = compile("let x = \nlet y = 2\n");
        assertNull(continued.program());
        assertEquals(1, continued.diagnostics().size());
    }

    @Test
    @DisplayName("lexer edge cases and over-large literals prevent compilation")
    void lexerAndLiteralErrorsPreventCompilation() {
        final Compiled decimal = compile("let x = 1.5\n");
        final Compiled separatedName = compile("let x = server .port\n");
        final Compiled overLarge = compile("let x = 9223372036854775808\n");

        assertAll(
                () -> assertNull(decimal.program()),
                () -> assertTrue(codes(decimal.diagnostics()).contains("AN0100")),
                () -> assertNull(separatedName.program()),
                () -> assertTrue(codes(separatedName.diagnostics()).contains("AN0100")),
                () -> assertNull(overLarge.program()),
                () -> assertTrue(overLarge.diagnostics().hasErrors()));
    }

    @Test
    @DisplayName("empty and comment-only scripts complete with no values")
    void compilesEmptyAndCommentOnlyScripts() {
        final Outcome empty = evaluate("");
        final Outcome commentOnly = evaluate("# only a comment\n");

        assertAll(
                () -> assertInstanceOf(EvaluationResult.Completed.class, empty.result()),
                () -> assertTrue(empty.values().isEmpty()),
                () -> assertTrue(empty.diagnostics().isEmpty()),
                () -> assertInstanceOf(EvaluationResult.Completed.class, commentOnly.result()),
                () -> assertTrue(commentOnly.values().isEmpty()),
                () -> assertTrue(commentOnly.diagnostics().isEmpty()));
    }

    @Test
    @DisplayName("each expression nesting consumes two parser levels before the deep-input bound")
    void rejectsDeepNestingWithoutOverflow() {
        final Compiled accepted = compile("let x = " + "(".repeat(200) + "1" + ")".repeat(200));
        final Compiled atLimit = compile("let x = " + "(".repeat(255) + "1" + ")".repeat(255));
        final Compiled overLimit = compile("let x = " + "(".repeat(256) + "1" + ")".repeat(256));
        final Compiled farBeyondLimit = compile("let x = " + "(".repeat(513) + "1" + ")".repeat(513));

        assertAll(
                () -> assertNotNull(accepted.program()),
                () -> assertTrue(accepted.diagnostics().isEmpty()),
                () -> assertNotNull(atLimit.program()),
                () -> assertTrue(atLimit.diagnostics().isEmpty()),
                () -> assertNull(overLimit.program()),
                () -> assertTrue(codes(overLimit.diagnostics()).contains("AN0202")),
                () -> assertNull(farBeyondLimit.program()),
                () -> assertTrue(codes(farBeyondLimit.diagnostics()).contains("AN0202")));
    }

    @Test
    @DisplayName("the script length limit accepts exactly 65536 characters and rejects one more")
    void enforcesScriptSizeAtTheLimit() {
        final Compiled accepted = compile("#" + "x".repeat(65_535));
        final Compiled rejected = compile("#" + "x".repeat(65_536));

        assertNotNull(accepted.program());
        assertNull(rejected.program());
        assertEquals("script is longer than 65536 characters",
                rejected.diagnostics().all().getFirst().message().toPlainString());
        assertEquals(0, rejected.diagnostics().all().getFirst().anchorSpan().start());
    }

    @Test
    @DisplayName("keywords are reserved while longer identifier spellings remain names")
    void keywordsAreReserved() {
        final Compiled reserved = compile("let if = 1\n");
        final Outcome names = evaluate("let iff = 1\nlet lets = iff + 1\n");

        assertNull(reserved.program());
        assertEquals(Map.of("iff", 1L, "lets", 2L), names.values());
    }

    @Test
    @DisplayName("one program executes repeatedly and concurrently with independent thunks")
    void programIsReusableAndThreadSafe() throws InterruptedException {
        final ConfScripts.Program program = Objects.requireNonNull(compile("let x = 1 + 2\n").program());
        final List<AtomicReference<Map<String, Object>>> results = new ArrayList<>();
        final List<Thread> threads = new ArrayList<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int index = 0; index < 4; index++) {
            final AtomicReference<Map<String, Object>> result = new AtomicReference<>();
            results.add(result);
            threads.add(Thread.ofPlatform().unstarted(() -> {
                try {
                    final EvaluationResult<Map<String, Object>> evaluated = ConfScripts.run(
                            program, LIMITS, outputCapabilities(new StringBuilder()), Cancellation.NONE);
                    if (!(evaluated instanceof final EvaluationResult.Completed<Map<String, Object>> completed)) {
                        throw new AssertionError("script did not complete: " + evaluated);
                    }
                    result.set(completed.value());
                } catch (final Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                }
            }));
        }
        for (final Thread thread : threads) {
            thread.start();
        }
        for (final Thread thread : threads) {
            thread.join(10_000L);
            assertFalse(thread.isAlive(), "script evaluation thread did not finish");
        }
        assertNull(failure.get());
        for (final AtomicReference<Map<String, Object>> result : results) {
            assertEquals(Map.of("x", 3L), result.get());
        }
    }

    @Test
    @DisplayName("cancelled tokens stop compilation and evaluation")
    void cancelledTokenStopsCompileAndRun() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
            final SourceUnit unit = add(sources, "let x = 1\n");
            final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
            assertThrows(CancelledException.class, () -> ConfScripts.compile(
                    unit, bindings(), diagnostics, source.token()));
        }
        final StringBuilder longScript = new StringBuilder();
        for (int index = 0; index < 2_000; index++) {
            longScript.append("let x").append(index).append(" = ").append(index).append('\n');
        }
        final ConfScripts.Program program = Objects.requireNonNull(compile(longScript.toString()).program());
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final EvaluationResult<Map<String, Object>> result = ConfScripts.run(
                    program, LIMITS, outputCapabilities(new StringBuilder()), source.token());
            assertEquals(AbortKind.CANCELLED,
                    assertInstanceOf(EvaluationResult.Aborted.class, result).abort().kind());
        }
    }

    @Test
    @DisplayName("wire conversion preserves scalar values and order and rejects every other JSON shape")
    void convertsWireValues() {
        final LinkedHashMap<String, Object> values = new LinkedHashMap<>();
        values.put("a", 1L);
        values.put("b", "x");
        values.put("c", true);
        final JsonObject json = ConfScripts.toJson(values);

        assertIterableEquals(List.of("a", "b", "c"), ConfScripts.bindings(json).keySet());
        assertEquals(values, ConfScripts.bindings(json));
        assertThrows(IllegalArgumentException.class, () -> ConfScripts.bindings(
                JsonObject.builder().put("fraction", JsonNumber.parse("1.5")).build()));
        assertThrows(IllegalArgumentException.class, () -> ConfScripts.bindings(
                JsonObject.builder().put("nothing", JsonNull.INSTANCE).build()));
        assertThrows(IllegalArgumentException.class, () -> ConfScripts.bindings(
                JsonObject.builder().put("array", JsonArray.empty()).build()));
        assertThrows(IllegalArgumentException.class, () -> ConfScripts.bindings(
                JsonObject.builder().put("object", JsonObject.empty()).build()));
        assertThrows(IllegalArgumentException.class, () ->
                ConfScripts.toJson(Map.of("bad", Double.valueOf(1.0))));
    }

    @Test
    @DisplayName("host bindings cannot shadow built-in function names")
    void rejectsBuiltInBindingNames() {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = add(sources, "let x = 1\n");
        final Diagnostics printDiagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final Diagnostics randomDiagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final IllegalArgumentException print = assertThrows(
                IllegalArgumentException.class,
                () -> ConfScripts.compile(unit, Map.of("print", 1L), printDiagnostics, Cancellation.NONE));
        final IllegalArgumentException random = assertThrows(
                IllegalArgumentException.class,
                () -> ConfScripts.compile(unit, Map.of("random", 1L), randomDiagnostics, Cancellation.NONE));

        assertAll(
                () -> assertEquals("binding print must not shadow a built-in function", print.getMessage()),
                () -> assertEquals("binding random must not shadow a built-in function", random.getMessage()));
    }

    @Test
    @DisplayName("compilation ignores earlier diagnostics but requires an open collector")
    void compilationUsesItsOwnErrorCountAndRequiresOpenDiagnostics() {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = add(sources, "let x = 1\n");
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        diagnostics.emit(Diagnostic.error(unit.span(0, 0), "earlier error"));

        final ConfScripts.Program program = ConfScripts.compile(unit, bindings(), diagnostics, Cancellation.NONE);
        final EvaluationResult<Map<String, Object>> result = ConfScripts.run(
                Objects.requireNonNull(program), LIMITS, outputCapabilities(new StringBuilder()), Cancellation.NONE);
        final Diagnostics finished = ConfScripts.LANGUAGE.newDiagnostics();
        assertTrue(finished.finish().isEmpty());

        assertAll(
                () -> assertNotNull(program),
                () -> assertTrue(diagnostics.hasErrors()),
                () -> assertThrows(IllegalStateException.class,
                        () -> ConfScripts.compile(unit, bindings(), finished, Cancellation.NONE)),
                () -> assertThrows(IllegalStateException.class, () -> ConfScripts.report(result, finished)));
    }

    @Test
    @DisplayName("public entry points reject null and compile rejects unsupported bindings")
    @SuppressWarnings({"DataFlowIssue", "NullableProblems"})
    void rejectsNullsAndIllegalBindings() {
        final Compiled compiled = compile("let x = 1\n");
        final ConfScripts.Program program = Objects.requireNonNull(compiled.program());
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = add(sources, "let x = 1\n");

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.compile(null, Map.of(), diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.compile(unit, null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.compile(unit, Map.of(), null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.compile(unit, Map.of(), diagnostics, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.run(null, LIMITS, CapabilitySet.none(), Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.run(program, null, CapabilitySet.none(), Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.run(program, LIMITS, null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.run(program, LIMITS, CapabilitySet.none(), null)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.report(null, diagnostics)),
                () -> assertThrows(NullPointerException.class,
                        () -> ConfScripts.report(ConfScripts.run(
                                program, LIMITS, CapabilitySet.none(), Cancellation.NONE), null)),
                () -> assertThrows(NullPointerException.class, () -> ConfScripts.bindings(null)),
                () -> assertThrows(NullPointerException.class, () -> ConfScripts.toJson(null)),
                () -> assertThrows(NullPointerException.class, () -> ConfScripts.format(null)),
                () -> assertThrows(NullPointerException.class, () -> program.execute(null)),
                () -> assertThrows(IllegalArgumentException.class, () ->
                        ConfScripts.compile(unit, Map.of("bad", Double.valueOf(1.0)), diagnostics, Cancellation.NONE)),
                () -> assertThrows(IllegalArgumentException.class, () ->
                        ConfScripts.compile(unit, Map.of("", 1L), diagnostics, Cancellation.NONE)));
    }

    /**
     * Compiles and evaluates with ordinary bindings, limits and discarded output.
     *
     * @param text complete script text
     * @return finished fixture outcome
     */
    @NotNull
    private static Outcome evaluate(@NotNull final String text) {
        return evaluate(text, bindings(), LIMITS, outputCapabilities(new StringBuilder()));
    }

    /**
     * Compiles, evaluates and reports one script with explicit host settings.
     *
     * @param text complete script text
     * @param bindings host bindings
     * @param limits execution limits
     * @param capabilities granted capabilities
     * @return finished fixture outcome
     */
    @NotNull
    private static Outcome evaluate(@NotNull final String text,
                                    @NotNull final Map<String, Object> bindings,
                                    @NotNull final ExecutionLimits limits,
                                    @NotNull final CapabilitySet capabilities) {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = add(sources, text);
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final ConfScripts.Program program = ConfScripts.compile(
                unit, bindings, diagnostics, Cancellation.NONE);
        if (program == null) {
            final DiagnosticList finished = diagnostics.finish();
            return new Outcome(sources, null, finished, ConfScripts.LANGUAGE.render(finished, sources));
        }
        final EvaluationResult<Map<String, Object>> result = ConfScripts.run(
                program, limits, capabilities, Cancellation.NONE);
        ConfScripts.report(result, diagnostics);
        final DiagnosticList finished = diagnostics.finish();
        return new Outcome(sources, result, finished, ConfScripts.LANGUAGE.render(finished, sources));
    }

    /**
     * Compiles one script and finishes its diagnostics without evaluating it.
     *
     * @param text complete script text
     * @return source lineage, optional program and diagnostics
     */
    @NotNull
    private static Compiled compile(@NotNull final String text) {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = add(sources, text);
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final ConfScripts.Program program = ConfScripts.compile(
                unit, bindings(), diagnostics, Cancellation.NONE);
        return new Compiled(sources, program, diagnostics.finish());
    }

    /**
     * Registers one in-memory script root in a source map.
     *
     * @param sources target source map
     * @param text complete source text
     * @return registered source unit
     */
    @NotNull
    private static SourceUnit add(@NotNull final SourceMap sources, @NotNull final String text) {
        return sources.addRoot(
                SourceText.of("test.script", text), ResourceId.parse("mem:/test.script"));
    }

    /**
     * Returns ordinary configuration bindings in stable order.
     *
     * @return immutable scalar bindings
     */
    @NotNull
    private static Map<String, Object> bindings() {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("server.host", "example.org");
        result.put("server.port", 8080L);
        result.put("debug", false);
        return Map.copyOf(result);
    }

    /**
     * Grants output to one caller-owned appendable.
     *
     * @param output output destination
     * @return immutable capability set
     */
    @NotNull
    private static CapabilitySet outputCapabilities(@NotNull final Appendable output) {
        return CapabilitySet.builder().grant(GuestOutput.class, GuestOutput.to(output)).build();
    }

    /**
     * Grants a fresh seeded random generator and discarded output.
     *
     * @param seed deterministic generator seed
     * @return immutable capability set
     */
    @NotNull
    private static CapabilitySet randomCapabilities(final long seed) {
        return CapabilitySet.builder()
                .grant(GuestOutput.class, GuestOutput.discarding())
                .grant(GuestRandom.class, GuestRandom.seeded(seed))
                .build();
    }

    /**
     * Extracts non-null diagnostic code ids and an empty string for code-less errors.
     *
     * @param diagnostics finished diagnostics
     * @return ids in diagnostic order
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        final List<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics.all()) {
            result.add(diagnostic.code() == null ? "" : diagnostic.code().id());
        }
        return List.copyOf(result);
    }

    /**
     * Retains source, evaluator and rendered diagnostic observations.
     *
     * @param sources source lineage
     * @param result evaluator result, or {@code null} when compilation failed
     * @param diagnostics finished diagnostics
     * @param rendered human diagnostic text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Outcome(@NotNull SourceMap sources,
                           @Nullable EvaluationResult<Map<String, Object>> result,
                           @NotNull DiagnosticList diagnostics,
                           @NotNull String rendered) {

        /**
         * Returns completed values or an empty map for an unsuccessful result.
         *
         * @return immutable completed values
         */
        @NotNull
        private Map<String, Object> values() {
            if (this.result instanceof final EvaluationResult.Completed<Map<String, Object>> completed) {
                return completed.value();
            }
            return Map.of();
        }
    }

    /**
     * Retains a compilation and its finished diagnostics.
     *
     * @param sources source lineage
     * @param program compiled program, or {@code null}
     * @param diagnostics finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Compiled(@NotNull SourceMap sources,
                            @Nullable ConfScripts.Program program,
                            @NotNull DiagnosticList diagnostics) {
    }

    /**
     * Defines one literal semantic error expectation.
     *
     * @param text complete script
     * @param message exact diagnostic message
     * @param spanText exact anchored source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SemanticCase(@NotNull String text, @NotNull String message, @NotNull String spanText) {
    }
}
