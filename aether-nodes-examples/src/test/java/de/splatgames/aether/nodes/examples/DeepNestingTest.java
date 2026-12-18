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

package de.splatgames.aether.nodes.examples;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.examples.calc.CalcTrees;
import de.splatgames.aether.nodes.examples.calc.Calculator;
import de.splatgames.aether.nodes.examples.conf.ConfCheck;
import de.splatgames.aether.nodes.examples.conf.ConfLanguage;
import de.splatgames.aether.nodes.examples.lines.LineConfigLanguage;
import de.splatgames.aether.nodes.examples.minic.MiniCFrontEnd;
import de.splatgames.aether.nodes.examples.mote.Mote;
import de.splatgames.aether.nodes.examples.signatures.HandlerSignatures;
import de.splatgames.aether.nodes.examples.signatures.MethodSig;
import de.splatgames.aether.nodes.examples.signatures.SigGrammar;
import de.splatgames.aether.nodes.examples.signatures.SigParser;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.lang.constant.MethodTypeDesc;
import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies every bundled example grammar at its nesting boundary in the interpreted one-mebibyte-stack fork.
 *
 * <p>The ordinary test fork skips the complete class. The dedicated Maven execution supplies {@code -Xint},
 * {@code -Xss1m} and the enabling system property before selecting the {@code deep-nesting} tag.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
@Timeout(60)
@DisplayName("example grammars at their nesting limits under -Xint -Xss1m")
final class DeepNestingTest {

    /**
     * Default nesting limit of the core parser.
     */
    private static final int PARSER_LIMIT = 512;

    /**
     * Configured nesting limit of every Mote tutorial checkpoint.
     */
    private static final int MOTE_LIMIT = 128;

    /**
     * Largest call or conditional depth under Mote's two-scopes-per-level rules.
     */
    private static final int MOTE_DOUBLE_SCOPE_LEVELS = MOTE_LIMIT / 2 - 1;

    /**
     * Configured nesting limit of the JVM-signature kit facade.
     */
    private static final int KIT_LIMIT = 128;

    /**
     * Default conditional nesting limit of the text preprocessor.
     */
    private static final int CONDITIONAL_LIMIT = 512;

    /**
     * Default include depth limit of the text preprocessor.
     */
    private static final int INCLUDE_LIMIT = 200;

    /**
     * Default expansion depth limit of the text preprocessor.
     */
    private static final int EXPANSION_LIMIT = 256;

    /**
     * Largest measured stack need: the hand-written signature parser needs up to 504 KiB at its limit.
     */
    private static final long MAXIMUM_MEASURED_STACK_BYTES = 504L * 1024L;

    /**
     * Stack size that preserves at least a measured one-and-a-half-times margin for every recursive grammar.
     */
    private static final long MARGIN_STACK_BYTES = 768L * 1024L;

    /**
     * Maximum wait for the dedicated platform thread.
     */
    private static final long MARGIN_THREAD_JOIN_MILLIS = 60_000L;

    /**
     * Timeout that leaves time to report and clean up a margin-thread liveness failure.
     */
    private static final int MARGIN_TEST_TIMEOUT_SECONDS = 120;

    /**
     * Skips the complete class unless the dedicated interpreted Maven execution enabled it.
     */
    @BeforeAll
    static void requireInterpretedFork() {
        assumeTrue(
                Boolean.getBoolean("aether.test.deepNesting"),
                "runs only in the forked -Xint -Xss1m execution: mvn -pl aether-nodes-examples -am package "
                        + "-DskipTests -Daether.deepNesting.skip=false");
    }

    @Test
    @DisplayName("the dedicated fork runs interpreted with one-mebibyte stacks")
    void forkRunsInterpretedWithOneMebibyteStacks() {
        final List<String> arguments = ManagementFactory.getRuntimeMXBean().getInputArguments();

        assertAll(
                () -> assertTrue(arguments.contains("-Xint"), () -> "missing -Xint in " + arguments),
                () -> assertTrue(arguments.contains("-Xss1m"), () -> "missing -Xss1m in " + arguments));
    }

