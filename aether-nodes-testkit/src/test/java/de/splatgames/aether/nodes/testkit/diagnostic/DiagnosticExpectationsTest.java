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
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies parsed diagnostic matching, exhaustiveness and reports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticExpectationsTest {

    @Test
    @DisplayName("matches exact caret, empty, line, anywhere and explicit locations")
    void matchesEveryLocationShape() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
                alpha
                ^^^^^ error: one
                | warning: empty
                ~ bug: line
                ~? info: nowhere
                @1:1-1:6 hint: explicit
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final DiagnosticList actual = DiagnosticList.of(List.of(
                Diagnostic.error(unit.span(0, 5), "one"),
                Diagnostic.warning(unit.span(0, 0), "empty"),
                Diagnostic.builder(Severity.BUG, Message.text("line")).primary(unit.span(3, 4), null).build(),
                Diagnostic.builder(Severity.INFO, Message.text("nowhere")).build(),
                Diagnostic.builder(Severity.HINT, Message.text("explicit")).primary(unit.span(0, 5), null).build()));

        assertThatCode(() -> expected.assertMatches(actual, sources, unit.id())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("does not match a nonempty span whose code-point columns collapse")
    void rejectsSurrogateSplittingSpanForEmptyMarker() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("😀x\n| error: boom\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final DiagnosticList actual = DiagnosticList.of(List.of(Diagnostic.error(unit.span(0, 1), "boom")));

        assertThatThrownBy(() -> expected.assertMatches(actual, sources, unit.id()))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    @DisplayName("emits the literal bounded report for a missing error and unexpected warning")
    void emitsLiteralMismatchReport() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse(
                "port = eighty\n       ^^^^^^ error[PK0001]: expected an integer\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final DiagnosticList actual = DiagnosticList.of(List.of(
                Diagnostic.warning(unit.span(7, 13), "unknown value")));

        assertThatThrownBy(() -> expected.assertMatches(actual, sources, unit.id()))
                .isExactlyInstanceOf(AssertionError.class)
                .hasMessage("""
                        diagnostic expectations not met in /main
                        missing:
                          /main:1:8-1:14 error[PK0001] "expected an integer"
                        unexpected:
                          /main:1:8-1:14 warning "unknown value"
                        actual diagnostics:
                        /main:1:8-1:14: warning - "unknown value"
                        """);
    }

    @Test
    @DisplayName("ignores unmatched info until a top-level info expectation exists")
    void appliesInfoExhaustivenessOnlyAtTopLevel() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "x\n"));
        final Diagnostic info = Diagnostic.builder(Severity.INFO, Message.text("extra")).build();
        final DiagnosticExpectations noInfo = DiagnosticExpectations.parse("x\n");
        final DiagnosticExpectations withInfo = DiagnosticExpectations.parse("x\n~? info: wanted\n");

        assertThatCode(() -> noInfo.assertMatches(DiagnosticList.of(List.of(info)), sources, unit.id()))
                .doesNotThrowAnyException();
        assertThatThrownBy(() -> withInfo.assertMatches(DiagnosticList.of(List.of(info)), sources, unit.id()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("missing:")
                .hasMessageContaining("unexpected:");
    }

    @Test
    @DisplayName("compares children only when an expectation declares them")
    void comparesChildrenConditionally() {
        final DiagnosticExpectations constrained = DiagnosticExpectations.parse("""
                value
                ^^^^^ error: parent
                ~? note: detail
                """);
        final DiagnosticExpectations unconstrained = DiagnosticExpectations.parse("""
                value
                ^^^^^ error: parent
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", constrained.strippedText()));
        final Note note = Note.of(NoteKind.HELP, Message.text("detail here"),
                List.of(Label.secondary(unit.span(0, 2), "")));
        final Diagnostic actual = Diagnostic.builder(Severity.ERROR, Message.text("parent failure"))
                .primary(unit.span(0, 5), null).child(note).build();

        assertThatCode(() -> constrained.assertMatches(
                DiagnosticList.of(List.of(actual)), sources, unit.id())).doesNotThrowAnyException();
        assertThatCode(() -> unconstrained.assertMatches(
                DiagnosticList.of(List.of(actual)), sources, unit.id())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("leaves a child-mismatched actual available and reports both sides")
    void reportsChildMismatchOnBothSides() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
                value
                ^^^^^ error: parent
                ~? note: expected child
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final Diagnostic actual = Diagnostic.builder(Severity.ERROR, Message.text("parent"))
                .primary(unit.span(0, 5), null).note("different child").build();

        assertThatThrownBy(() -> expected.assertMatches(
                DiagnosticList.of(List.of(actual)), sources, unit.id()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("missing:")
                .hasMessageContaining("    note <none> \"expected child\"")
                .hasMessageContaining("unexpected:")
                .hasMessageContaining("    note <none> \"different child\"");
    }

    @Test
    @DisplayName("anywhere matches absent, invalid and other-unit locations")
    void anywhereMatchesEveryPlacement() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
                x
                ~? error: absent
                ~? error: invalid
                ~? error: other
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final SourceUnit other = sources.addRoot(SourceText.of("/other", "y"));
        final DiagnosticList actual = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("absent")).build(),
                Diagnostic.error(Span.of(unit.id(), 0, 999), "invalid"),
                Diagnostic.error(other.span(), "other")));

        assertThatCode(() -> expected.assertMatches(actual, sources, unit.id())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("rejects a unit with a different stripped text length")
    void rejectsDifferentCompiledTextLength() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("x\n^ error\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "longer\n"));

        assertThatIllegalArgumentException().isThrownBy(() ->
                expected.assertMatches(DiagnosticList.empty(), sources, unit.id()))
                .withMessageContaining("7").withMessageContaining("2");
    }

    @Test
    @DisplayName("produces a byte-identical failure report on repetition")
    void mismatchReportIsDeterministic() {
        final DiagnosticExpectations expected = DiagnosticExpectations.parse("x\n^ error: wanted\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
        final DiagnosticList actual = DiagnosticList.of(List.of(Diagnostic.warning(unit.span(0, 1), "actual")));

        final AssertionError first = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> expected.assertMatches(actual, sources, unit.id()));
        final AssertionError second = org.junit.jupiter.api.Assertions.assertThrows(AssertionError.class,
                () -> expected.assertMatches(actual, sources, unit.id()));

        assertThat(second.getMessage()).isEqualTo(first.getMessage());
    }
}
