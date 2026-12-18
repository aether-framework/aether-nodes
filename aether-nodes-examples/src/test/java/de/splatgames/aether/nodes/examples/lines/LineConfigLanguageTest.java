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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.Expect;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticExpectations;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies line-language trees, recovery, diagnostics, statuses, restart data and record replay.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineConfigLanguageTest {

    @Test
    @DisplayName("a section entry contains a glued shift whose right addition binds tighter")
    void sectionWithGluedShift() {
        final String input = "[s]\nport = ${a >> 2 + 1} x\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        Expect.expect("""
                FILE@0..27
                  SECTION@0..27
                    HEADER@0..4
                      L_BRACKET@0..1 "["
                      KEY@1..2 "s"
                      R_BRACKET@2..3 "]"
                      NEWLINE@3..4 "\\n"
                    ENTRY@4..27
                      KEY@4..8 "port"
                      WHITESPACE@8..9 " "
                      EQ@9..10 "="
                      WHITESPACE@10..11 " "
                      VALUE@11..27
                        INTERPOLATION@11..25
                          DOLLAR_BRACE@11..13 "${"
                          BINARY@13..23
                            LITERAL@13..15
                              KEY@13..14 "a"
                              WHITESPACE@14..15 " "
                            SHR@15..17 ">>"
                            WHITESPACE@17..18 " "
                            BINARY@18..23
                              LITERAL@18..20
                                NUMBER@18..19 "2"
                                WHITESPACE@19..20 " "
                              PLUS@20..21 "+"
                              WHITESPACE@21..22 " "
                              LITERAL@22..23
                                NUMBER@22..23 "1"
                          R_BRACE@23..24 "}"
                          WHITESPACE@24..25 " "
                        TEXT@25..26 "x"
                        NEWLINE@26..27 "\\n"
                  EOF@27..27 ""
                """).assertMatches(Dumps.parse(result));
        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("CRLF separates two entries and remains lossless")
    void crLfIsOneLineEnding() {
        final String input = "a = x\r\nb = y";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertEquals(2, occurrences(Dumps.parse(result), "ENTRY@")),
                () -> assertTrue(Dumps.parse(result).contains("NEWLINE@5..7 \"\\r\\n\"")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a lone carriage return exits value mode before the next entry")
    void loneCrEndsValueMode() {
        final String input = "a = x\rb = y";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertEquals(2, occurrences(Dumps.parse(result), "ENTRY@")),
                () -> assertTrue(Dumps.parse(result).contains("NEWLINE@5..6 \"\\r\"")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a comment before CRLF excludes the carriage return from its token")
    void commentStopsBeforeCrLf() {
        final String input = "# c\r\na = 1";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final String dump = Dumps.parse(result);

        assertAll(
                () -> assertTrue(dump.contains("COMMENT@0..3 \"# c\"")),
                () -> assertTrue(dump.contains("NEWLINE@3..5 \"\\r\\n\"")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("an inline entry is retained and reports LN0003 over its key")
    void entryMustStartItsOwnLine() {
        final String input = "[s] a = 1\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("LN0003"), codes(result)),
                () -> assertEquals(4, primary(result, 0).start()),
                () -> assertEquals(5, primary(result, 0).end()),
                () -> assertTrue(Dumps.parse(result).contains("ENTRY@4..10")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("empty interpolations with and without trivia report LN0001 over both delimiters")
    void emptyInterpolationReportsOwnCode() {
        final LanguageResult<SyntaxTree> compact = LineConfigLanguage.parse("<input>", "a = ${}");
        final LanguageResult<SyntaxTree> spaced = LineConfigLanguage.parse("<input>", "a = ${ }");

        assertAll(
                () -> assertEquals(List.of("LN0001"), codes(compact)),
                () -> assertEquals(Span.of(0, 4, 7), primary(compact, 0)),
                () -> assertEquals(List.of("LN0001"), codes(spaced)),
                () -> assertEquals(Span.of(0, 4, 8), primary(spaced, 0)),
                () -> assertLossless("a = ${}", compact),
                () -> assertLossless("a = ${ }", spaced));
    }

    @Test
    @DisplayName("a newline terminates interpolation mode, reports two diagnostics and preserves the next section")
    void newlineTerminatesInterpolation() {
        final String input = "x = ${1 +\n[s]\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0101", "AN0200"), codes(result)),
                () -> assertEquals(Span.of(0, 9, 9), primary(result, 0)),
                () -> assertEquals(Span.of(0, 9, 9), primary(result, 1)),
                () -> assertTrue(Dumps.parse(result).contains("SECTION@10..14")),
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("an unmatched closing bracket does not prevent later entries and sections from parsing")
    void unmatchedClosingBracketDoesNotEndFileRecovery() {
        final String input = "a = 1\n]\nb = 2\n[t]\nc = 3\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final List<LineAst.Entry> entries = topLevelEntries(document);
        final List<LineAst.Section> sections = topLevelSections(document);

        assertAll(
                () -> assertEquals(List.of("a", "b"), entries.stream().map(LineAst.Entry::key).toList()),
                () -> assertEquals(List.of("1", "2"), entries.stream().map(LineAst.Entry::value).toList()),
                () -> assertEquals(1, sections.size()),
                () -> assertEquals("t", sections.getFirst().name()),
                () -> assertEquals(List.of("c"), sections.getFirst().entries().stream()
                        .map(LineAst.Entry::key).toList()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("an unmatched interpolation parenthesis does not prevent later entries and sections from parsing")
    void unmatchedInterpolationParenthesisDoesNotEndFileRecovery() {
        final String input = "a = ${1)}\nb = 2\n[t]\nc = 3\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final List<LineAst.Entry> entries = topLevelEntries(document);
        final List<LineAst.Section> sections = topLevelSections(document);

        assertAll(
                () -> assertEquals(List.of("a", "b"), entries.stream().map(LineAst.Entry::key).toList()),
                () -> assertEquals("2", entries.getLast().value()),
                () -> assertEquals(1, sections.size()),
                () -> assertEquals("t", sections.getFirst().name()),
                () -> assertEquals(List.of("c"), sections.getFirst().entries().stream()
                        .map(LineAst.Entry::key).toList()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a key after an unterminated interpolation remains a following entry")
    void newlineBeforeKeyTerminatesInterpolationExpression() {
        final String input = "x = ${1 +\nb = 2\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final List<LineAst.Entry> entries = topLevelEntries(document);

        assertAll(
                () -> assertEquals(List.of("AN0101", "AN0200"), codes(result)),
                () -> assertEquals(List.of("x", "b"), entries.stream().map(LineAst.Entry::key).toList()),
                () -> assertEquals("2", entries.getLast().value()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a key inside malformed interpolation does not become an entry or duplicate")
    void malformedInterpolationDoesNotCreatePhantomEntry() {
        final String input = "a = ${1 2 b}\nb = 1\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final List<LineAst.Entry> entries = topLevelEntries(document);

        assertAll(
                () -> assertEquals(List.of("AN0200"), codes(result)),
                () -> assertEquals(List.of("a", "b"), entries.stream().map(LineAst.Entry::key).toList()),
                () -> assertEquals("1", entries.getLast().value()),
                () -> assertFalse(codes(result).contains("LN0002")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("an interpolation ending at EOF is incomplete and asks the REPL for another line")
    void eofInsideInterpolationIsIncomplete() {
        final String input = "a = ${1 +";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0200"), codes(result)),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals("...", LineConfigLanguage.prompt(input)),
                () -> assertLossless(input, result));
    }

    @ParameterizedTest(name = "depth {0}")
    @ValueSource(ints = {51, 511})
    @DisplayName("deep unclosed interpolation parentheses remain ordinary incomplete input")
    void deepUnclosedInterpolationIsIncomplete(final int depth) {
        final String input = "a = ${" + "(".repeat(depth) + "1";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0200"), codes(result)),
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("unclosed interpolation beyond available grammar nesting reports only AN0202")
    void unclosedInterpolationPastNestingLimitStaysBounded() {
        final String input = "a = ${" + "(".repeat(512) + "1";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0202"), codes(result)),
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("interpolation recovery suppresses a missing parenthesis and resumes at the next section")
    void interpolationRecoversAtClosingBrace() {
        final String input = "a = ${ (1 + }\n[s]\nb = 1\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0200"), codes(result)),
                () -> assertEquals(11, primary(result, 0).start()),
                () -> assertTrue(Dumps.parse(result).contains("SECTION@14..24")),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a malformed line remains inside its section and later entries stay in that section")
    void malformedSectionLineDoesNotEndTheSection() {
        final String input = "[s]\na = 1\n= 3\nb = 2\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final LineAst.Section section = assertInstanceOf(LineAst.Section.class, document.items().getFirst());
        final LineAst.Entry first = section.entries().getFirst();
        final LineAst.Entry second = section.entries().getLast();

        assertAll(
                () -> assertTrue(Dumps.parse(result).contains("SECTION@0..20")),
                () -> assertTrue(Dumps.parse(result).contains("    ENTRY@14..20")),
                () -> assertEquals(1, document.items().size()),
                () -> assertEquals("s", section.name()),
                () -> assertEquals("a", first.key()),
                () -> assertEquals("b", second.key()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a duplicate key after a malformed section line remains scoped to that section")
    void duplicateKeyAfterMalformedSectionLineRemainsInSection() {
        final String input = "[s]\na = 1\n= 3\na = 2\n";
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst(input));
        final LineAst.Section section = assertInstanceOf(LineAst.Section.class, document.items().getFirst());

        assertAll(
                () -> assertEquals(1, document.items().size()),
                () -> assertEquals(2, section.entries().size()),
                () -> assertEquals("a", section.entries().getLast().key()),
                () -> assertTrue(codes(LineConfigLanguage.parse("<input>", input)).contains("LN0002")));
    }

    @Test
    @DisplayName("only adjacent greater-than tokens form the glued shift operator")
    void shiftRequiresJointTokens() {
        final String gluedInput = "a = ${1 >> 2}";
        final String spacedInput = "a = ${1 > > 2}";
        final LanguageResult<SyntaxTree> glued = LineConfigLanguage.parse("<input>", gluedInput);
        final LanguageResult<SyntaxTree> spaced = LineConfigLanguage.parse("<input>", spacedInput);

        assertAll(
                () -> assertTrue(Dumps.parse(glued).contains("SHR@8..10 \">>\"")),
                () -> assertFalse(glued.hasErrors()),
                () -> assertEquals(List.of("AN0200"), codes(spaced)),
                () -> assertEquals(7, primary(spaced, 0).start()),
                () -> assertLossless(gluedInput, glued),
                () -> assertLossless(spacedInput, spaced));
    }

    @Test
    @DisplayName("duplicate keys warn only within one exact section scope")
    void duplicateKeysAreScoped() {
        final String duplicateInput = "a = 1\na = 2\n";
        final LanguageResult<SyntaxTree> duplicate = LineConfigLanguage.parse("<input>", duplicateInput);
        final LanguageResult<SyntaxTree> sections = LineConfigLanguage.parse(
                "<input>", "[a]\nx = 1\n[b]\nx = 2\n");
        final LanguageResult<SyntaxTree> topThenSection = LineConfigLanguage.parse(
                "<input>", "a = 1\n[s]\na = 2\n");

        assertAll(
                () -> assertEquals(List.of("LN0002"), codes(duplicate)),
                () -> assertEquals(
                        "key `a` is already defined in this scope",
                        duplicate.diagnostics().get(0).message().toPlainString()),
                () -> assertFalse(duplicate.hasErrors()),
                () -> assertEquals(InputStatus.COMPLETE, duplicate.status()),
                () -> assertEquals(6, primary(duplicate, 0).start()),
                () -> assertEquals(List.of(), codes(sections)),
                () -> assertEquals(List.of(), codes(topThenSection)),
                () -> assertLossless(duplicateInput, duplicate));
    }

    @Test
    @DisplayName("empty and spaced values produce normalized record values without diagnostics")
    void valuesMayBeEmptyOrContainSpaces() {
        final LineAst.Document empty = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst("a =\n"));
        final LineAst.Document words = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst("a = hello world"));
        final LineAst.Entry emptyEntry = assertInstanceOf(LineAst.Entry.class, empty.items().getFirst());
        final LineAst.Entry wordsEntry = assertInstanceOf(LineAst.Entry.class, words.items().getFirst());

        assertAll(
                () -> assertEquals("", emptyEntry.value()),
                () -> assertEquals("hello world", wordsEntry.value()),
                () -> assertFalse(LineConfigLanguage.parse("<input>", "a =\n").hasErrors()));
    }

    @Test
    @DisplayName("a token that cannot start a file item is wrapped in an error node")
    void unexpectedFileTokenReportsAn0201() {
        final String input = "= 3\n";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0201"), codes(result)),
                () -> assertTrue(Dumps.parse(result).contains("ERROR@0..2")),
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("empty and trivia-only files have EMPTY status and remain lossless")
    void triviaOnlyInputIsEmpty() {
        final List<String> inputs = List.of("", "\n", "# only\n", " ");

        for (final String input : inputs) {
            final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);
            assertAll(
                    () -> assertEquals(InputStatus.EMPTY, result.status()),
                    () -> assertEquals(List.of(), codes(result)),
                    () -> assertLossless(input, result));
        }
    }

    @Test
    @DisplayName("an interpolation opener at line start remains ordinary malformed line text")
    void interpolationDoesNotOpenAtLineStart() {
        final String input = "${";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0100", "AN0100", "AN0201"), codes(result)),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("deep balanced interpolation nesting reports AN0202 once and remains lossless")
    void deepBalancedInterpolationIsBounded() {
        final String input = "a = ${" + "(".repeat(600) + "1" + ")".repeat(600) + "}\nb = 2";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0202"), codes(result)),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a non-ASCII key reports lexer and file-item diagnostics without losing text")
    void nonAsciiKeyIsRejected() {
        final String input = "ä = 1";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals(List.of("AN0100", "AN0201"), codes(result)),
                () -> assertEquals(Span.of(0, 0, 1), primary(result, 0)),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("a leading BOM in string input is an ordinary unexpected character")
    void stringBomIsNotStripped() {
        final String input = "\uFEFFa = 1";
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("<input>", input);

        assertAll(
                () -> assertEquals("AN0100", codes(result).getFirst()),
                () -> assertLossless(input, result));
    }

    @Test
    @DisplayName("editor tokenization records base states at line starts and nested states inside values")
    void restartData() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("editor.lines", "a = ${1}\nb = 2"));
        final ModeTable states = ModeTable.create(LineLexer.BASE);
        final TokenBuffer tokens = LineConfigLanguage.tokenizeForEditor(unit, states);
        final int secondLine = tokenIndex(tokens, "b");
        final int number = tokenIndex(tokens, "1");

        assertAll(
                () -> assertEquals(0, tokens.state(0)),
                () -> assertEquals(0, tokens.state(secondLine)),
                () -> assertTrue(tokens.state(number) > 0),
                () -> assertTrue(states.size() > 1));
    }

    @Test
    @DisplayName("record replay produces entries, sections, normalized values and literal spans")
    void recordAst() {
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class,
                LineConfigLanguage.parseAst("a = 1\n[s]\nb = hello world\n"));
        final LineAst.Entry first = assertInstanceOf(LineAst.Entry.class, document.items().get(0));
        final LineAst.Section section = assertInstanceOf(LineAst.Section.class, document.items().get(1));
        final LineAst.Entry second = section.entries().getFirst();

        assertAll(
                () -> assertEquals("a", first.key()),
                () -> assertEquals("1", first.value()),
                () -> assertEquals(Span.of(0, 0, 5), first.span()),
                () -> assertEquals("s", section.name()),
                () -> assertEquals("b", second.key()),
                () -> assertEquals("hello world", second.value()),
                () -> assertEquals(Span.of(0, 10, 25), second.span()));
    }

    @Test
    @DisplayName("record replay returns a partial section and entry for malformed input")
    void recordAstWithErrors() {
        final LineAst.Document document = assertInstanceOf(
                LineAst.Document.class, LineConfigLanguage.parseAst("[s\na = 1"));
        final LineAst.Section section = assertInstanceOf(LineAst.Section.class, document.items().getFirst());

        assertAll(
                () -> assertEquals("s", section.name()),
                () -> assertEquals(1, section.entries().size()),
                () -> assertEquals("a", section.entries().getFirst().key()));
    }

    @Test
    @DisplayName("prompt decisions distinguish complete, incomplete, invalid and empty input")
    void promptDecisions() {
        assertAll(
                () -> assertEquals("ok", LineConfigLanguage.prompt("a = 1")),
                () -> assertEquals("...", LineConfigLanguage.prompt("a = ${1 +")),
                () -> assertEquals("error", LineConfigLanguage.prompt("= 3")),
                () -> assertEquals("", LineConfigLanguage.prompt("")));
    }

    @Test
    @DisplayName("an annotated fixture verifies the missing section bracket insertion point")
    void missingSectionBracketFixture() {
        final Fixture fixture = Fixture.parse("""
                [s
                  ^ error[AN0200]: expected `]`, found end of input
                """);
        final LanguageResult<SyntaxTree> result = LineConfigLanguage.parse("/main", fixture.single().text());

        DiagnosticExpectations.assertMatches(fixture, result.sources(), result.diagnostics());
    }

    @Test
    @DisplayName("public line-language entry points reject null arguments")
    void nullArgumentsAreRejected() {
        @Nullable final String text = null;
        @Nullable final SourceUnit unit = null;
        @Nullable final ModeTable states = null;
        final SourceUnit validUnit = SourceUnit.standalone(SourceText.of("valid.lines", ""));
        final ModeTable validStates = ModeTable.create(LineLexer.BASE);

        assertAll(
                () -> assertEquals("name", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.parse(text, "")).getMessage()),
                () -> assertEquals("text", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.parse("name", text)).getMessage()),
                () -> assertEquals("buffer", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.prompt(text)).getMessage()),
                () -> assertEquals("unit", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.tokenizeForEditor(unit, validStates)).getMessage()),
                () -> assertEquals("states", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.tokenizeForEditor(validUnit, states)).getMessage()),
                () -> assertEquals("text", assertThrows(NullPointerException.class,
                        () -> LineConfigLanguage.parseAst(text)).getMessage()));
    }

    /**
     * Returns direct document entries while retaining the original source order.
     *
     * @param document the replayed document
     * @return direct top-level entries
     */
    @NotNull
    private static List<LineAst.Entry> topLevelEntries(@NotNull final LineAst.Document document) {
        final List<LineAst.Entry> entries = new ArrayList<>();
        for (final LineAst item : document.items()) {
            if (item instanceof final LineAst.Entry entry) {
                entries.add(entry);
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Returns direct document sections while retaining the original source order.
     *
     * @param document the replayed document
     * @return direct top-level sections
     */
    @NotNull
    private static List<LineAst.Section> topLevelSections(@NotNull final LineAst.Document document) {
        final List<LineAst.Section> sections = new ArrayList<>();
        for (final LineAst item : document.items()) {
            if (item instanceof final LineAst.Section section) {
                sections.add(section);
            }
        }
        return List.copyOf(sections);
    }

    /**
     * Asserts that the syntax tree reproduces the exact source text.
     *
     * @param expected the original source text
     * @param result the finished tree result
     */
    private static void assertLossless(@NotNull final String expected,
                                       @NotNull final LanguageResult<SyntaxTree> result) {
        final SyntaxTree tree = Objects.requireNonNull(result.value());
        assertEquals(expected, tree.text());
    }

    /**
     * Returns diagnostic ids in stable result order.
     *
     * @param result the finished language result
     * @return diagnostic ids in order
     */
    @NotNull
    private static List<String> codes(@NotNull final LanguageResult<?> result) {
        return result.diagnostics().stream()
                .map(Diagnostic::code)
                .map(Objects::requireNonNull)
                .map(code -> code.id())
                .toList();
    }

    /**
     * Returns a diagnostic's first label span.
     *
     * @param result the result containing the diagnostic
     * @param index the diagnostic index
     * @return the first label span
     */
    @NotNull
    private static Span primary(@NotNull final LanguageResult<?> result, final int index) {
        return result.diagnostics().get(index).labels().getFirst().span();
    }

    /**
     * Finds a token by its exact spelling.
     *
     * @param tokens token buffer to inspect
     * @param text exact token spelling
     * @return the first matching token index
     * @throws AssertionError if no token matches
     */
    private static int tokenIndex(@NotNull final TokenBuffer tokens, @NotNull final String text) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.text(index).equals(text)) {
                return index;
            }
        }
        throw new AssertionError("missing token: " + text);
    }

    /**
     * Counts non-overlapping literal occurrences.
     *
     * @param text text to inspect
     * @param needle non-empty literal to count
     * @return the occurrence count
     */
    private static int occurrences(@NotNull final String text, @NotNull final String needle) {
        int count = 0;
        int offset = 0;
        while (true) {
            final int found = text.indexOf(needle, offset);
            if (found < 0) {
                return count;
            }
            count++;
            offset = found + needle.length();
        }
    }
}
