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

import de.splatgames.aether.nodes.diagnostic.Severity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies annotated diagnostic grammar and lossless stripping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectationParserTest {

    @Test
    @DisplayName("parses the canonical caret expectation")
    void parsesCanonicalCaret() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse(
                "port = eighty\n       ^^^^^^ error[PK0001]: expected an integer\n");

        assertThat(parsed.strippedText()).isEqualTo("port = eighty\n");
        assertThat(parsed.expectations()).containsExactly(new DiagnosticExpectation(
                Severity.ERROR, "PK0001", "expected an integer", DiagnosticExpectation.Marker.CARETS,
                1, 8, 1, 14, java.util.List.of()));
    }

    @Test
    @DisplayName("preserves CRLF, lone carriage returns and a missing final terminator")
    void preservesPhysicalLineTerminators() {
        final DiagnosticExpectations crlf = DiagnosticExpectations.parse("a\r\n^ error\r\nb\r\n");
        final DiagnosticExpectations carriageReturn = DiagnosticExpectations.parse("a\r^ error\rb");
        final DiagnosticExpectations noFinalTerminator = DiagnosticExpectations.parse("a\n^ error");

        assertThat(crlf.strippedText()).isEqualTo("a\r\nb\r\n");
        assertThat(carriageReturn.strippedText()).isEqualTo("a\rb");
        assertThat(noFinalTerminator.strippedText()).isEqualTo("a\n");
    }

    @Test
    @DisplayName("quotes prefixes and counts them in code-point columns")
    void quotesPrefixesAndCountsColumns() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse(
                "😀value\n//- ^^ warning: wide\n^^ errors: source\n", "//- ");

        assertThat(parsed.strippedText()).isEqualTo("😀value\n^^ errors: source\n");
        assertThat(parsed.expectations().getFirst()).satisfies(expectation -> {
            assertThat(expectation.marker()).isEqualTo(DiagnosticExpectation.Marker.CARETS);
            assertThat(expectation.startColumn()).isEqualTo(5);
            assertThat(expectation.endColumn()).isEqualTo(7);
            assertThat(expectation.severity()).isEqualTo(Severity.WARNING);
        });
    }

    @Test
    @DisplayName("parses every location marker and severity spelling")
    void parsesMarkerAndSeverityGrammar() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse("""
                first
                ^ error
                | warning
                ~ bug
                ~? info
                @1:1-2:3 hint
                ~? note: detail
                ~? help: action
                """);

        assertThat(parsed.expectations()).hasSize(5);
        assertThat(parsed.expectations()).extracting(DiagnosticExpectation::severity)
                .containsExactly(Severity.ERROR, Severity.WARNING, Severity.BUG, Severity.INFO, Severity.HINT);
        assertThat(parsed.expectations()).extracting(DiagnosticExpectation::marker)
                .containsExactly(DiagnosticExpectation.Marker.CARETS, DiagnosticExpectation.Marker.EMPTY,
                        DiagnosticExpectation.Marker.LINE, DiagnosticExpectation.Marker.ANYWHERE,
                        DiagnosticExpectation.Marker.EXPLICIT);
        assertThat(parsed.expectations().get(4).children()).extracting(DiagnosticExpectation::severity)
                .containsExactly(Severity.INFO, Severity.HINT);
    }

    @Test
    @DisplayName("attaches consecutive note and help lines to the nearest diagnostic")
    void attachesChildrenToNearestDiagnostic() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse("""
                value
                ^ error: parent
                ~? note: first
                ~? help: second
                """);

        assertThat(parsed.expectations()).singleElement().satisfies(parent -> {
            assertThat(parent.messageSubstring()).isEqualTo("parent");
            assertThat(parent.children()).extracting(DiagnosticExpectation::messageSubstring)
                    .containsExactly("first", "second");
        });
    }

    @Test
    @DisplayName("rejects relative annotations before source and notes without a parent")
    void rejectsAnnotationsWithoutTargets() {
        assertThatIllegalArgumentException().isThrownBy(() -> DiagnosticExpectations.parse("^ error\n"))
                .withMessageContaining("line 1").withMessageContaining("before any source line");
        assertThatIllegalArgumentException().isThrownBy(() -> DiagnosticExpectations.parse("~? note: orphan\n"))
                .withMessageContaining("line 1").withMessageContaining("without a preceding");
    }

    @Test
    @DisplayName("parses colonless annotation tails as empty message expectations")
    void parsesColonlessAnnotationTailsAsEmptyMessages() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse("""
                a
                ~ warning of doom
                ^^ error handling is hard
                ^ error[AN0001] trailing
                """);

        assertThat(parsed.strippedText()).isEqualTo("a\n");
        assertThat(parsed.expectations()).extracting(DiagnosticExpectation::messageSubstring)
                .containsExactly("", "", "");
        assertThat(parsed.expectations()).extracting(DiagnosticExpectation::code)
                .containsExactly(null, null, "AN0001");
    }

    @Test
    @DisplayName("rejects malformed explicit coordinates and code brackets")
    void rejectsMalformedCoordinatesAndCodes() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                DiagnosticExpectations.parse("@0:1-1:2 error\n")).withMessageContaining("line 1");
        assertThatIllegalArgumentException().isThrownBy(() ->
                DiagnosticExpectations.parse("@2:1-1:1 error\n")).withMessageContaining("line 1");
        assertThatIllegalArgumentException().isThrownBy(() ->
                DiagnosticExpectations.parse("@99999999999:1-1:1 error\n")).withMessageContaining("line 1");
        assertThatIllegalArgumentException().isThrownBy(() ->
                DiagnosticExpectations.parse("~? error[]\n")).withMessageContaining("line 1");
    }

    @Test
    @DisplayName("accepts exactly the documented text and expectation limits")
    void acceptsExactParserLimits() {
        final String maximumText = "x".repeat(DiagnosticExpectations.MAX_TEXT_LENGTH);
        final String maximumExpectations = "source\n" + "~? error\n".repeat(
                DiagnosticExpectations.MAX_EXPECTATIONS);

        assertThat(DiagnosticExpectations.parse(maximumText).strippedText())
                .hasSize(DiagnosticExpectations.MAX_TEXT_LENGTH);
        assertThat(DiagnosticExpectations.parse(maximumExpectations).expectations())
                .hasSize(DiagnosticExpectations.MAX_EXPECTATIONS);
    }

    @Test
    @DisplayName("rejects one text character or expectation beyond the documented limits")
    void rejectsParserLimitOverflow() {
        final String tooLong = "x".repeat(DiagnosticExpectations.MAX_TEXT_LENGTH + 1);
        final String tooManyExpectations = "source\n" + "~? error\n".repeat(
                DiagnosticExpectations.MAX_EXPECTATIONS + 1);

        assertThatIllegalArgumentException().isThrownBy(() -> DiagnosticExpectations.parse(tooLong))
                .withMessageContaining(Integer.toString(DiagnosticExpectations.MAX_TEXT_LENGTH + 1))
                .withMessageContaining(Integer.toString(DiagnosticExpectations.MAX_TEXT_LENGTH));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> DiagnosticExpectations.parse(tooManyExpectations));
    }

    @Test
    @DisplayName("accepts empty annotated text")
    void acceptsEmptyText() {
        final DiagnosticExpectations parsed = DiagnosticExpectations.parse("");

        assertThat(parsed.strippedText()).isEmpty();
        assertThat(parsed.expectations()).isEmpty();
        assertThat(parsed).hasToString("DiagnosticExpectations[expectations=0, textLength=0]");
    }
}
