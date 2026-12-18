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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies deterministic suggestion selection, conflict handling and splicing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixApplierTest {

    @Test
    @DisplayName("applies the first overlapping suggestion and skips the second")
    void firstOverlappingSuggestionWins() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abcdef"));
        final Suggestion first = suggestion(unit.span(1, 4), "X", Applicability.MACHINE_APPLICABLE);
        final Suggestion second = suggestion(unit.span(3, 5), "Y", Applicability.MACHINE_APPLICABLE);
        final DiagnosticList diagnostics = diagnostics(first, second);

        final FixResult result = FixApplier.applyMachineApplicable(diagnostics, sources);

        assertThat(result.texts()).containsEntry(unit.id(), "aXef");
        assertThat(result.applied()).containsExactly(first);
        assertThat(result.skipped()).containsExactly(second);
    }

    @Test
    @DisplayName("orders an insertion before a replacement at the same start")
    void insertionAtReplacementStartIsCompatible() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final Suggestion insertion = suggestion(Span.empty(unit.id(), 1), "I", Applicability.MACHINE_APPLICABLE);
        final Suggestion replacement = suggestion(unit.span(1, 2), "R", Applicability.MACHINE_APPLICABLE);

        final FixResult result = FixApplier.applyMachineApplicable(
                diagnostics(insertion, replacement), sources);

        assertThat(result.texts()).containsEntry(unit.id(), "aIRc");
        assertThat(result.applied()).containsExactly(insertion, replacement);
    }

    @Test
    @DisplayName("maps repeated inclusions to the lowest representative and detects conflicts")
    void repeatedInclusionsShareRepresentative() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("/main", "ab"));
        final SourceText text = SourceText.of("/lib.h", "abc");
        final ResourceId resource = ResourceId.virtual("lib.h");
        final SourceUnit first = sources.addIncluded(root.span(0, 0), text, resource);
        final SourceUnit second = sources.addIncluded(root.span(1, 1), text, resource);
        final Suggestion fromSecond = suggestion(second.span(0, 1), "X", Applicability.MACHINE_APPLICABLE);
        final Suggestion fromFirst = suggestion(first.span(0, 1), "Y", Applicability.MACHINE_APPLICABLE);

        final FixResult result = FixApplier.applyMachineApplicable(
                diagnostics(fromSecond, fromFirst), sources);

        assertThat(result.texts()).containsOnlyKeys(first.id()).containsEntry(first.id(), "Xbc");
        assertThat(result.applied()).containsExactly(fromSecond);
        assertThat(result.skipped()).containsExactly(fromFirst);
    }

    @Test
    @DisplayName("skips a suggestion that cannot map to editable source")
    void skipsUnmappableSuggestion() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit synthetic = sources.addSynthetic(SourceText.of("<generated>", "abc"), "generated", null);
        final Suggestion suggestion = suggestion(synthetic.span(0, 1), "X", Applicability.MACHINE_APPLICABLE);

        final FixResult result = FixApplier.applyMachineApplicable(diagnostics(suggestion), sources);

        assertThat(result.texts()).isEmpty();
        assertThat(result.applied()).isEmpty();
        assertThat(result.skipped()).containsExactly(suggestion);
    }

    @Test
    @DisplayName("machine applicable mode ignores ambiguous and lower-applicability alternatives")
    void machineApplicableModeIgnoresNonCandidates() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abcd"));
        final Suggestion first = suggestion(unit.span(0, 1), "A", Applicability.MACHINE_APPLICABLE);
        final Suggestion second = suggestion(unit.span(1, 2), "B", Applicability.MACHINE_APPLICABLE);
        final Suggestion maybe = suggestion(unit.span(2, 3), "C", Applicability.MAYBE_INCORRECT);
        final Diagnostic ambiguous = Diagnostic.builder(Severity.ERROR, Message.text("ambiguous"))
                .suggest(first).suggest(second).build();
        final Diagnostic lower = Diagnostic.builder(Severity.ERROR, Message.text("maybe"))
                .suggest(maybe).build();

        final FixResult result = FixApplier.applyMachineApplicable(
                DiagnosticList.of(List.of(ambiguous, lower)), sources);

        assertThat(result).satisfies(value -> {
            assertThat(value.texts()).isEmpty();
            assertThat(value.applied()).isEmpty();
            assertThat(value.skipped()).isEmpty();
        });
    }

    @Test
    @DisplayName("custom filtering can take multiple alternatives from one diagnostic")
    void customFilterTakesMultipleAlternatives() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abcd"));
        final Suggestion first = suggestion(unit.span(0, 1), "A", Applicability.MAYBE_INCORRECT);
        final Suggestion second = suggestion(unit.span(2, 3), "C", Applicability.HAS_PLACEHOLDERS);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("choices"))
                .suggest(first).suggest(second).build();

        final FixResult result = FixApplier.apply(
                DiagnosticList.of(List.of(diagnostic)), sources, ignored -> true);

        assertThat(result.texts()).containsEntry(unit.id(), "AbCd");
        assertThat(result.applied()).containsExactly(first, second);
    }

    @Test
    @DisplayName("propagates an exception from the candidate predicate")
    void propagatesPredicateException() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "a"));
        final Suggestion suggestion = suggestion(unit.span(), "b", Applicability.MAYBE_INCORRECT);
        final DiagnosticList diagnostics = diagnostics(suggestion);
        final IllegalArgumentException failure = new IllegalArgumentException("predicate failed");

        assertThatThrownBy(() -> FixApplier.apply(diagnostics, sources, ignored -> {
            throw failure;
        })).isSameAs(failure);
    }

    @Test
    @DisplayName("supports appending, a leading BOM and no candidates")
    void handlesBoundaryTextsAndEmptyInputs() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "﻿x"));
        final Suggestion append = suggestion(Span.empty(unit.id(), unit.length()), "!",
                Applicability.MACHINE_APPLICABLE);

        final FixResult applied = FixApplier.applyMachineApplicable(diagnostics(append), sources);
        final FixResult empty = FixApplier.applyMachineApplicable(DiagnosticList.empty(), sources);

        assertThat(applied.texts()).containsEntry(unit.id(), "﻿x!");
        assertThat(empty.isEmpty()).isTrue();
        assertThat(empty.texts()).isEmpty();
    }

    @Test
    @DisplayName("rejects a fixed source larger than the explicit result limit")
    void rejectsOversizedResult() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x"));
        final String oversized = "y".repeat(FixApplier.MAX_RESULT_LENGTH + 1);
        final Suggestion suggestion = suggestion(unit.span(), oversized, Applicability.MACHINE_APPLICABLE);

        assertThatIllegalStateException().isThrownBy(() ->
                FixApplier.applyMachineApplicable(diagnostics(suggestion), sources))
                .withMessageContaining(Integer.toString(FixApplier.MAX_RESULT_LENGTH + 1))
                .withMessageContaining("original length 1");
    }

    @Test
    @DisplayName("round trips two machine-applicable replacements to diagnostic-free text")
    void roundTripsAppliedFixes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x+y"));
        final Suggestion first = suggestion(unit.span(0, 1), "1", Applicability.MACHINE_APPLICABLE);
        final Suggestion second = suggestion(unit.span(2, 3), "2", Applicability.MACHINE_APPLICABLE);

        final FixResult result = FixApplier.applyMachineApplicable(diagnostics(first, second), sources);
        final String fixed = result.texts().get(unit.id());
        final SourceMap recompiledSources = SourceMap.create();
        final SourceUnit recompiled = recompiledSources.addRoot(SourceText.of("/main", fixed));
        final DiagnosticList after = checkExpression(recompiled);

        assertThat(fixed).isEqualTo("1+2");
        assertThat(after).isEqualTo(DiagnosticList.empty());
    }

    /**
     * Reports diagnostics for the small expression language used by the round-trip regression.
     *
     * @param unit freshly compiled expression source
     * @return empty when the expression is a decimal digit, {@code +}, decimal digit
     */
    @NotNull
    private static DiagnosticList checkExpression(@NotNull final SourceUnit unit) {
        if (unit.text().length() == 3 && Character.isDigit(unit.text().charAt(0))
                && unit.text().charAt(1) == '+' && Character.isDigit(unit.text().charAt(2))) {
            return DiagnosticList.empty();
        }
        return DiagnosticList.of(List.of(Diagnostic.error(unit.span(), "still invalid")));
    }

    @NotNull
    private static Suggestion suggestion(@NotNull final Span span, @NotNull final String replacement,
                                         @NotNull final Applicability applicability) {
        return Suggestion.of(Message.text("fix"), applicability, List.of(new TextEdit(span, replacement)));
    }

    @NotNull
    private static DiagnosticList diagnostics(@NotNull final Suggestion... suggestions) {
        final List<Diagnostic> diagnostics = new java.util.ArrayList<>(suggestions.length);
        for (final Suggestion suggestion : suggestions) {
            diagnostics.add(Diagnostic.builder(Severity.ERROR, Message.text("failure"))
                    .suggest(suggestion).build());
        }
        return DiagnosticList.of(diagnostics);
    }
}
