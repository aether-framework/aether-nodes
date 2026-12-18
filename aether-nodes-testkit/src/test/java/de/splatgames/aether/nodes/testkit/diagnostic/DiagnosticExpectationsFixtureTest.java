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
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies fixture diagnostic matching across files and repeated inclusions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticExpectationsFixtureTest {

    @Test
    @DisplayName("matches a single caret to a one-unit or empty anchor")
    void singleCaretAlsoMatchesEmptyAnchor() {
        final Fixture fixture = Fixture.parse("abc\n^ error: failure\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
        final Diagnostic oneUnit = Diagnostic.error(unit.span(0, 1), "failure");
        final Diagnostic empty = Diagnostic.error(unit.span(0, 0), "failure");

        assertThatCode(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(oneUnit)))).doesNotThrowAnyException();
        assertThatCode(() -> DiagnosticExpectations.assertMatches(
                fixture.single(), sources, DiagnosticList.of(List.of(empty)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("keeps a two-caret fixture annotation exact")
    void twoCaretsRemainExact() {
        final Fixture fixture = Fixture.parse("abc\n^^ error: failure\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
        final Diagnostic empty = Diagnostic.error(unit.span(0, 0), "failure");

        assertThatThrownBy(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(empty))))
                .isInstanceOf(AssertionError.class).hasMessageContaining("missing:");
    }

    @Test
    @DisplayName("matches a whole-line annotation by anchor start")
    void wholeLineMatchesSpanningAnchor() {
        final Fixture fixture = Fixture.parse("abc\ndef\n~^^ error: crosses\n");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
        final Diagnostic spanning = Diagnostic.error(unit.span(1, 5), "crosses lines");

        assertThatCode(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(spanning)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("ignores feature annotations without breaking the note chain")
    void featureAnnotationDoesNotBreakChildAttachment() {
        final Fixture fixture = Fixture.parse("""
                abc
                ^ error: parent
                ^ def
                ~? note: child
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("parent"))
                .primary(unit.span(0, 1), null).note("child detail").build();

        assertThatCode(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(diagnostic)))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("reports a severity-bearing fixture file with no live unit")
    void reportsMissingSourceUnit() {
        final Fixture fixture = Fixture.parse("abc\n^ error: failure\n");
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("/other", "abc\n"));

        assertThatThrownBy(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.empty()))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("no source unit named \"/main\"")
                .hasMessageContaining("/other");
    }

    @Test
    @DisplayName("rejects fixture source compiled with its annotation text still present")
    void rejectsAnnotatedFixtureText() {
        final Fixture fixture = Fixture.parse("abc\n^ error: failure\n");
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("/main", "abc\n^ error: failure\n"));

        assertThatThrownBy(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("source unit /main text length 21 differs from fixture text length 4");
    }

    @Test
    @DisplayName("lets one fixture file own both occurrences of a repeated include")
    void matchesRepeatedIncludesByName() {
        final Fixture fixture = Fixture.parse("""
                //- /lib.h
                x
                ^ error: first
                ^ error: second
                """);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("/main", "ab"));
        final SourceText includedText = SourceText.of("/lib.h", fixture.single().text());
        final ResourceId resource = ResourceId.virtual("lib.h");
        final SourceUnit first = sources.addIncluded(root.span(0, 0), includedText, resource);
        final SourceUnit second = sources.addIncluded(root.span(1, 1), includedText, resource);
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.error(first.span(0, 1), "first"),
                Diagnostic.error(second.span(0, 1), "second")));

        assertThatCode(() -> DiagnosticExpectations.assertMatches(fixture, sources, diagnostics))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("lets an unlocated annotation claim a locationless diagnostic across files")
    void unlocatedAnnotationUsesGlobalPool() {
        final Fixture fixture = Fixture.parse("""
                //- /a
                a
                //- /b
                b
                ~? error: global
                """);
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("/a", fixture.file("/a").text()));
        sources.addRoot(SourceText.of("/b", fixture.file("/b").text()));
        final Diagnostic locationless = Diagnostic.builder(Severity.ERROR, Message.text("global failure")).build();

        assertThatCode(() -> DiagnosticExpectations.assertMatches(
                fixture, sources, DiagnosticList.of(List.of(locationless)))).doesNotThrowAnyException();
    }
}
