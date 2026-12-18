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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveContext;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every branch of the compiled directive and conditional snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveSnippetsTest {

    @Test
    @DisplayName("keyword and directive-line snippets produce their documented literal results")
    void valueSnippetsProduceDocumentedResults() {
        assertAll(
                () -> assertEquals(
                        "[if, elseif, else, end, ifdef, ifndef]",
                        DirectiveSnippets.conditionalKeywords()),
                () -> assertEquals("version [3.1] #0:12..15", DirectiveSnippets.directiveLine()));
    }

    @Test
    @DisplayName("the evaluator snippet accepts on and off")
    void evaluatorAcceptsOnAndOff() {
        final ConditionEvaluator<DirectiveContext> evaluator = DirectiveSnippets.conditionEvaluator();
        final SourceUnit onUnit = SourceUnit.standalone(SourceText.of("on", "#if on"));
        final SourceUnit offUnit = SourceUnit.standalone(SourceText.of("off", "#if off"));
        final Diagnostics onDiagnostics = Diagnostics.create();
        final Diagnostics offDiagnostics = Diagnostics.create();
        final Condition on = evaluator.evaluate(
                new RecordingDirectiveContext(onUnit, onDiagnostics),
                DirectiveLine.of(onUnit, onUnit.span(0, 6), onUnit.span(1, 3)));
        final Condition off = evaluator.evaluate(
                new RecordingDirectiveContext(offUnit, offDiagnostics),
                DirectiveLine.of(offUnit, offUnit.span(0, 7), offUnit.span(1, 3)));

        assertAll(
                () -> assertInstanceOf(Condition.True.class, on),
                () -> assertInstanceOf(Condition.False.class, off),
                () -> assertTrue(onDiagnostics.finish().isEmpty()),
                () -> assertTrue(offDiagnostics.finish().isEmpty()));
    }

    @Test
    @DisplayName("the evaluator snippet reports and returns an invalid condition")
    void evaluatorReportsInvalidValue() {
        final ConditionEvaluator<DirectiveContext> evaluator = DirectiveSnippets.conditionEvaluator();
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("maybe", "#if maybe"));
        final Diagnostics diagnostics = Diagnostics.create();

        final Condition result = evaluator.evaluate(
                new RecordingDirectiveContext(unit, diagnostics),
                DirectiveLine.of(unit, unit.span(0, 9), unit.span(1, 3)));
        final DiagnosticList reported = diagnostics.finish();

        assertAll(
                () -> assertInstanceOf(Condition.Invalid.class, result),
                () -> assertEquals(1, reported.size()),
                () -> assertSame(PreprocessCodes.INVALID_CONDITION, reported.get(0).code()),
                () -> assertEquals(
                        "invalid condition: expected on or off, found maybe",
                        reported.get(0).message().toPlainString()));
    }

    @Test
    @DisplayName("the handler snippet copies text and reports a missing argument")
    void handlerCopiesOrReports() {
        final Directive<DirectiveContext> handler = DirectiveSnippets.directiveHandler();
        final SourceUnit copyUnit = SourceUnit.standalone(SourceText.of("copy", "#echo hi"));
        final SourceUnit emptyUnit = SourceUnit.standalone(SourceText.of("empty", "#echo"));
        final Diagnostics copyDiagnostics = Diagnostics.create();
        final Diagnostics emptyDiagnostics = Diagnostics.create();

        final DirectiveOutcome copied = handler.handle(
                new RecordingDirectiveContext(copyUnit, copyDiagnostics),
                DirectiveLine.of(copyUnit, copyUnit.span(0, 8), copyUnit.span(1, 5)));
        final DirectiveOutcome failed = handler.handle(
                new RecordingDirectiveContext(emptyUnit, emptyDiagnostics),
                DirectiveLine.of(emptyUnit, emptyUnit.span(0, 5), emptyUnit.span(1, 5)));
        final DiagnosticList copyReported = copyDiagnostics.finish();
        final DiagnosticList emptyReported = emptyDiagnostics.finish();

        assertAll(
                () -> assertEquals(new DirectiveOutcome.EmitCopy(copyUnit.span(6, 8)), copied),
                () -> assertInstanceOf(DirectiveOutcome.Failed.class, failed),
                () -> assertTrue(copyReported.isEmpty()),
                () -> assertEquals(1, emptyReported.size()),
                () -> assertEquals("echo needs text", emptyReported.get(0).message().toPlainString()));
    }
}
