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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the text kit's bounded boolean condition grammar and value-macro rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionEvaluatorsTest {

    /**
     * Maximum wait for the bounded unary-chain run on its explicitly small stack.
     */
    private static final long DEEP_THREAD_WAIT_SECONDS = 60L;

    /**
     * Maximum cleanup wait after interrupting a unary-chain run that did not finish.
     */
    private static final long DEEP_THREAD_CLEANUP_SECONDS = 60L;

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
            "true, true",
            "false, false",
            "1, true",
            "0, false",
            "!false, true",
            "not true, false",
            "true and false, false",
            "true && true, true",
            "false or true, true",
            "false || false, false",
            "true or false and false, true",
            "not true or true, true",
            "(true or false) and true, true"
    })
    @DisplayName("evaluates literals operators precedence and parentheses")
    void evaluatesBooleanGrammar(@NotNull final String condition, final boolean expected) {
        final TextFixtures.Run run = conditionRun("", condition);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo(expected ? "T\n" : ""),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "defined X",
            "defined(X)",
            "defined ( X )"
    })
    @DisplayName("defined accepts bare and parenthesized names")
    void evaluatesDefinedForms(@NotNull final String condition) {
        final TextFixtures.Run run = conditionRun("@define X true\n", condition);

        assertThat(run.result().text().asString()).isEqualTo("T\n");
    }

    @Test
    @DisplayName("value macros expand nested substitutions before boolean interpretation")
    void expandsValueMacros() {
        final TextFixtures.Run run = conditionRun("@define Y 1\n@define X ${Y}\n", "X");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("T\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("a predefined value macro without provenance uses its authoritative body")
    void evaluatesPredefinedValueMacro() {
        final Run run = run("@if X\nT\n@endif\n", TextMacroTable.of(List.of(TemplateTextMacro.of("X", "true"))));

        assertAll(
                () -> assertThat(run.result.text().asString()).isEqualTo("T\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics)).isEmpty());
    }

    @Test
    @DisplayName("short-circuiting parses but does not look up a skipped operand")
    void shortCircuitsMacroLookup() {
        final TextFixtures.Run run = conditionRun("", "defined U and U");
        final TextFixtures.Run malformed = conditionRun("", "false and 42");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(malformed.diagnostics())).containsExactly("AN0426"));
    }

    @Test
    @DisplayName("reports undefined parameterized procedural and invalid value macros")
    void rejectsNonValueMacros() {
        final TextFixtures.Run undefined = conditionRun("", "U");
        final TextFixtures.Run parameterized = conditionRun("@define F(x) true\n", "F");
        final TextFixtures.Run invalid = conditionRun("@define X maybe\n", "X");
        final ProceduralTextMacro procedural = ProceduralTextMacro.of(
                "P", (invocation, out) -> MacroResult.expanded());
        final Run proceduralRun = run("@if P\nT\n@endif\n", TextMacroTable.of(List.of(procedural)));

        assertAll(
                () -> assertThat(message(undefined.diagnostics())).isEqualTo("invalid condition: `U` is not defined"),
                () -> assertThat(message(parameterized.diagnostics()))
                        .isEqualTo("invalid condition: `F` is not a value macro"),
                () -> assertThat(message(proceduralRun.diagnostics))
                        .isEqualTo("invalid condition: `P` is not a value macro"),
                () -> assertThat(message(invalid.diagnostics()))
                        .isEqualTo("invalid condition: `X` expands to `maybe`, expected true, false, 0 or 1"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "42, 'invalid condition: expected true, false, 0 or 1, found `42`'",
            "'(true', 'invalid condition: expected `)`'",
            "#, 'invalid condition: unexpected `#`'",
            "'true and', 'invalid condition: unexpected end of condition'"
    })
    @DisplayName("reports the first syntax or literal error with exact detail")
    void reportsInvalidConditions(@NotNull final String condition, @NotNull final String expected) {
        final TextFixtures.Run run = conditionRun("", condition);

        assertThat(message(run.diagnostics())).isEqualTo(expected);
    }

    @Test
    @DisplayName("reports parentheses deeper than the fixed recursion cap")
    void capsParenthesisNesting() {
        final String condition = "(".repeat(65) + "true" + ")".repeat(65);
        final TextFixtures.Run run = conditionRun("", condition);

        assertThat(message(run.diagnostics()))
                .isEqualTo("invalid condition: parentheses nest deeper than 64");
    }

    @Test
    @DisplayName("an empty expanded condition reports the missing-condition diagnostic")
    void reportsConditionMadeEmptyByExpansion() {
        final TextFixtures.Run run = conditionRun("@define E\n", "${E}");

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0425"),
                () -> assertThat(message(run.diagnostics())).isEqualTo("`if` has no condition"));
    }

    @Test
    @DisplayName("diagnostics use exact source subspans until substitution changes the condition text")
    void anchorsDiagnosticsPrecisely() {
        final TextFixtures.Run exact = conditionRun("", "#");
        final TextFixtures.Run expanded = conditionRun("@define E #\n", "${E}");
        final Diagnostic exactDiagnostic = exact.diagnostics().snapshot().all().getFirst();
        final Diagnostic expandedDiagnostic = expanded.diagnostics().snapshot().all().getFirst();

        assertAll(
                () -> assertThat(exactDiagnostic.anchorSpan().length()).isEqualTo(1),
                () -> assertThat(expandedDiagnostic.anchorSpan().length()).isEqualTo(4));
    }

    @Test
    @DisplayName("changed no-provenance conditions anchor errors at the original argument")
    void anchorsChangedNoProvenanceConditionsAtArgument() {
        final String input = "@define E true #\n@if ${E}\nT\n@endif\n";
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .detail(ProvenanceDetail.NONE)
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();

        final TextFixtures.Run run = TextFixtures.run(processor, input, java.util.Map.of());
        final Diagnostic diagnostic = run.diagnostics().snapshot().all().getFirst();

        assertAll(
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0426"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(run.root().span(21, 25)));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("a long unary chain evaluates without consuming the Java stack")
    void evaluatesLongUnaryChainIteratively() throws InterruptedException {
        final String condition = "!".repeat(100_000) + "true";
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<String> output = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                output.set(conditionRun("", condition).result().text().asString());
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "deep", 256 * 1_024);
        thread.setDaemon(true);

        thread.start();
        thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_WAIT_SECONDS));
        if (thread.isAlive()) {
            thread.interrupt();
            thread.join(TimeUnit.SECONDS.toMillis(DEEP_THREAD_CLEANUP_SECONDS));
        }

        assertAll(
                () -> assertThat(thread.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(output.get()).isEqualTo("T\n"));
    }

    /**
     * Runs one condition with optional directive-defined setup and removed directive lines.
     *
     * @param setup definition lines before the condition
     * @param condition the condition text
     * @return the completed fixture run
     */
    @NotNull
    private static TextFixtures.Run conditionRun(@NotNull final String setup,
            @NotNull final String condition) {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        return TextFixtures.run(processor, setup + "@if " + condition + "\nT\n@endif\n", java.util.Map.of());
    }

    /**
     * Runs one condition script with predefined macros.
     *
     * @param text the script text
     * @param predefined the predefined macro table
     * @return the collector and result
     */
    @NotNull
    private static Run run(@NotNull final String text, @NotNull final TextMacroTable predefined) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", text), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        final TextPreprocessResult result = processor.run(PreprocessRequest.of(root, diagnostics), predefined);
        return new Run(diagnostics, result);
    }

    /**
     * Returns the first diagnostic's plain message.
     *
     * @param diagnostics the collector
     * @return the exact plain message
     */
    @NotNull
    private static String message(@NotNull final Diagnostics diagnostics) {
        return diagnostics.snapshot().all().getFirst().message().toPlainString();
    }

    /**
     * Holds a condition run with custom predefined macros.
     *
     * @param diagnostics the open collector
     * @param result the preprocessing result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull Diagnostics diagnostics, @NotNull TextPreprocessResult result) {
    }
}
