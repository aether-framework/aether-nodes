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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.UnknownDirectivePolicy;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies core textual preprocessing, provenance modes, limits, and callback contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextPreprocessorTest {

    /**
     * Maximum wait for one in-process parallel preprocessing run.
     */
    private static final long ASYNC_WAIT_SECONDS = 60L;

    @Test
    @DisplayName("plain text becomes one unchanged preprocessed output")
    void copiesPlainText() {
        final TextFixtures.Run run = TextFixtures.run("a\nb\n");
        final SourceUnit output = run.result().output();
        final SourceOrigin.Expanded origin = (SourceOrigin.Expanded) output.origin();

        assertAll(
                () -> assertThat(output.text().asString()).isEqualTo("a\nb\n"),
                () -> assertThat(run.result().report().steps()).isZero(),
                () -> assertThat(run.result().report().outputSize()).isEqualTo(4),
                () -> assertThat(origin.kind()).isEqualTo(ExpansionKind.PREPROCESSED_OUTPUT),
                () -> assertThat(run.root().map().fileLocation(output.span())).isEqualTo(run.root().span()),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("template definitions expand and are rescanned with exact arguments")
    void expandsTemplatesAndArguments() {
        final TextFixtures.Run run = TextFixtures.run(
                "@define x 1\n@define f(a, b) [${a}|${b}]\n${f(${x}, \"a,b\")}\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n\n[1|\"a,b\"]\n"),
                () -> assertThat(run.result().report().steps()).isEqualTo(4),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(run.result().macros().names()).containsExactly("f", "x"));
    }

    @Test
    @DisplayName("an escape nested in an invocation remains eligible after the invocation scan")
    void preservesEscapesNestedInInvocations() {
        final TextFixtures.Run run = TextFixtures.run("@define f(a) ${a}\n${f($${x})}\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n${x}\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("expanded text preserves call-site and definition-body provenance")
    void mapsExpansionProvenance() {
        final TextFixtures.Run run = TextFixtures.run("@define X 42\nv=${X}\n");
        final SourceUnit output = run.result().output();
        final SourceMap sources = run.root().map();
        final Span value = output.span(3, 5);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\nv=42\n"),
                () -> assertThat(sources.fileLocation(value)).isEqualTo(run.root().span(15, 19)),
                () -> assertThat(sources.spelling(value)).isEqualTo(run.root().span(10, 12)),
                () -> assertThat(sources.isInDefinitionBody(value)).isTrue());
    }

    @Test
    @DisplayName("escaped parameter references in template bodies remain literal")
    void preservesEscapesInTemplateBodies() {
        final TextFixtures.Run run = TextFixtures.run("@define f(a) $${a}\n${f(X)}\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n${a}\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("overlapping escapes win ties with substitution openers")
    void handlesOverlappingEscapes() {
        final TextFixtures.Run conventional = TextFixtures.run("$$${x}\n");
        final TextPreprocessor single = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("$", "}").withEscape("$$"))
                .build();
        final TextFixtures.Run oneCharacter = runWith(single, "$$x\n");

        assertAll(
                () -> assertThat(conventional.result().text().asString()).isEqualTo("$${x}\n"),
                () -> assertThat(TextFixtures.codeIds(conventional.diagnostics())).isEmpty(),
                () -> assertThat(oneCharacter.result().text().asString()).isEqualTo("$x\n"),
                () -> assertThat(TextFixtures.codeIds(oneCharacter.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("overlapping escapes remain valid after literal and unterminated candidates")
    void refreshesStaleEscapePositionsAfterRejectedCandidates() {
        final TextPreprocessor literalProcessor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("<!", ">").withEscape("!<!"))
                .build();
        final TextPreprocessor unterminatedProcessor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}").withEscape("x${"))
                .build();

        final TextFixtures.Run literal = runWith(literalProcessor, "<!<!x\n");
        final TextFixtures.Run unterminated = runWith(unterminatedProcessor, "${ax${b}\n");

        assertAll(
                () -> assertThat(literal.result().text().asString()).isEqualTo("<!<!x\n"),
                () -> assertThat(TextFixtures.codeIds(literal.diagnostics())).containsExactly("AN0447"),
                () -> assertThat(unterminated.result().text().asString()).isEqualTo("${ax${b}\n"),
                () -> assertThat(TextFixtures.codeIds(unterminated.diagnostics()))
                        .containsExactly("AN0447", "AN0448"));
    }

    @Test
    @DisplayName("invocations never join across physical lines or expansion frames")
    void keepsInvocationParsingInsideFramesAndLines() {
        final TextFixtures.Run line = TextFixtures.run(
                "@define f(a) ${a}\n${f(a,\nb)}\n");
        final TextFixtures.Run frame = TextFixtures.run("@define A ${B\n${A}}\n");

        assertAll(
                () -> assertThat(line.result().text().asString())
                        .isEqualTo("\n${f(a,\nb)}\n"),
                () -> assertThat(TextFixtures.codeIds(line.diagnostics())).containsExactly("AN0447"),
                () -> assertThat(frame.result().text().asString()).isEqualTo("\n${B}\n"),
                () -> assertThat(TextFixtures.codeIds(frame.diagnostics())).containsExactly("AN0447"));
    }

    @Test
    @DisplayName("procedural context expansion observes the active macro paint")
    void paintsProceduralContextExpansion() {
        final ProceduralTextMacro macro = ProceduralTextMacro.of("p", (invocation, out) -> {
            final ExpandedText expanded = invocation.context().expand(
                    invocation.arguments().getFirst(), Set.of());
            out.text(expanded.text());
            return MacroResult.expanded();
        });
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();

        final TextFixtures.Run run = runWithTable(
                processor, "${p(${p})}\n", TextMacroTable.of(List.of(macro)));

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("${p}\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("collapsed nested argument spans expand their top-level call site")
    void expandsCollapsedNestedArgumentSpanAsTopLevelCallSite() {
        final ProceduralTextMacro up = ProceduralTextMacro.of("up", (invocation, out) -> {
            final ExpandedText expanded = invocation.context().expand(invocation.arguments().getFirst(), Set.of());
            out.text(expanded.text().toUpperCase(Locale.ROOT));
            return MacroResult.expanded();
        });
        final TextMacroTable table = TextMacroTable.of(List.of(
                TemplateTextMacro.of("f", List.of("x"), "<${up(${x})}>"),
                TemplateTextMacro.of("value", "q"),
                up));

        final TextFixtures.Run full = runWithTable(
                textProcessor(ProvenanceDetail.FULL), "${f(${value})}\n", table);
        final TextFixtures.Run flattened = runWithTable(
                textProcessor(ProvenanceDetail.FLATTENED), "${f(${value})}\n", table);
        final TextFixtures.Run none = runWithTable(
                textProcessor(ProvenanceDetail.NONE), "${f(${value})}\n", table);

        assertAll(
                () -> assertThat(full.result().text().asString()).isEqualTo("<Q>\n"),
                () -> assertThat(flattened.result().text().asString()).isEqualTo("<${F(${VALUE})}>\n"),
                () -> assertThat(none.result().text().asString()).isEqualTo("<${F(${VALUE})}>\n"),
                () -> assertThat(TextFixtures.codeIds(full.diagnostics())).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(flattened.diagnostics())).containsExactly("AN0448"),
                () -> assertThat(TextFixtures.codeIds(none.diagnostics())).containsExactly("AN0448"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a multi-line procedural expansion uses linear cancellation work")
    void scansMultilineProceduralExpansionLinearly() {
        final ProceduralTextMacro many = ProceduralTextMacro.of("many", (invocation, out) -> {
            out.text("ab\n".repeat(400_000));
            return MacroResult.expanded();
        });
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .detail(ProvenanceDetail.NONE)
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        final AtomicInteger polls = new AtomicInteger();

        final TextFixtures.Run run = runWithTable(
                processor,
                "@define ignored x\n${many}\n",
                TextMacroTable.of(List.of(many)),
                () -> {
                    polls.incrementAndGet();
                    return false;
                });

        assertAll(
                () -> assertThat(run.result().text().length()).isEqualTo(1_200_001),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(polls.get()).as("cancellation polls for 400,000 generated lines")
                        .isLessThan(10_000));
    }

    @Test
    @DisplayName("a caught nested macro exception does not leave names painted")
    void releasesPaintAfterCaughtNestedMacroException() {
        final AtomicInteger calls = new AtomicInteger();
        final ProceduralTextMacro boom = ProceduralTextMacro.of("boom", (invocation, out) -> {
            if (calls.getAndIncrement() == 0) {
                throw new IllegalStateException("boom");
            }
            out.text("B");
            return MacroResult.expanded();
        });
        final ProceduralTextMacro safe = ProceduralTextMacro.of("safe", (invocation, out) -> {
            try {
                out.text(invocation.context().expand(invocation.arguments().getFirst(), Set.of()).text());
            } catch (final IllegalStateException ignored) {
                out.text("fallback");
            }
            return MacroResult.expanded();
        });
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextMacroTable table = TextMacroTable.of(List.of(
                TemplateTextMacro.of("A", "a${boom}"), boom, safe));

        final TextFixtures.Run run = runWithTable(processor, "${safe(${A})}\n${A}\n", table);

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("fallback\naB\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("undefined policies retain or remove only real invocations")
    void appliesUndefinedPolicies() {
        final String input = "$${x} ${Y}\n";
        final TextFixtures.Run error = runWith(
                TextFixtures.cfgBuilder().undefined(UndefinedPolicy.ERROR).build(), input);
        final TextFixtures.Run keep = runWith(
                TextFixtures.cfgBuilder().undefined(UndefinedPolicy.KEEP).build(), input);
        final TextFixtures.Run empty = runWith(
                TextFixtures.cfgBuilder().undefined(UndefinedPolicy.EMPTY).build(), input);

        assertAll(
                () -> assertThat(error.result().text().asString()).isEqualTo("${x} ${Y}\n"),
                () -> assertThat(TextFixtures.codeIds(error.diagnostics())).containsExactly("AN0448"),
                () -> assertThat(keep.result().text().asString()).isEqualTo("${x} ${Y}\n"),
                () -> assertThat(TextFixtures.codeIds(keep.diagnostics())).isEmpty(),
                () -> assertThat(empty.result().text().asString()).isEqualTo("${x} \n"),
                () -> assertThat(TextFixtures.codeIds(empty.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("unterminated substitutions are diagnosed only after a parsed name")
    void diagnosesUnterminatedSubstitutions() {
        final TextFixtures.Run parsed = TextFixtures.run("x ${abc\n");
        final TextFixtures.Run literal = TextFixtures.run("${ x}\n${1}\n${\n");

        assertAll(
                () -> assertThat(parsed.result().text().asString()).isEqualTo("x ${abc\n"),
                () -> assertThat(TextFixtures.codeIds(parsed.diagnostics())).containsExactly("AN0447"),
                () -> assertThat(literal.result().text().asString()).isEqualTo("${ x}\n${1}\n${\n"),
                () -> assertThat(TextFixtures.codeIds(literal.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("template arity errors keep invocations and zero-parameter macros accept empty lists")
    void validatesTemplateArity() {
        final TextFixtures.Run run = TextFixtures.run(
                "@define f(a) <${a}>\n${f}\n${f(1,2)}\n${f()}\n@define z Z\n${z()}\n");

        assertAll(
                () -> assertThat(run.result().text().asString())
                        .isEqualTo("\n${f}\n${f(1,2)}\n<>\n\nZ\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics()))
                        .containsExactly("AN0442", "AN0442"));
    }

    @Test
    @DisplayName("painted self and mutual references terminate verbatim")
    void paintsActiveMacroNames() {
        final TextFixtures.Run self = TextFixtures.run("@define a ${a}\n${a}\n");
        final TextFixtures.Run mutual = TextFixtures.run(
                "@define a ${b}\n@define b ${a}\n${a}\n");

        assertAll(
                () -> assertThat(self.result().text().asString()).isEqualTo("\n${a}\n"),
                () -> assertThat(TextFixtures.codeIds(self.diagnostics())).isEmpty(),
                () -> assertThat(mutual.result().text().asString()).isEqualTo("\n\n${a}\n"),
                () -> assertThat(TextFixtures.codeIds(mutual.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("arguments transferred through an active macro remain painted verbatim")
    void paintsNestedActiveMacroArguments() {
        final TextFixtures.Run run = TextFixtures.run("@define f(a) ${a}\n${f(${f(${f(x)})})}\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n${f(${f(x)})}\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("enabled self-reference lint points through the active expansion to its call site")
    void reportsEnabledSelfReferenceLint() {
        final String input = "@define a ${a}\n${a}\n";
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", input), ResourceId.parse("mem:/main.cfg"));
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("self-reference", LintLevel.WARN)
                .build();
        final Diagnostics diagnostics = Diagnostics.create(policy);

        final TextPreprocessResult result = TextFixtures.cfgBuilder().build().run(
                PreprocessRequest.of(root, diagnostics));
        final Diagnostic diagnostic = diagnostics.snapshot().all().getFirst();

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\n${a}\n"),
                () -> assertThat(diagnostic.code()).isEqualTo(PreprocessCodes.MACRO_SELF_REFERENCE),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(diagnostic.anchorSpan().unit()).isNotEqualTo(root.id()),
                () -> assertThat(diagnostic.anchorSpan().start()).isZero(),
                () -> assertThat(diagnostic.anchorSpan().end()).isEqualTo(4),
                () -> assertThat(sources.fileLocation(diagnostic.anchorSpan())).isEqualTo(root.span(15, 19)));
    }

    @Test
    @DisplayName("step limit accepts exactly the configured count and keeps the refused invocation")
    void enforcesStepLimitBeforeCharging() {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(PreprocessLimits.defaults().withMaxSteps(2))
                .build();
        final TextFixtures.Run run = runWith(processor, "@define a A\n${a}${a}\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\nA${a}"),
                () -> assertThat(run.result().report().steps()).isEqualTo(2),
                () -> assertThat(run.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0480"));
    }

    @Test
    @DisplayName("depth overflow aborts or continues with a halved effective limit")
    void appliesDepthOverflowPolicy() {
        final String definitions = "@define a ${b}\n@define b ${c}\n@define c ${d}\n@define d D\n";
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxExpansionDepth(3);
        final TextFixtures.Run abort = runWith(
                TextFixtures.cfgBuilder().limits(limits).build(), definitions + "${a}\n");
        final TextFixtures.Run keep = runWith(
                TextFixtures.cfgBuilder().limits(limits).overflow(OverflowAction.CONTINUE).build(),
                definitions + "${a}\n${a}\n");

        assertAll(
                () -> assertThat(abort.result().text().asString()).isEqualTo("\n\n\n\n${d}"),
                () -> assertThat(abort.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(abort.diagnostics())).containsExactly("AN0483"),
                () -> assertThat(keep.result().text().asString()).isEqualTo("\n\n\n\n${d}\n${b}\n"),
                () -> assertThat(keep.result().report().budgetExhausted()).isFalse(),
                () -> assertThat(TextFixtures.codeIds(keep.diagnostics()))
                        .containsExactly("AN0483", "AN0483"));
    }

    @Test
    @DisplayName("engine depth is checked before the independent source-map expansion depth")
    void distinguishesEngineAndSourceExpansionDepth() {
        final TextMacroTable chain = TextMacroTable.of(ListBuilder.chain(257));
        final TextPreprocessor engineLimited = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextPreprocessor sourceLimited = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .limits(PreprocessLimits.defaults().withMaxExpansionDepth(4_096))
                .build();

        final TextFixtures.Run engine = runWithTable(engineLimited, "${N0}\n", chain);
        final TextFixtures.Run source = runWithTable(sourceLimited, "${N0}\n", chain);

        assertAll(
                () -> assertThat(TextFixtures.codeIds(engine.diagnostics())).containsExactly("AN0483"),
                () -> assertThat(engine.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(source.diagnostics())).containsExactly("AN0014"),
                () -> assertThat(source.result().report().budgetExhausted()).isFalse());
    }

    @Test
    @DisplayName("callback-driven expansion reentrancy stops at the fixed cap")
    void capsCallbackExpansionReentrancy() {
        final ArrayList<TextMacro> macros = new ArrayList<>();
        String invocation = "x";
        for (int index = 64; index >= 0; index--) {
            final String name = "p" + index;
            macros.add(ProceduralTextMacro.of(name, (current, out) -> {
                final ExpandedText expanded = current.context().expand(current.arguments().getFirst(), Set.of());
                out.text(expanded.text());
                return MacroResult.expanded();
            }));
            invocation = "${" + name + '(' + invocation + ")}";
        }
        final TextMacroTable table = TextMacroTable.of(macros);
        final TextPreprocessor aborting = TextFixtures.cfgBuilder().build();
        final TextPreprocessor continuing = TextFixtures.cfgBuilder()
                .overflow(OverflowAction.CONTINUE)
                .build();

        final TextFixtures.Run abort = runWithTable(aborting, invocation + '\n', table);
        final TextFixtures.Run keep = runWithTable(continuing, invocation + '\n', table);

        assertAll(
                () -> assertThat(abort.result().text().asString()).isEmpty(),
                () -> assertThat(abort.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(abort.diagnostics())).containsExactly("AN0483"),
                () -> assertThat(keep.result().text().asString()).isEqualTo("x\n"),
                () -> assertThat(keep.result().report().budgetExhausted()).isFalse(),
                () -> assertThat(TextFixtures.codeIds(keep.diagnostics())).containsExactly("AN0483"));
    }

    @Test
    @DisplayName("external step budget exhaustion is converted and retains the refused invocation")
    void convertsExternalBudgetExhaustion() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", "@define a A\n${a}\n"), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final Budget budget = Budget.create(BudgetLimits.defaults().withMaxSteps(1L));
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics).withBudget(budget);

        final TextPreprocessResult result = TextFixtures.cfgBuilder().build().run(request);

        assertAll(
                () -> assertThat(result.text().asString()).isEqualTo("\n${a}"),
                () -> assertThat(result.report().steps()).isEqualTo(1),
                () -> assertThat(result.report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).containsExactly("AN0600"));
    }

    @Test
    @DisplayName("cancellation requested before a run propagates without a diagnostic")
    void observesCancellationBeforeStarting() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "x\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        try (CancellationSource cancellation = CancellationSource.create()) {
            cancellation.cancel();
            final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                    .withCancellation(cancellation.token());

            assertAll(
                    () -> assertThatExceptionOfType(CancelledException.class)
                            .isThrownBy(() -> TextPreprocessor.builder().build().run(request)),
                    () -> assertThat(TextFixtures.codeIds(diagnostics)).isEmpty());
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("long literal input polls cancellation at every scanned-character threshold")
    void pollsAcrossLongLiteralInput() {
        final String input = "x".repeat(1_000_000);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", input));
        final AtomicInteger polls = new AtomicInteger();
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create())
                .withCancellation(() -> {
                    polls.incrementAndGet();
                    return false;
                });
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();

        final TextPreprocessResult result = processor.run(request);

        assertAll(
                () -> assertThat(result.text().length()).isEqualTo(input.length()),
                () -> assertThat(polls).hasValueGreaterThanOrEqualTo(16),
                () -> assertThat(polls).hasValueLessThan(100));
    }

    @Test
    @Timeout(60)
    @DisplayName("each output-free macro expansion polls cancellation")
    void pollsAcrossOutputFreeExpansions() {
        final String input = "${E}".repeat(10_000);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", input));
        final AtomicInteger polls = new AtomicInteger();
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create())
                .withCancellation(() -> {
                    polls.incrementAndGet();
                    return false;
                });
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .detail(ProvenanceDetail.NONE)
                .build();

        final TextPreprocessResult result = processor.run(request, TextMacroTable.of(List.of(
                TemplateTextMacro.of("E", ""))));

        assertAll(
                () -> assertThat(result.text().length()).isZero(),
                () -> assertThat(result.report().steps()).isEqualTo(10_000),
                () -> assertThat(polls).hasValueGreaterThanOrEqualTo(10_001),
                () -> assertThat(polls).hasValueLessThan(30_000));
    }

    @Test
    @DisplayName("total output limit accepts the boundary and rejects the next append atomically")
    void enforcesOutputLimitBeforeAppend() {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(PreprocessLimits.defaults().withMaxOutputChars(5))
                .build();
        final TextFixtures.Run exact = runWith(processor, "abcd\n");
        final TextFixtures.Run over = runWith(processor, "abcdef\n");

        assertAll(
                () -> assertThat(exact.result().text().asString()).isEqualTo("abcd\n"),
                () -> assertThat(TextFixtures.codeIds(exact.diagnostics())).isEmpty(),
                () -> assertThat(over.result().text().asString()).isEmpty(),
                () -> assertThat(over.result().report().outputSize()).isZero(),
                () -> assertThat(TextFixtures.codeIds(over.diagnostics())).containsExactly("AN0481"));
    }

    @Test
    @DisplayName("per-invocation overflow retains the invocation in abort and continue modes")
    void enforcesInvocationOutputLimit() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxOutputPerInvocation(3);
        final TextFixtures.Run abort = runWith(
                TextFixtures.cfgBuilder().limits(limits).build(),
                "@define a abcd\n${a}\n");
        final TextFixtures.Run keep = runWith(
                TextFixtures.cfgBuilder().limits(limits).overflow(OverflowAction.CONTINUE).build(),
                "@define a abcd\n${a}\n");
        final TextFixtures.Run exact = runWith(
                TextFixtures.cfgBuilder().limits(limits).build(),
                "@define a abc\n${a}\n");

        assertAll(
                () -> assertThat(abort.result().text().asString()).isEqualTo("\n${a}"),
                () -> assertThat(abort.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(abort.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(keep.result().text().asString()).isEqualTo("\n${a}\n"),
                () -> assertThat(keep.result().report().budgetExhausted()).isFalse(),
                () -> assertThat(TextFixtures.codeIds(keep.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(exact.result().text().asString()).isEqualTo("\nabc\n"),
                () -> assertThat(TextFixtures.codeIds(exact.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("verbatim overflow fallbacks never report a second total-output error")
    void dropsOverflowFallbacksThatDoNotFit() {
        final TextFixtures.Run step = runWith(
                TextFixtures.cfgBuilder()
                        .limits(PreprocessLimits.defaults()
                                .withMaxSteps(1)
                                .withMaxOutputChars(1))
                        .build(),
                "@define a A\n${a}\n");
        final TextFixtures.Run invocation = runWith(
                TextFixtures.cfgBuilder()
                        .limits(PreprocessLimits.defaults()
                                .withMaxOutputPerInvocation(3)
                                .withMaxOutputChars(1))
                        .build(),
                "@define a abcd\n${a}\n");
        final TextMacroTable chain = TextMacroTable.of(List.of(
                TemplateTextMacro.of("A", "${B}"),
                TemplateTextMacro.of("B", "x")));
        final TextPreprocessor depthProcessor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .limits(PreprocessLimits.defaults()
                        .withMaxExpansionDepth(1)
                        .withMaxOutputChars(3))
                .build();
        final TextFixtures.Run depth = runWithTable(depthProcessor, "${A}\n", chain);

        assertAll(
                () -> assertThat(step.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(step.diagnostics())).containsExactly("AN0480"),
                () -> assertThat(invocation.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(invocation.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(depth.result().text().asString()).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(depth.diagnostics())).containsExactly("AN0483"));
    }

    @Test
    @DisplayName("a swallowed invocation overflow keeps every later emitter call failed")
    void keepsInvocationOverflowStickyInsideCallback() {
        final AtomicInteger laterAppends = new AtomicInteger();
        final ProceduralTextMacro macro = ProceduralTextMacro.of("emit", (current, out) -> {
            try {
                out.text("abcd");
            } catch (final RuntimeException ignored) {
                // Deliberately test a callback that swallows the private overflow signal.
            }
            try {
                out.text("x");
                laterAppends.incrementAndGet();
            } catch (final RuntimeException ignored) {
                // The sticky invocation overflow must reject this otherwise valid append.
            }
            return MacroResult.expanded();
        });
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(3))
                .overflow(OverflowAction.CONTINUE)
                .build();

        final TextFixtures.Run run = runWithTable(
                processor, "${emit}\ntail\n", TextMacroTable.of(List.of(macro)));

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("${emit}\ntail\n"),
                () -> assertThat(laterAppends).hasValue(0),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0482"));
    }

    @Test
    @DisplayName("captured callback views expire after an aborting invocation")
    void expiresCapturedCallbackViewsAfterStop() {
        final AtomicReference<TextDirectiveContext> context = new AtomicReference<>();
        final AtomicReference<TextInvocation> invocation = new AtomicReference<>();
        final AtomicReference<TextEmitter> emitter = new AtomicReference<>();
        final ProceduralTextMacro macro = ProceduralTextMacro.of("emit", (current, out) -> {
            context.set(current.context());
            invocation.set(current);
            emitter.set(out);
            out.text("abcd");
            return MacroResult.expanded();
        });
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(PreprocessLimits.defaults().withMaxOutputPerInvocation(3))
                .build();

        final String output = runWith(processor, "${emit}\n", TextMacroTable.of(List.of(macro)));

        assertAll(
                () -> assertThat(output).isEqualTo("${emit}"),
                () -> assertThatIllegalStateException().isThrownBy(() -> context.get().sources()),
                () -> assertThatIllegalStateException().isThrownBy(() -> invocation.get().name()),
                () -> assertThatIllegalStateException().isThrownBy(() -> emitter.get().text("x")));
    }

    @Test
    @DisplayName("directive and macro callback contract violations fail immediately")
    void rejectsBrokenCallbackContracts() {
        final TextPreprocessor copyOutside = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("bad", (context, line) -> new DirectiveOutcome.EmitCopy(
                        line.unit().span(line.line().end() + 1, line.line().end() + 2)))
                .build();
        final TextPreprocessor enterWithoutInclude = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("bad", (context, line) -> new DirectiveOutcome.Enter(line.unit()))
                .build();
        final TextPreprocessor nullDirective = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("bad", (context, line) -> null)
                .build();
        final TextPreprocessor wrongRemap = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("bad", (context, line) -> {
                    final DirectiveLine equalButDifferent = DirectiveLine.of(
                            line.unit(), line.line(), line.nameSpan());
                    context.remapLines(equalButDifferent, 1, null);
                    return DirectiveOutcome.done();
                })
                .build();
        final ProceduralTextMacro nullMacro = ProceduralTextMacro.of("bad", (invocation, out) -> null);
        final TextPreprocessor substitutions = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final AtomicReference<TextDirectiveContext> captured = new AtomicReference<>();
        final TextPreprocessor expiring = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("capture", (context, line) -> {
                    captured.set(context);
                    return DirectiveOutcome.done();
                })
                .build();
        runWith(expiring, "@capture\n");

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> runWith(copyOutside, "@bad\nx")),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> runWith(enterWithoutInclude, "@bad\n")),
                () -> assertThatExceptionOfType(NullPointerException.class)
                        .isThrownBy(() -> runWith(nullDirective, "@bad\n")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> runWith(wrongRemap, "@bad\n")),
                () -> assertThatExceptionOfType(NullPointerException.class)
                        .isThrownBy(() -> runWith(
                                substitutions,
                                "${bad}\n",
                                TextMacroTable.of(List.of(nullMacro)))),
                () -> assertThatIllegalStateException().isThrownBy(() -> captured.get().sources()));
    }

    @Test
    @DisplayName("user callback exceptions propagate without replacement")
    void propagatesUserCallbackExceptions() {
        final IllegalArgumentException failure = new IllegalArgumentException("callback");
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("fail", (context, line) -> {
                    throw failure;
                })
                .build();

        final IllegalArgumentException thrown = assertThrows(
                IllegalArgumentException.class, () -> runWith(processor, "@fail\n"));

        assertThat(thrown).isSameAs(failure);
    }

    @Test
    @DisplayName("a swallowed internal stop signal still truncates the run")
    void keepsStopsStickyAcrossCallbacks() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("swallow", (context, line) -> {
                    try {
                        context.expand(line.argument(), Set.of());
                    } catch (final RuntimeException ignored) {
                        // Deliberately exercise a callback that violates the internal-signal guidance.
                    }
                    return DirectiveOutcome.done();
                })
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .limits(PreprocessLimits.defaults().withMaxOutputChars(3))
                .build();

        final TextFixtures.Run run = runWith(processor, "@swallow abcd\nafter\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEmpty(),
                () -> assertThat(run.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0481"));
    }

    @Test
    @DisplayName("a captured macro scope propagates a swallowed stop signal")
    void keepsStopsStickyAcrossCapturedMacroScopes() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("swallow", (context, line) -> {
                    final TextMacroScope scope = context.macros();
                    try {
                        context.expand(line.argument(), Set.of());
                    } catch (final RuntimeException ignored) {
                        // Deliberately exercise a callback that swallows the private stop signal.
                    }
                    scope.define(TemplateTextMacro.of("A", "a"));
                    return DirectiveOutcome.done();
                })
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .limits(PreprocessLimits.defaults().withMaxOutputChars(3))
                .build();

        final TextFixtures.Run run = runWith(processor, "@swallow abcd\nafter\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEmpty(),
                () -> assertThat(run.result().report().budgetExhausted()).isTrue(),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0481"));
    }

    @Test
    @DisplayName("context name queries return false for names outside the text macro grammar")
    void treatsNonMacroNamesAsUndefined() {
        final AtomicReference<Boolean> defined = new AtomicReference<>();
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("query", (context, line) -> {
                    defined.set(context.isDefined("1x"));
                    return DirectiveOutcome.done();
                })
                .build();

        final TextFixtures.Run run = runWith(processor, "@query\n");

        assertAll(
                () -> assertThat(defined).hasValue(false),
                () -> assertThat(run.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("inactive conditional directives count toward the skipped-line cancellation poll")
    void pollsAcrossInactiveConditionalDirectives() {
        final String input = "@if false\n" + "@if false\n".repeat(1_024);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", input), ResourceId.parse("mem:/main.cfg"));
        final AtomicInteger polls = new AtomicInteger();
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create())
                .withCancellation(() -> polls.incrementAndGet() >= 2);
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .limits(PreprocessLimits.defaults().withMaxConditionalNesting(2_048))
                .build();

        assertAll(
                () -> assertThatExceptionOfType(CancelledException.class)
                        .isThrownBy(() -> processor.run(request)),
                () -> assertThat(polls).hasValue(2));
    }

    @Test
    @DisplayName("removed directive text counts toward the scanned-text cancellation poll")
    void pollsAcrossRemovedDirectiveText() {
        final String input = "@drop " + "x".repeat(65_536) + '\n';
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", input), ResourceId.parse("mem:/main.cfg"));
        final AtomicInteger polls = new AtomicInteger();
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create())
                .withCancellation(() -> polls.incrementAndGet() >= 2);
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("drop", (context, line) -> DirectiveOutcome.done())
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();

        assertAll(
                () -> assertThatExceptionOfType(CancelledException.class)
                        .isThrownBy(() -> processor.run(request)),
                () -> assertThat(polls).hasValue(2));
    }

    @Test
    @DisplayName("unknown directive policies distinguish errors, pass-through, and silence")
    void appliesUnknownDirectivePolicies() {
        final String input = "@bogus x\n";
        final TextFixtures.Run error = runWith(
                TextFixtures.cfgBuilder().unknownDirectives(UnknownDirectivePolicy.ERROR).build(), input);
        final TextFixtures.Run warned = runWith(
                TextFixtures.cfgBuilder().unknownDirectives(UnknownDirectivePolicy.WARNING).build(), input);
        final TextFixtures.Run ignored = runWith(
                TextFixtures.cfgBuilder().unknownDirectives(UnknownDirectivePolicy.IGNORE).build(), input);
        final TextFixtures.Run pass = runWith(
                TextFixtures.cfgBuilder().unknownDirectives(UnknownDirectivePolicy.PASS_THROUGH).build(), input);

        assertAll(
                () -> assertThat(error.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(error.diagnostics())).containsExactly("AN0420"),
                () -> assertThat(warned.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(warned.diagnostics())).containsExactly("AN0436"),
                () -> assertThat(ignored.result().text().asString()).isEqualTo("\n"),
                () -> assertThat(TextFixtures.codeIds(ignored.diagnostics())).isEmpty(),
                () -> assertThat(pass.result().text().asString()).isEqualTo(input),
                () -> assertThat(TextFixtures.codeIds(pass.diagnostics())).isEmpty(),
                () -> assertThat(error.result().report().directives().getFirst().executed()).isFalse(),
                () -> assertThat(warned.result().report().directives().getFirst().executed()).isFalse(),
                () -> assertThat(ignored.result().report().directives().getFirst().executed()).isFalse(),
                () -> assertThat(pass.result().report().directives().getFirst().executed()).isFalse());
    }

    @Test
    @DisplayName("skipped text preserves structure without evaluating contained work")
    void skipsNonStructuralWorkInInactiveRegions() {
        final TextFixtures.Run run = TextFixtures.run(
                "@if false\n@include \"missing.cfg\"\n@bogus\n@if garbage (((\n${UNDEFINED}\n"
                        + "${unterminated\n@endif\n@endif\n");
        final TextFixtures.Run opaque = TextFixtures.run(
                "@if false\n/* \n@endif\n*/\n@endif\nx\n");
        final TextFixtures.Run structural = TextFixtures.run(
                "@if false\n@else\n@else\n@endif\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\n\n\n\n\n\n\n\n"),
                () -> assertThat(run.result().report().steps()).isEqualTo(1),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty(),
                () -> assertThat(opaque.result().text().asString()).isEqualTo("\n\n\n\n\nx\n"),
                () -> assertThat(opaque.result().report().inactiveRanges())
                        .containsExactly(opaque.root().span(10, 24)),
                () -> assertThat(TextFixtures.codeIds(structural.diagnostics())).containsExactly("AN0422"));
    }

    @Test
    @DisplayName("non-ASCII space before a directive prefix remains ordinary text")
    void keepsNonAsciiLeadingSpaceAsText() {
        final TextFixtures.Run run = TextFixtures.run(" @define X 1\n${X}\n");

        assertAll(
                () -> assertThat(run.result().text().asString())
                        .isEqualTo(" @define X 1\n${X}\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).containsExactly("AN0448"));
    }

    @Test
    @DisplayName("an opaque region left open in an include does not enter the parent unit")
    void scopesOpaqueRegionsToUnitFrames() {
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .lineStructure(LineStructure.REMOVE_LINES)
                .build();
        final TextFixtures.Run run = TextFixtures.run(
                processor,
                "@include \"a.cfg\"\n@define X 1\n${X}\n",
                Map.of("/a.cfg", "/*\n"));

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("/*\n1\n"),
                () -> assertThat(TextFixtures.codeIds(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("preserve and remove line structures retain the documented physical lines")
    void appliesLineStructure() {
        final String input = "a\n@define X 1\n@if false\nb\n@endif\nc\n";
        final TextFixtures.Run preserve = runWith(
                TextFixtures.cfgBuilder().lineStructure(LineStructure.PRESERVE_LINE_BREAKS).build(), input);
        final TextFixtures.Run remove = runWith(
                TextFixtures.cfgBuilder().lineStructure(LineStructure.REMOVE_LINES).build(), input);

        assertAll(
                () -> assertThat(preserve.result().text().asString()).isEqualTo("a\n\n\n\n\nc\n"),
                () -> assertThat(remove.result().text().asString()).isEqualTo("a\nc\n"),
                () -> assertThat(preserve.result().report().inactiveRanges())
                        .containsExactly(preserve.root().span(24, 26)),
                () -> assertThat(preserve.result().report().directives())
                        .extracting(occurrence -> occurrence.name())
                        .containsExactly("define", "if", "endif"),
                () -> assertThat(preserve.result().report().directives())
                        .allMatch(occurrence -> occurrence.executed()));
    }

    @Test
    @DisplayName("CRLF and CR terminators stay outside directive arguments and bodies")
    void preservesCrLfAndCr() {
        final TextFixtures.Run crlf = TextFixtures.run("@define X 1\r\n${X}\r\n");
        final TextFixtures.Run cr = TextFixtures.run("@define X 1\r${X}\r");

        assertAll(
                () -> assertThat(crlf.result().text().asString()).isEqualTo("\r\n1\r\n"),
                () -> assertThat(cr.result().text().asString()).isEqualTo("\r1\r"));
    }

    @Test
    @DisplayName("full flattened and absent provenance produce identical text")
    void detailModesAgreeOnText() {
        final String input = "@define a ${b}\n@define b B\nx=${a}\n";
        final TextFixtures.Run full = runWith(
                TextFixtures.cfgBuilder().detail(ProvenanceDetail.FULL).build(), input);
        final TextFixtures.Run flattened = runWith(
                TextFixtures.cfgBuilder().detail(ProvenanceDetail.FLATTENED).build(), input);
        final TextFixtures.Run none = runWith(
                TextFixtures.cfgBuilder().detail(ProvenanceDetail.NONE).build(), input);

        final Span flatValue = flattened.result().output().span(4, 5);
        final Span flatExpansion = flattened.root().map().immediateSpelling(flatValue);
        final SourceOrigin.Expanded noneOrigin =
                (SourceOrigin.Expanded) none.result().output().origin();
        final int noneSegment = noneOrigin.segments().indexAt(4);

        assertAll(
                () -> assertThat(full.result().text().asString()).isEqualTo("\n\nx=B\n"),
                () -> assertThat(flattened.result().text().asString()).isEqualTo(full.result().text().asString()),
                () -> assertThat(none.result().text().asString()).isEqualTo(full.result().text().asString()),
                () -> assertThat(flattened.root().map().expansionStack(flatExpansion))
                        .extracting(frame -> frame.kind())
                        .containsExactly(ExpansionKind.TEXT_SUBSTITUTION),
                () -> assertThat(noneOrigin.segments().origin(noneSegment))
                        .isEqualTo(none.root().span(29, 33)));
    }

    @Test
    @DisplayName("equal-length synthesized text uses a valid fallback anchor")
    void acceptsEqualLengthDifferentSynthesizedText() {
        final TextPreprocessor processor = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("emit", (context, line) -> new DirectiveOutcome.EmitText("abcd", line.argument()))
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .detail(ProvenanceDetail.NONE)
                .build();
        final TextFixtures.Run directive = runWith(processor, "@emit wxyz\n");
        final TextPreprocessor none = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .detail(ProvenanceDetail.NONE)
                .build();
        final TextFixtures.Run template = runWithTable(
                none,
                "${X}\n",
                TextMacroTable.of(List.of(TemplateTextMacro.of("X", "abcd"))));
        final ProceduralTextMacro emitted = ProceduralTextMacro.of("E", (invocation, out) -> {
            out.text("abcd", invocation.callSite());
            return MacroResult.expanded();
        });
        final TextPreprocessor full = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextFixtures.Run procedural = runWithTable(
                full, "${E}\n", TextMacroTable.of(List.of(emitted)));

        assertAll(
                () -> assertThat(directive.result().text().asString()).isEqualTo("abcd\n"),
                () -> assertThat(template.result().text().asString()).isEqualTo("abcd\n"),
                () -> assertThat(procedural.result().text().asString()).isEqualTo("abcd\n"));
    }

    @Test
    @DisplayName("context expansion honors protected names and returns exact unchanged spans")
    void expandsFromDirectiveContext() {
        final AtomicReference<ExpandedText> observed = new AtomicReference<>();
        final TextPreprocessor processor = TextFixtures.cfgBuilder()
                .directive("echo", (context, line) -> {
                    final ExpandedText expanded = context.expand(line.argument(), Set.of("Y"));
                    observed.set(expanded);
                    return new DirectiveOutcome.EmitText(expanded.text(), line.argument());
                })
                .build();
        final TextFixtures.Run run = runWith(processor, "@define X 1\n@echo a${X}${Y}b\n");

        assertAll(
                () -> assertThat(run.result().text().asString()).isEqualTo("\na1${Y}b\n"),
                () -> assertThat(observed.get().text()).isEqualTo("a1${Y}b"));
    }

    @Test
    @DisplayName("procedural callbacks compute lines in their expansion unit")
    void computesPresumedLinesInExpansionUnits() {
        final AtomicInteger observedLine = new AtomicInteger();
        final ProceduralTextMacro procedural = ProceduralTextMacro.of("P", (invocation, out) -> {
            final SourceUnit unit = invocation.context().currentUnit();
            final DirectiveLine line = DirectiveLine.of(unit, unit.span(2, 6), unit.span(4, 5));
            observedLine.set(invocation.context().presumedLine(line));
            out.text("x");
            return MacroResult.expanded();
        });
        final TextMacroTable macros = TextMacroTable.of(List.of(
                TemplateTextMacro.of("A", "\n\n${P}"),
                procedural));
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();

        final String output = runWith(processor, "${A}\n", macros);

        assertAll(
                () -> assertThat(output).isEqualTo("\n\nx\n"),
                () -> assertThat(observedLine).hasValue(3));
    }

    @Test
    @DisplayName("foreign template body spans fall back to authoritative text")
    void ignoresForeignTemplateBodySpans() {
        final SourceMap foreign = SourceMap.create();
        final SourceUnit definition = foreign.addRoot(SourceText.of("foreign.cfg", "Q"));
        final TemplateTextMacro macro = new TemplateTextMacro(
                "X", List.of(), "A", definition.span(), definition.span());
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();

        final String output = runWith(processor, "${X}\n", TextMacroTable.of(List.of(macro)));

        assertThat(output).isEqualTo("A\n");
    }

    @Test
    @DisplayName("identical runs over one root reuse the interned assembly unit")
    void internsRepeatedOutputUnits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "x\n"));
        final TextPreprocessor processor = TextPreprocessor.builder().build();
        final TextPreprocessResult first = processor.run(
                PreprocessRequest.of(root, Diagnostics.create()));
        final TextPreprocessResult second = processor.run(
                PreprocessRequest.of(root, Diagnostics.create()));

        assertAll(
                () -> assertThat(second.text()).isSameAs(first.text()),
                () -> assertThat(second.report()).isEqualTo(first.report()));
    }

    @Test
    @DisplayName("an exhausted source map returns the documented empty standalone output")
    void fallsBackWhenTheAssemblyCannotBeRegistered() {
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(1));
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "x"));
        final Diagnostics diagnostics = Diagnostics.create();

        final TextPreprocessResult result = TextPreprocessor.builder().build().run(
                PreprocessRequest.of(root, diagnostics));

        assertAll(
                () -> assertThat(result.text().asString()).isEmpty(),
                () -> assertThat(result.report().outputSize()).isEqualTo(1),
                () -> assertThat(result.report().budgetExhausted()).isFalse(),
                () -> assertThat(result.report().errorProof()).isNotNull(),
                () -> assertThat(TextFixtures.codeIds(diagnostics)).containsExactly("AN0010"));
    }

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("the same immutable table supports parallel runs over separate source maps")
    void parallelRunsOverOneTableAgree() throws InterruptedException {
        final TextMacroTable table = TextMacroTable.of(ListBuilder.macros(64));
        final TextPreprocessor processor = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final AtomicReference<String> first = new AtomicReference<>();
        final AtomicReference<String> second = new AtomicReference<>();
        final Thread one = Thread.ofPlatform().daemon()
                .unstarted(() -> first.set(runWith(processor, "${V1}\n", table)));
        final Thread two = Thread.ofPlatform().daemon()
                .unstarted(() -> second.set(runWith(processor, "${V1}\n", table)));

        one.start();
        two.start();
        one.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));
        two.join(TimeUnit.SECONDS.toMillis(ASYNC_WAIT_SECONDS));

        assertAll(
                () -> assertThat(one.isAlive()).isFalse(),
                () -> assertThat(two.isAlive()).isFalse(),
                () -> assertThat(first.get()).isEqualTo("v1\n"),
                () -> assertThat(second.get()).isEqualTo("v1\n"));
    }

    /**
     * Runs a processor over one resource-free root.
     *
     * @param processor the configured processor
     * @param text the root input
     * @return the completed fixture run
     */
    @NotNull
    private static TextFixtures.Run runWith(@NotNull final TextPreprocessor processor,
            @NotNull final String text) {
        return TextFixtures.run(processor, text, Map.of());
    }

    /**
     * Runs a processor with predefined macros and returns output text.
     *
     * @param processor the configured processor
     * @param text the root input
     * @param table the predefined table
     * @return the exact output text
     */
    @NotNull
    private static String runWith(@NotNull final TextPreprocessor processor,
            @NotNull final String text,
            @NotNull final TextMacroTable table) {
        return runWithTable(processor, text, table).result().text().asString();
    }

    /**
     * Creates a substitution-only processor at one provenance detail level.
     *
     * @param detail the requested provenance detail
     * @return an immutable text preprocessor
     */
    @NotNull
    private static TextPreprocessor textProcessor(@NotNull final ProvenanceDetail detail) {
        return TextPreprocessor.builder()
                .detail(detail)
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
    }

    /**
     * Runs a processor with predefined macros and retains diagnostics.
     *
     * @param processor the configured processor
     * @param text the root input
     * @param table the predefined table
     * @return the root, diagnostics, and completed result
     */
    @NotNull
    private static TextFixtures.Run runWithTable(@NotNull final TextPreprocessor processor,
            @NotNull final String text,
            @NotNull final TextMacroTable table) {
        return runWithTable(processor, text, table, Cancellation.NONE);
    }

    /**
     * Runs a processor with predefined macros and an observable cancellation source.
     *
     * @param processor the configured processor
     * @param text the root input
     * @param table the predefined table
     * @param cancellation cancellation source used to count or stop work
     * @return the root, diagnostics, and completed result
     */
    @NotNull
    private static TextFixtures.Run runWithTable(@NotNull final TextPreprocessor processor,
            @NotNull final String text,
            @NotNull final TextMacroTable table,
            @NotNull final Cancellation cancellation) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("main.cfg", text), ResourceId.parse("mem:/main.cfg"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withCancellation(cancellation);
        final TextPreprocessResult result = processor.run(request, table);
        return new TextFixtures.Run(root, diagnostics, result);
    }

    /**
     * Builds deterministic predefined table inputs without testing table construction logic here.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ListBuilder {

        /**
         * Prevents construction.
         */
        private ListBuilder() {
        }

        /**
         * Creates numbered templates.
         *
         * @param count the number of values
         * @return the immutable macro list
         */
        @NotNull
        private static java.util.List<TextMacro> macros(final int count) {
            final java.util.ArrayList<TextMacro> macros = new java.util.ArrayList<>();
            for (int index = 0; index < count; index++) {
                macros.add(TemplateTextMacro.of("V" + index, "v" + index));
            }
            return java.util.List.copyOf(macros);
        }

        /**
         * Creates one distinct-name expansion chain ending in literal text.
         *
         * @param depth the number of expanding links before the terminal value
         * @return the immutable macro list
         */
        @NotNull
        private static java.util.List<TextMacro> chain(final int depth) {
            final java.util.ArrayList<TextMacro> macros = new java.util.ArrayList<>();
            for (int index = 0; index < depth; index++) {
                macros.add(TemplateTextMacro.of("N" + index, "${N" + (index + 1) + '}'));
            }
            macros.add(TemplateTextMacro.of("N" + depth, "x"));
            return java.util.List.copyOf(macros);
        }
    }
}
