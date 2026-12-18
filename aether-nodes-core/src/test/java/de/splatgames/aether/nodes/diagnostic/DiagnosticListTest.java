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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered diagnostic batches, counts, transformations and fail-fast conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticListTest {

    @Test
    @DisplayName("construction copies input and precomputes exact severity counts")
    void copiesAndCounts() {
        final List<Diagnostic> mutable = new ArrayList<>(List.of(
                diagnostic("hint", Severity.HINT), diagnostic("error", Severity.ERROR),
                diagnostic("bug", Severity.BUG)));
        final DiagnosticList list = DiagnosticList.of(mutable);
        final DiagnosticList repeated = DiagnosticList.of(List.copyOf(mutable));
        mutable.clear();

        assertAll(
                () -> assertThat(list).isEqualTo(repeated).hasSameHashCodeAs(repeated),
                () -> assertThat(list.toString()).isEqualTo(repeated.toString()),
                () -> assertThat(list.size()).isEqualTo(3),
                () -> assertThat(list.isEmpty()).isFalse(),
                () -> assertThat(list.count(Severity.HINT)).isOne(),
                () -> assertThat(list.count(Severity.WARNING)).isZero(),
                () -> assertThat(list.hasErrors()).isTrue(),
                () -> assertThat(list.errors()).extracting(value -> value.message().toPlainString())
                        .containsExactly("error", "bug"),
                () -> assertThat(list.toString()).isEqualTo("DiagnosticList[3 diagnostics, 2 errors]"));
    }

    @Test
    @DisplayName("code ids are distinct and retain first appearance order")
    void collectsOrderedCodeIds() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode first = space.declare("MC2004", Severity.ERROR, "first");
        final DiagnosticCode second = space.declare("MC3001", Severity.WARNING, "second");
        final DiagnosticList list = DiagnosticList.of(List.of(
                Diagnostic.builder(first, Message.text("a")).build(),
                Diagnostic.builder(second, Message.text("b")).build(),
                Diagnostic.builder(first, Message.text("c")).build(),
                diagnostic("none", Severity.INFO)));

        assertThat(list.codeIds()).containsExactly("MC2004", "MC3001");
    }

    @Test
    @DisplayName("filter and concat preserve encounter order")
    void transformsInOrder() {
        final Diagnostic hint = diagnostic("hint", Severity.HINT);
        final Diagnostic warning = diagnostic("warning", Severity.WARNING);
        final Diagnostic error = diagnostic("error", Severity.ERROR);
        final DiagnosticList filtered = DiagnosticList.of(List.of(hint, warning, error))
                .filter(value -> value.severity().isAtLeast(Severity.WARNING));
        final DiagnosticList combined = filtered.concat(DiagnosticList.of(List.of(hint)));

        assertAll(
                () -> assertThat(filtered.all()).containsExactly(warning, error),
                () -> assertThat(combined.all()).containsExactly(warning, error, hint),
                () -> assertThat(combined.stream()).containsExactly(warning, error, hint));
    }

    @Test
    @DisplayName("location sorting is stable and places locationless diagnostics last")
    void sortsByRawAnchorLocation() {
        final Diagnostic noLocationA = diagnostic("none-a", Severity.INFO);
        final Diagnostic unitOneLater = located("u1-5", Span.of(1, 5, 6));
        final Diagnostic unitZeroLonger = located("u0-2-4", Span.of(0, 2, 4));
        final Diagnostic unitZeroShorter = located("u0-2-3", Span.of(0, 2, 3));
        final Diagnostic sameLocationA = located("same-a", Span.of(0, 1, 2));
        final Diagnostic sameLocationB = located("same-b", Span.of(0, 1, 2));
        final Diagnostic noLocationB = diagnostic("none-b", Severity.INFO);
        final DiagnosticList sorted = DiagnosticList.of(List.of(
                noLocationA, unitOneLater, unitZeroLonger, sameLocationA, noLocationB,
                unitZeroShorter, sameLocationB)).sortedByLocation();

        assertThat(sorted.all()).extracting(value -> value.message().toPlainString()).containsExactly(
                "same-a", "same-b", "u0-2-3", "u0-2-4", "u1-5", "none-a", "none-b");
        assertThat(sorted.sortedByLocation()).isEqualTo(sorted);
    }

    @Test
    @DisplayName("empty is shared and structurally equal to an independently built empty list")
    void sharesEmptyValue() {
        assertAll(
                () -> assertThat(DiagnosticList.empty()).isSameAs(DiagnosticList.empty()),
                () -> assertThat(DiagnosticList.empty()).isEqualTo(DiagnosticList.of(List.of())),
                () -> assertThat(DiagnosticList.empty()).hasSameHashCodeAs(DiagnosticList.of(List.of())),
                () -> assertThat(DiagnosticList.empty().toString())
                        .isEqualTo("DiagnosticList[0 diagnostics, 0 errors]"));
    }

    @Test
    @DisplayName("list access and iteration are unmodifiable and bounds checked")
    void exposesUnmodifiableOrder() {
        final Diagnostic diagnostic = diagnostic("one", Severity.INFO);
        final DiagnosticList list = DiagnosticList.of(List.of(diagnostic));
        final Iterator<Diagnostic> iterator = list.iterator();
        assertThat(iterator.next()).isSameAs(diagnostic);

        assertAll(
                () -> assertThat(list.get(0)).isSameAs(diagnostic),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> list.get(1)),
                () -> assertThatThrownBy(iterator::remove).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> list.all().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("throwIfErrors converts errors but permits warnings")
    void throwsOnlyForErrors() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.sig", "abcdef"));
        final DiagnosticList warnings = DiagnosticList.of(List.of(
                Diagnostic.warning(unit.span(1, 2), "warning")));
        final DiagnosticList errors = DiagnosticList.of(List.of(
                Diagnostic.error(unit.span(1, 2), "error")));

        warnings.throwIfErrors(unit.map());
        assertThatThrownBy(() -> errors.throwIfErrors(unit.map()))
                .isInstanceOf(DiagnosticException.class)
                .hasMessage("input.sig:1:2: error: error");
    }

    @Test
    @DisplayName("null values and predicates are rejected")
    void rejectsNulls() {
        final List<Diagnostic> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticList.of(null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticList.of(withNull)),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticList.empty().count(null))
                        .withMessage("severity"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticList.empty().filter(null))
                        .withMessage("predicate"),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticList.empty().concat(null))
                        .withMessage("other"));
    }

    /**
     * Creates one locationless literal diagnostic.
     *
     * @param message the identifying message
     * @param severity the severity
     * @return a new diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final String message, @NotNull final Severity severity) {
        return Diagnostic.builder(severity, Message.text(message)).build();
    }

    /**
     * Creates one anchored informational diagnostic.
     *
     * @param message the identifying message
     * @param span the anchor span
     * @return a new diagnostic
     */
    @NotNull
    private static Diagnostic located(@NotNull final String message, @NotNull final Span span) {
        return Diagnostic.builder(Severity.INFO, Message.text(message)).label(Label.primary(span)).build();
    }
}
