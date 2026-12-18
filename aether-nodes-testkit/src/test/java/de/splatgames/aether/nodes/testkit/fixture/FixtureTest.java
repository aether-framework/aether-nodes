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

package de.splatgames.aether.nodes.testkit.fixture;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixture parsing, annotation locations, virtual files, cursors and malformed-markup totality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixtureTest {

    @Test
    @DisplayName("a diagnostic caret at the source end becomes an empty range")
    void parsesDiagnosticExample() {
        final Fixture fixture = Fixture.parse("""
                port =
                      ^ error[AN0200]: expected a value
                """);
        final FixtureAnnotation annotation = fixture.single().annotations().getFirst();

        assertAll(
                () -> assertThat(fixture.single().text()).isEqualTo("port =\n"),
                () -> assertThat(annotation.path()).isEqualTo("/main"),
                () -> assertThat(annotation.range()).isEqualTo(TextRange.of(6, 6)),
                () -> assertThat(annotation.fixtureLine()).isEqualTo(2),
                () -> assertThat(annotation.tag()).isEqualTo("error"),
                () -> assertThat(annotation.code()).isEqualTo("AN0200"),
                () -> assertThat(annotation.payload()).isEqualTo("expected a value"),
                () -> assertThat(annotation.isSeverity()).isTrue());
    }

    @Test
    @DisplayName("multi-file headers preserve file order metadata and feature annotations")
    void parsesMultiFileExample() {
        final Fixture fixture = Fixture.parse("""
                //- /a.txt kind:value
                x = 1
                  ^^^ def
                //- /b.txt
                y
                """);
        final FixtureAnnotation annotation = fixture.file("/a.txt").annotations().getFirst();

        assertAll(
                () -> assertThat(fixture.files()).extracting(FixtureFile::path)
                        .containsExactly("/a.txt", "/b.txt"),
                () -> assertThat(fixture.file("/a.txt").text()).isEqualTo("x = 1\n"),
                () -> assertThat(fixture.file("/a.txt").metadata()).containsExactlyEntriesOf(
                        java.util.Map.of("kind", "value")),
                () -> assertThat(annotation.range()).isEqualTo(TextRange.of(2, 5)),
                () -> assertThat(annotation.tag()).isEqualTo("def"),
                () -> assertThat(annotation.code()).isNull(),
                () -> assertThat(annotation.payload()).isEmpty(),
                () -> assertThat(annotation.fixtureLine()).isEqualTo(3),
                () -> assertThat(fixture.file("/b.txt").text()).isEqualTo("y\n"));
    }

    @Test
    @DisplayName("relative unknown and explicit markers resolve within the current stripped file")
    void resolvesAllLocationForms() {
        final Fixture fixture = Fixture.parse("""
                a
                b
                 ~^^ note: first
                 ~? help: nowhere
                 ~@1:1..2:2 ref
                """);

        assertThat(fixture.single().annotations()).extracting(FixtureAnnotation::range)
                .containsExactly(TextRange.of(0, 1), null, TextRange.of(0, 3));
    }

    @Test
    @DisplayName("empty and line-feed-only fixtures preserve exact source-line endings")
    void preservesEmptyLineShapes() {
        final Fixture empty = Fixture.parse("");
        final Fixture oneLineFeed = Fixture.parse("\n");
        final Fixture withoutFinalLineFeed = Fixture.parse("x");
        final Fixture withFinalLineFeed = Fixture.parse("x\n");
        final Fixture endingInAnnotation = Fixture.parse("x\n^ note");

        assertAll(
                () -> assertThat(empty.files()).hasSize(1),
                () -> assertThat(empty.single().text()).isEmpty(),
                () -> assertThat(oneLineFeed.single().text()).isEqualTo("\n"),
                () -> assertThat(withoutFinalLineFeed.single().text()).isEqualTo("x"),
                () -> assertThat(withFinalLineFeed.single().text()).isEqualTo("x\n"),
                () -> assertThat(endingInAnnotation.single().text()).isEqualTo("x\n"));
    }

    @Test
    @DisplayName("caret columns count tabs carriage returns and UTF-16 surrogate code units literally")
    void caretColumnsUseUtf16PhysicalColumns() {
        final Fixture tab = Fixture.parse("\tab\n ^ def");
        final Fixture carriage = Fixture.parse("a\rb\n  ^ def");
        final Fixture surrogate = Fixture.parse("𐐀x\n ^ def");

        assertAll(
                () -> assertThat(tab.single().annotations().getFirst().range()).isEqualTo(TextRange.of(1, 2)),
                () -> assertThat(carriage.single().annotations().getFirst().range()).isEqualTo(TextRange.of(2, 3)),
                () -> assertThat(surrogate.single().annotations().getFirst().range()).isEqualTo(TextRange.of(1, 2)),
                () -> assertThat(surrogate.single().text()).isEqualTo("𐐀x\n"));
    }

    @Test
    @DisplayName("caret columns align with visible source after cursor markers are removed")
    void caretColumnsSkipCursorMarkers() {
        final Fixture fixture = Fixture.parse("a$0bc\n   ^ def");

        assertAll(
                () -> assertThat(fixture.single().text()).isEqualTo("abc\n"),
                () -> assertThat(fixture.single().cursorOffset()).isEqualTo(1),
                () -> assertThat(fixture.single().annotations().getFirst().range()).isEqualTo(TextRange.of(1, 2)));
    }

    @Test
    @DisplayName("explicit columns accept the insertion point after content and reject one beyond it")
    void validatesExplicitColumnsAtFileClose() {
        final Fixture valid = Fixture.parse("abcdef\n~@1:7..1:7 ref");

        assertAll(
                () -> assertThat(valid.single().annotations().getFirst().range()).isEqualTo(TextRange.of(6, 6)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("abcdef\n~@1:8..1:8 ref"))
                        .withMessageContaining("fixture line 2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\nb\n~@2:2..1:2 ref"))
                        .withMessageContaining("ends before"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\nb\n~@3:1..3:1 ref"))
                        .withMessageContaining("fixture line 3"));
    }

    @Test
    @DisplayName("caret and relative markers never cross a file header")
    void markersStayWithinCurrentFile() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("^ error: first"))
                        .withMessageContaining("fixture line 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\n//- /next\n~^ note"))
                        .withMessageContaining("fixture line 3"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\n  ^^ def"))
                        .withMessageContaining("exceeds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\n  ^ def"))
                        .withMessageContaining("exceeds"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\n~", "a\n~x def", "a\n~@ def", "a\n~@1:1 def", "a\n^^^"})
    @DisplayName("malformed marker lines fail with their physical line")
    void rejectsMalformedMarkers(@NotNull final String text) {
        assertThatIllegalArgumentException().isThrownBy(() -> Fixture.parse(text)).withMessageContaining("line 2");
    }

    @Test
    @DisplayName("tag grammar distinguishes severity annotations from feature annotations")
    void parsesTagGrammarAndPayload() {
        final Fixture fixture = Fixture.parse("""
                abc
                ^ error[AN0200]: has  two spaces
                ^ error:
                ^ def
                """);

        assertAll(
                () -> assertThat(fixture.single().annotations()).extracting(FixtureAnnotation::tag)
                        .containsExactly("error", "error", "def"),
                () -> assertThat(fixture.single().annotations()).extracting(FixtureAnnotation::code)
                        .containsExactly("AN0200", null, null),
                () -> assertThat(fixture.single().annotations()).extracting(FixtureAnnotation::payload)
                        .containsExactly("has  two spaces", "", ""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\n^ oops: x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse("a\n^ def[AN0200]")));
    }

    @Test
    @DisplayName("an annotation prefix distinguishes marker-looking source and contributes to caret columns")
    void honorsAnnotationPrefix() {
        final FixtureSyntax syntax = FixtureSyntax.defaults().withAnnotationPrefix(";");
        final Fixture source = Fixture.parse("^ ordinary", syntax);
        final Fixture annotated = Fixture.parse("abcdefg\n;     ^ error: x", syntax);
        final Fixture comment = Fixture.parse("// a comment", syntax.withAnnotationPrefix("//"));

        assertAll(
                () -> assertThat(source.single().text()).isEqualTo("^ ordinary"),
                () -> assertThat(annotated.single().annotations().getFirst().range())
                        .isEqualTo(TextRange.of(6, 7)),
                () -> assertThat(comment.single().text()).isEqualTo("// a comment"));
    }

    @Test
    @DisplayName("headers validate paths metadata and deterministic default-file placement")
    void validatesHeadersAndDefaultFile() {
        final Fixture leading = Fixture.parse("before\n//- /other z:last a:first empty: colon:v:w\nafter");
        final Fixture customDefault = Fixture.parse("x", FixtureSyntax.defaults().withDefaultFile("/entry"));

        assertAll(
                () -> assertThat(leading.files()).extracting(FixtureFile::path)
                        .containsExactly("/main", "/other"),
                () -> assertThat(List.copyOf(leading.file("/other").metadata().keySet()))
                        .containsExactly("a", "colon", "empty", "z"),
                () -> assertThat(leading.file("/other").metadata().get("colon")).isEqualTo("v:w"),
                () -> assertThat(customDefault.single().path()).isEqualTo("/entry"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Fixture.parse("//-")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Fixture.parse("//- /x broken")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> Fixture.parse("//- /x k:1 k:2")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> Fixture.parse("//- /x\na\n//- /x\nb"))
                        .withMessageContaining("first declared"));
    }

    @Test
    @DisplayName("cursor access distinguishes one cursor a same-file selection and invalid counts")
    void exposesCursorsAndSelections() {
        final Fixture one = Fixture.parse("a$0b");
        final Fixture two = Fixture.parse("a$0bc$0d");
        final Fixture adjacent = Fixture.parse("$0$0");
        final Fixture differentFiles = Fixture.parse("//- /a\n$0a\n//- /b\n$0b");
        final Fixture three = Fixture.parse("$0a$0b$0");

        assertAll(
                () -> assertThat(one.cursor()).isEqualTo(new FixturePosition("/main", 1)),
                () -> assertThat(two.selection()).isEqualTo(
                        new FixtureSelection("/main", TextRange.of(1, 3))),
                () -> assertThat(two.single().cursorOffset()).isEqualTo(1),
                () -> assertThat(adjacent.selection().range()).isEqualTo(TextRange.empty(0)),
                () -> assertThatIllegalStateException().isThrownBy(differentFiles::cursor),
                () -> assertThatIllegalStateException().isThrownBy(differentFiles::selection),
                () -> assertThatIllegalStateException().isThrownBy(three::cursor),
                () -> assertThatIllegalStateException().isThrownBy(three::selection),
                () -> assertThat(Fixture.parse("a\n^ note: $0").single().cursorOffset()).isEqualTo(-1));
    }

    @Test
    @DisplayName("custom cursors leave the default marker as ordinary source text")
    void honorsCustomCursor() {
        final Fixture fixture = Fixture.parse("$0a|b", FixtureSyntax.defaults().withCursor("|"));

        assertAll(
                () -> assertThat(fixture.single().text()).isEqualTo("$0ab"),
                () -> assertThat(fixture.cursor().offset()).isEqualTo(3));
    }

    @Test
    @DisplayName("lookup cardinality and tag aggregation report their misuse")
    void validatesFixtureAccessors() {
        final Fixture fixture = Fixture.parse("//- /a\na\n^ note\n//- /b\nb\n^ note");

        assertAll(
                () -> assertThat(fixture.annotations("note")).hasSize(2),
                () -> assertThatNullPointerException().isThrownBy(() -> fixture.file(null)).withMessage("path"),
                () -> assertThatNullPointerException().isThrownBy(() -> fixture.annotations(null)).withMessage("tag"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> fixture.file("/missing"))
                        .withMessageContaining("[/a, /b]"),
                () -> assertThatIllegalStateException().isThrownBy(fixture::single));
    }

    @Test
    @DisplayName("the fixture text limit accepts the boundary and rejects one code unit more")
    void enforcesTextLimit() {
        final String atLimit = "x".repeat(Fixture.MAX_TEXT_LENGTH);

        assertAll(
                () -> assertThat(Fixture.parse(atLimit).single().text()).hasSize(Fixture.MAX_TEXT_LENGTH),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Fixture.parse(atLimit + 'x'))
                        .withMessageContaining(Integer.toString(Fixture.MAX_TEXT_LENGTH)));
    }

    @Test
    @DisplayName("parse rejects null and rendering omits source text")
    void validatesTopLevelArgumentsAndRendering() {
        final Fixture fixture = Fixture.parse("secret$0");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Fixture.parse(null)).withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Fixture.parse("", null)).withMessage("syntax"),
                () -> assertThat(fixture.toString()).isEqualTo("Fixture[files=1, annotations=0, cursors=1]"),
                () -> assertThat(fixture.toString()).doesNotContain("secret"));
    }

    @FuzzTest
    @DisplayName("arbitrary fixture text returns a range-consistent fixture or a markup failure")
    void parseIsTotal(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();

        verifyTotalParse(text, FixtureSyntax.defaults());
        verifyTotalParse(text, FixtureSyntax.defaults().withAnnotationPrefix(";"));
    }

    /**
     * Checks range, cursor and path invariants for one syntax while accepting documented markup failures.
     *
     * @param text arbitrary fixture text
     * @param syntax syntax under test
     */
    private static void verifyTotalParse(@NotNull final String text, @NotNull final FixtureSyntax syntax) {
        try {
            final Fixture fixture = Fixture.parse(text, syntax);
            final Set<String> paths = new HashSet<>();
            for (final FixtureFile file : fixture.files()) {
                assertThat(paths.add(file.path())).isTrue();
                assertThat(file.cursorOffset()).isBetween(-1, file.text().length());
                for (final FixtureAnnotation annotation : file.annotations()) {
                    if (annotation.range() != null) {
                        assertThat(annotation.range().start()).isBetween(0, file.text().length());
                        assertThat(annotation.range().end())
                                .isBetween(annotation.range().start(), file.text().length());
                    }
                }
            }
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).isNotNull();
        }
    }
}