    @Test
    @DisplayName("the exercised parser and preprocessor limits match their documented configurations")
    void limitsMatchDocumentedConfigurations() {
        final PreprocessLimits limits = PreprocessLimits.defaults();

        assertAll(
                () -> assertEquals(512, ParseOptions.DEFAULT_MAX_NESTING),
                () -> assertEquals(MOTE_LIMIT, Mote.LANGUAGE.parseOptions().maxNesting()),
                () -> assertEquals(
                        MOTE_LIMIT,
                        de.splatgames.aether.nodes.examples.mote.part2.Mote.LANGUAGE
                                .parseOptions().maxNesting()),
                () -> assertEquals(
                        MOTE_LIMIT,
                        de.splatgames.aether.nodes.examples.mote.part3.Mote.LANGUAGE
                                .parseOptions().maxNesting()),
                () -> assertEquals(512, limits.maxConditionalNesting()),
                () -> assertEquals(200, limits.maxIncludeDepth()),
                () -> assertEquals(256, limits.maxExpansionDepth()));
    }

    @Test
    @DisplayName("calc accepts 511 nested parentheses and reports AN0202 once at 512")
    void calculatorValues() {
        final LanguageResult<Long> atLimit = Calculator.evaluate(
                nested("(", PARSER_LIMIT - 1, "1", ")"));
        final LanguageResult<Long> overLimit = Calculator.evaluate(
                nested("(", PARSER_LIMIT, "1", ")"));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(1L, atLimit.value()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(0L, overLimit.value()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("record calc accepts 511 nested parentheses and reports AN0202 once at 512")
    void calculatorRecords() {
        final LanguageResult<?> atLimit = CalcTrees.parse(
                nested("(", PARSER_LIMIT - 1, "1", ")"));
        final LanguageResult<?> overLimit = CalcTrees.parse(
                nested("(", PARSER_LIMIT, "1", ")"));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("line interpolation accepts 511 nested parentheses and reports AN0202 once at 512")
    void lineConfiguration() {
        final String atText = "a = ${" + nested("(", PARSER_LIMIT - 1, "1", ")") + "}\nb = 2\n";
        final String overText = "a = ${" + nested("(", PARSER_LIMIT, "1", ")") + "}\nb = 2\n";
        final LanguageResult<SyntaxTree> atLimit = LineConfigLanguage.parse("deep.lines", atText);
        final LanguageResult<SyntaxTree> overLimit = LineConfigLanguage.parse("deep.lines", overText);

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("the hand-written signature parser accepts 512 generic groups and reports AN0202 once at 513")
    void handWrittenSignatures() {
        final ParseResult<MethodSig> atLimit = SigParser.tryParse(signature(PARSER_LIMIT));
        final ParseResult<MethodSig> overLimit = SigParser.tryParse(signature(PARSER_LIMIT + 1));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertTrue(atLimit.value() != null),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("the combinator signature grammar accepts 511 generic groups and reports AN0202 once at 512")
    void combinatorSignatures() {
        final ParseResult<MethodSig> atLimit = SigGrammar.tryParse(signature(PARSER_LIMIT - 1));
        final ParseResult<MethodSig> overLimit = SigGrammar.tryParse(signature(PARSER_LIMIT));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertTrue(atLimit.value() != null),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("the handler facade accepts 127 generic groups and reports AN0202 once at 128")
    void kitHandlerSignatures() throws IOException {
        final StringBuilder atErrors = new StringBuilder();
        final MethodTypeDesc atLimit = HandlerSignatures.parseHandler(handlerSignature(KIT_LIMIT - 1), atErrors);
        final StringBuilder overErrors = new StringBuilder();
        final MethodTypeDesc overLimit = HandlerSignatures.parseHandler(handlerSignature(KIT_LIMIT), overErrors);

        assertAll(
                () -> assertEquals("(Ljava/util/List;)V", Objects.requireNonNull(atLimit).descriptorString()),
                () -> assertEquals("", atErrors.toString()),
                () -> assertNull(overLimit),
                () -> assertEquals(
                        "<signature>:1:648: error[AN0202]: nesting too deep (limit 128)\n",
                        overErrors.toString()));
    }

    @Test
    @DisplayName("MiniC accepts 511 nested blocks and reports AN0202 once at 512")
    void miniCBlocks() {
        final String atLimit = "int main(){" + "{".repeat(PARSER_LIMIT - 1)
                + "}".repeat(PARSER_LIMIT - 1) + "}\n";
        final String overLimit = "int main(){" + "{".repeat(PARSER_LIMIT)
                + "}".repeat(PARSER_LIMIT) + "}\n";

        assertAll(
                () -> assertEquals(List.of(), miniC(atLimit)),
                () -> assertEquals(List.of("AN0202"), miniC(overLimit)));
    }

    @Test
    @DisplayName("MiniC accepts 511 nested expression parentheses and reports AN0202 once at 512")
    void miniCParentheses() {
        final String atLimit = "int v = " + nested("(", PARSER_LIMIT - 1, "1", ")") + ";\n";
        final String overLimit = "int v = " + nested("(", PARSER_LIMIT, "1", ")") + ";\n";

        assertAll(
                () -> assertEquals(List.of(), miniC(atLimit)),
                () -> assertEquals(List.of("AN0202"), miniC(overLimit)));
    }

    @Test
    @DisplayName("MiniC accepts 255 nested call arguments and reports AN0202 once at 256")
    void miniCCallArguments() {
        final String atLimit = miniCCalls(255);
        final String overLimit = miniCCalls(256);

        assertAll(
                () -> assertEquals(List.of(), miniC(atLimit)),
                () -> assertEquals(List.of("AN0202"), miniC(overLimit)));
    }

    @Test
    @DisplayName("MiniC shares the nesting limit between blocks and expression parentheses")
    void miniCBlocksAndParentheses() {
        final String atLimit = miniCMixed(255, 255);
        final String overLimit = miniCMixed(255, 256);

        assertAll(
                () -> assertEquals(List.of(), miniC(atLimit)),
                () -> assertEquals(List.of("AN0202"), miniC(overLimit)));
    }

    @Test
    @DisplayName("Mote accepts 127 nested blocks and reports AN0202 once at 128")
    void moteBlocks() {
        final LanguageResult<SyntaxTree> atLimit = Mote.parse(
                "deep.mote", moteBlocks(MOTE_LIMIT - 1));
        final LanguageResult<SyntaxTree> overLimit = Mote.parse(
                "deep.mote", moteBlocks(MOTE_LIMIT));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())),
                () -> assertTrue(overLimit.render().contains("nesting too deep (limit 128)")));
    }

    @Test
    @DisplayName("Mote accepts 127 nested parentheses and reports AN0202 once at 128")
    void moteParentheses() {
        final LanguageResult<SyntaxTree> atLimit = Mote.parse(
                "deep.mote", nested("(", MOTE_LIMIT - 1, "1", ")"));
        final LanguageResult<SyntaxTree> overLimit = Mote.parse(
                "deep.mote", nested("(", MOTE_LIMIT, "1", ")"));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("Mote accepts 63 nested calls and reports AN0202 once at 64")
    void moteCalls() {
        final LanguageResult<SyntaxTree> atLimit = Mote.parse(
                "deep.mote", moteCalls(MOTE_DOUBLE_SCOPE_LEVELS));
        final LanguageResult<SyntaxTree> overLimit = Mote.parse(
                "deep.mote", moteCalls(MOTE_DOUBLE_SCOPE_LEVELS + 1));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("Mote accepts 63 nested if expressions and reports AN0202 once at 64")
    void moteIfExpressions() {
        final LanguageResult<SyntaxTree> atLimit = Mote.parse(
                "deep.mote", moteIfs(MOTE_DOUBLE_SCOPE_LEVELS));
        final LanguageResult<SyntaxTree> overLimit = Mote.parse(
                "deep.mote", moteIfs(MOTE_DOUBLE_SCOPE_LEVELS + 1));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("Mote part two keeps the 127-parenthesis boundary")
    void motePartTwoParentheses() {
        final LanguageResult<SyntaxTree> atLimit =
                de.splatgames.aether.nodes.examples.mote.part2.Mote.parse(
                        "deep.mote", nested("(", MOTE_LIMIT - 1, "1", ")"));
        final LanguageResult<SyntaxTree> overLimit =
                de.splatgames.aether.nodes.examples.mote.part2.Mote.parse(
                        "deep.mote", nested("(", MOTE_LIMIT, "1", ")"));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("Mote part three keeps the 127-block boundary")
    void motePartThreeBlocks() {
        final LanguageResult<SyntaxTree> atLimit =
                de.splatgames.aether.nodes.examples.mote.part3.Mote.parse(
                        "deep.mote", moteBlocks(MOTE_LIMIT - 1));
        final LanguageResult<SyntaxTree> overLimit =
                de.splatgames.aether.nodes.examples.mote.part3.Mote.parse(
                        "deep.mote", moteBlocks(MOTE_LIMIT));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertEquals(List.of(), codes(atLimit.diagnostics())),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(List.of("AN0202"), codes(overLimit.diagnostics())));
    }

    @Test
    @DisplayName("the flat configuration grammar reports ordinary syntax errors without AN0202")
    void confGrammarIsFlat() {
        final String text = "[".repeat(1_024) + "\n[server]\nhost = a\n";
        final LanguageResult<SyntaxTree> result = ConfLanguage.LANGUAGE.parse("flat.conf", text);
        final List<String> actualCodes = codes(result.diagnostics());

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals(1_024, actualCodes.size()),
                () -> assertTrue(actualCodes.stream().allMatch("AN0200"::equals)),
                () -> assertTrue(actualCodes.stream().noneMatch("AN0202"::equals)));
    }

    @Test
    @DisplayName("configuration conditionals accept depth 512 and report AN0424 once at 513")
    void confConditionals() {
        final String prefix = "[server]\nhost = a\n@define X 1\n";
        final String atLimit = prefix + "@if defined(X)\n".repeat(CONDITIONAL_LIMIT)
                + "port = 81\n" + "@endif\n".repeat(CONDITIONAL_LIMIT);
        final String overLimit = prefix + "@if defined(X)\n".repeat(CONDITIONAL_LIMIT + 1)
                + "port = 81\n" + "@endif\n".repeat(CONDITIONAL_LIMIT + 1);

        assertAll(
                () -> assertEquals(List.of(), conf(atLimit, Map.of())),
                () -> assertEquals(List.of("AN0424"), conf(overLimit, Map.of())));
    }

    @Test
    @DisplayName("configuration includes accept depth 200 and report AN0403 once at 201")
    void confIncludes() {
        final String root = "[server]\nhost = a\n@include \"inc1.conf\"\n";

        assertAll(
                () -> assertEquals(List.of(), conf(root, includeFiles(INCLUDE_LIMIT))),
                () -> assertEquals(List.of("AN0403"), conf(root, includeFiles(INCLUDE_LIMIT + 1))));
    }

    @Test
    @DisplayName("configuration substitutions accept depth 256 and report AN0483 one level deeper")
    void confSubstitutions() {
        assertAll(
                () -> assertEquals(List.of(), conf(substitutionInput(EXPANSION_LIMIT - 1), Map.of())),
                () -> assertEquals(
                        List.of("AN0483"),
                        conf(substitutionInput(EXPANSION_LIMIT), Map.of())));
    }

    @Test
    @DisplayName("the margin-thread wait leaves time for liveness reporting")
    void marginThreadWaitLeavesTimeForLivenessReporting() throws NoSuchMethodException {
        final Timeout timeout = DeepNestingTest.class
                .getDeclaredMethod("limitsHoldOnMarginStack")
                .getAnnotation(Timeout.class);

        assertTrue(timeout != null, "the margin test must override the class timeout");
        if (timeout == null) {
            return;
        }
        assertAll(
                () -> assertTrue(
                        MARGIN_STACK_BYTES >= MAXIMUM_MEASURED_STACK_BYTES * 3L / 2L,
                        "the margin stack must be at least one-and-a-half times the measured need"),
                () -> assertTrue(
                        timeout.value() > MARGIN_THREAD_JOIN_MILLIS / 1_000L,
                        "the test timeout must exceed the margin-thread wait"));
    }

    @Test
    @Timeout(MARGIN_TEST_TIMEOUT_SECONDS)
    @DisplayName("every recursive example grammar keeps its nesting contract on a 768 KiB platform thread")
    void limitsHoldOnMarginStack() throws InterruptedException {
        final AtomicReference<List<String>> results = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform()
                .name("deep-nesting-margin")
                .daemon(true)
                .stackSize(MARGIN_STACK_BYTES)
                .unstarted(() -> {
                    try {
                        final LanguageResult<Long> calculator = Calculator.evaluate(
                                nested("(", PARSER_LIMIT - 1, "1", ")"));
                        final LanguageResult<?> records = CalcTrees.parse(
                                nested("(", PARSER_LIMIT - 1, "1", ")"));
                        final LanguageResult<SyntaxTree> lines = LineConfigLanguage.parse(
                                "deep.lines",
                                "a = ${" + nested("(", PARSER_LIMIT - 1, "1", ")") + "}\nb = 2\n");
                        final ParseResult<MethodSig> signature = SigParser.tryParse(signature(PARSER_LIMIT));
                        results.set(List.of(
                                "calc=" + calculator.status() + "/" + calculator.value() + "/"
                                        + codes(calculator.diagnostics()),
                                "calc-records=" + records.status() + "/" + codes(records.diagnostics()),
                                "lines=" + lines.status() + "/" + codes(lines.diagnostics()),
                                "signatures=" + signature.status() + "/" + codes(signature.diagnostics()),
                                "mote-blocks=" + syntax(Mote.parse(
                                        "deep.mote", moteBlocks(MOTE_LIMIT - 1))),
                                "mote-parentheses=" + syntax(Mote.parse(
                                        "deep.mote", nested("(", MOTE_LIMIT - 1, "1", ")"))),
                                "mote-calls=" + syntax(Mote.parse(
                                        "deep.mote", moteCalls(MOTE_DOUBLE_SCOPE_LEVELS))),
                                "mote-if=" + syntax(Mote.parse(
                                        "deep.mote", moteIfs(MOTE_DOUBLE_SCOPE_LEVELS))),
                                "mote-part2=" + syntax(
                                        de.splatgames.aether.nodes.examples.mote.part2.Mote.parse(
                                                "deep.mote", nested("(", MOTE_LIMIT - 1, "1", ")"))),
                                "mote-part3=" + syntax(
                                        de.splatgames.aether.nodes.examples.mote.part3.Mote.parse(
                                                "deep.mote", moteBlocks(MOTE_LIMIT - 1))),
                                "minic-blocks=" + miniC("int main(){" + "{".repeat(PARSER_LIMIT - 1)
                                        + "}".repeat(PARSER_LIMIT - 1) + "}\n"),
                                "minic-parentheses=" + miniC(
                                        "int v = " + nested("(", PARSER_LIMIT - 1, "1", ")") + ";\n"),
                                "minic-calls=" + miniC(miniCCalls(255)),
                                "minic-mixed=" + miniC(miniCMixed(255, 255))));
                    } catch (final Throwable throwable) {
                        failure.set(throwable);
                    }
                });

        thread.start();
        try {
            thread.join(MARGIN_THREAD_JOIN_MILLIS);
        } finally {
            if (thread.isAlive()) {
                thread.interrupt();
            }
        }

        assertAll(
                () -> assertFalse(thread.isAlive(), "deep-nesting margin thread did not finish within 60 seconds"),
                () -> assertNull(failure.get()),
                () -> assertEquals(
                        List.of(
                                "calc=COMPLETE/1/[]",
                                "calc-records=COMPLETE/[]",
                                "lines=COMPLETE/[]",
                                "signatures=COMPLETE/[]",
                                "mote-blocks=COMPLETE/[]",
                                "mote-parentheses=COMPLETE/[]",
                                "mote-calls=COMPLETE/[]",
                                "mote-if=COMPLETE/[]",
                                "mote-part2=COMPLETE/[]",
                                "mote-part3=COMPLETE/[]",
                                "minic-blocks=[]",
                                "minic-parentheses=[]",
                                "minic-calls=[]",
                                "minic-mixed=[]"),
                        results.get()));
    }

    /**
     * Summarizes one Mote checkpoint result without inspecting its tree.
     *
     * @param result completed facade result
     * @return stable status and diagnostic summary
     */
    @NotNull
    private static String syntax(@NotNull final LanguageResult<SyntaxTree> result) {
        return result.status() + "/" + codes(result.diagnostics());
    }

    /**
     * Builds nested Mote block expressions.
     *
     * @param levels number of nested blocks
     * @return complete Mote source text
     */
    @NotNull
    private static String moteBlocks(final int levels) {
        return "{".repeat(levels) + "1" + "}".repeat(levels);
    }

    /**
     * Builds nested Mote calls whose innermost argument is an integer.
     *
     * @param levels number of nested calls
     * @return complete Mote source text
     */
    @NotNull
    private static String moteCalls(final int levels) {
        return "f(".repeat(levels) + "1" + ")".repeat(levels);
    }

    /**
     * Builds nested Mote conditional expressions with true conditions.
     *
     * @param levels number of nested conditionals
     * @return complete Mote source text
     */
    @NotNull
    private static String moteIfs(final int levels) {
        return "if true { ".repeat(levels) + "1" + " }".repeat(levels);
    }

    /**
     * Surrounds one core spelling with repeated matching delimiters.
     *
     * @param open opening delimiter spelling
     * @param levels number of delimiter pairs
     * @param core spelling inside the innermost pair
     * @param close closing delimiter spelling
     * @return the nested spelling
     */
    @NotNull
    private static String nested(@NotNull final String open,
            final int levels,
            @NotNull final String core,
            @NotNull final String close) {
        return open.repeat(levels) + core + close.repeat(levels);
    }

    /**
     * Builds one hand-written or combinator signature parser input.
     *
     * @param levels number of generic argument groups
     * @return a complete method signature
     */
    @NotNull
    private static String signature(final int levels) {
        return "void f(" + nested("A<", levels, "B", ">") + " x)";
    }

    /**
     * Builds one JVM-signature kit facade input.
     *
     * @param levels number of generic argument groups
     * @return a complete handler signature
     */
    @NotNull
    private static String handlerSignature(final int levels) {
        return "void on(" + nested("List<", levels, "String", ">") + " x)";
    }

    /**
     * Returns diagnostic ids from a finished collector in stable order.
     *
     * @param diagnostics immutable diagnostic list
     * @return diagnostic ids in order
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        return codes(diagnostics.all());
    }

    /**
     * Returns diagnostic ids from a parse result in stable order.
     *
     * @param diagnostics diagnostics in reporting order
     * @return diagnostic ids in order
     */
    @NotNull
    private static List<String> codes(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream()
                .map(Diagnostic::code)
                .map(Objects::requireNonNull)
                .map(code -> code.id())
                .toList();
    }

    /**
     * Parses one MiniC source through its public preprocessing and parsing entry point.
     *
     * @param text complete MiniC source text
     * @return diagnostic ids in stable order
     */
    @NotNull
    private static List<String> miniC(@NotNull final String text) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("deep.c", text), ResourceId.parse("mem:/deep.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        MiniCFrontEnd.c().parse(PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(Map.of())));
        return codes(diagnostics.snapshot());
    }

    /**
     * Builds a MiniC declaration with recursively nested call arguments.
     *
     * @param levels number of nested calls
     * @return complete MiniC source text
     */
    @NotNull
    private static String miniCCalls(final int levels) {
        return "int v = " + "f(".repeat(levels) + "1" + ")".repeat(levels) + ";\n";
    }

    /**
     * Builds a MiniC function that shares parser depth between blocks and one return expression.
     *
     * @param blockLevels number of blocks nested inside the function body
     * @param parenthesisLevels number of parentheses around the return value
     * @return complete MiniC source text
     */
    @NotNull
    private static String miniCMixed(final int blockLevels, final int parenthesisLevels) {
        return "int main(){" + "{".repeat(blockLevels) + "return "
                + nested("(", parenthesisLevels, "1", ")") + ";"
                + "}".repeat(blockLevels) + "}\n";
    }

    /**
     * Checks one configuration source through preprocessing, parsing, resolution and schema validation.
     *
     * @param text root configuration text
     * @param files absolute in-memory include paths and their contents
     * @return diagnostic ids in stable order
     */
    @NotNull
    private static List<String> conf(@NotNull final String text, @NotNull final Map<String, String> files) {
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.conf", text), ResourceId.parse("mem:/app.conf"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        ConfCheck.check(
                root,
                ResourceResolvers.inMemory(files),
                Budget.defaults(),
                diagnostics,
                Cancellation.NONE);
        return codes(diagnostics.finish());
    }

    /**
     * Builds one linear include chain whose last file supplies the configured port.
     *
     * @param count number of included files
     * @return absolute in-memory paths for the chain
     */
    @NotNull
    private static Map<String, String> includeFiles(final int count) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 1; index <= count; index++) {
            final String contents = index == count
                    ? "port = 81\n"
                    : "@include \"inc" + (index + 1) + ".conf\"\n";
            files.put("/inc" + index + ".conf", contents);
        }
        return Map.copyOf(files);
    }

    /**
     * Builds a configuration whose selected macro expands through the requested predecessor chain.
     *
     * @param highestMacro suffix of the selected macro
     * @return complete configuration source text
     */
    @NotNull
    private static String substitutionInput(final int highestMacro) {
        final StringBuilder text = new StringBuilder("@define M0 a\n");
        for (int index = 1; index <= highestMacro; index++) {
            text.append("@define M").append(index).append(" ${M").append(index - 1).append("}\n");
        }
        return text.append("[server]\nhost = ${M")
                .append(highestMacro)
                .append("}\n")
                .toString();
    }
}
