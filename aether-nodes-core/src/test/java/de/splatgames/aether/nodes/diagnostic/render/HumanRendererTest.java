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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationSource;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies annotated human rendering, terminal styling, failure isolation and configuration contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HumanRendererTest {

    @Test
    @DisplayName("renders the complete beginner error and footer")
    void rendersTheBeginnerExample() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");

        assertThat(render(HumanRenderer.forTesting(), DiagnosticList.of(List.of(diagnostic)), sources))
                .isEqualTo("""
                        error: expected an expression, found `*`
                         --> input.calc:1:5
                          |
                        1 | 1 + * 2
                          |     ^

                        error: aborting due to 1 previous error
                        """);
    }

    @Test
    @DisplayName("renders an anchor label and help child below the snippet")
    void rendersLabelAndHelp() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an expression"))
                .primary(unit.span(4, 5), "expected an expression")
                .help("insert a value before the operator")
                .build();

        assertThat(render(HumanRenderer.forTesting(), DiagnosticList.of(List.of(diagnostic)), sources))
                .isEqualTo("""
                        error: expected an expression
                         --> input.calc:1:5
                          |
                        1 | 1 + * 2
                          |     ^ expected an expression
                          |
                          | = help: insert a value before the operator

                        error: aborting due to 1 previous error
                        """);
    }

    @Test
    @DisplayName("tabs wide characters combining marks and emoji use prepared display columns")
    void rendersDisplayWidthEdgeCases() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit tab = sources.addRoot(SourceText.of("tab", "\tkey = 1"));
        final SourceUnit wide = sources.addRoot(SourceText.of("wide", "中文 = 1"));
        final SourceUnit combining = sources.addRoot(SourceText.of("combining", "éx"));
        final SourceUnit emoji = sources.addRoot(SourceText.of("emoji", "😀x"));

        assertAll(
                () -> assertThat(renderOne(Diagnostic.error(tab.span(1, 4), "tab"), sources))
                        .contains("1 |     key = 1\n  |     ^^^\n"),
                () -> assertThat(renderOne(Diagnostic.error(wide.span(3, 4), "wide"), sources))
                        .contains("1 | 中文 = 1\n  |      ^\n"),
                () -> assertThat(renderOne(Diagnostic.error(combining.span(2, 3), "combining"), sources))
                        .contains("1 | éx\n  |  ^\n"),
                () -> assertThat(renderOne(Diagnostic.error(emoji.span(1, 2), "emoji"), sources))
                        .contains("1 | 😀x\n  | ^^\n"));
    }

    @Test
    @DisplayName("unsafe controls are visible and raw carriage returns never reach output")
    void sanitizesSourceAndMessages() {
        final SourceMap sources = SourceMap.create();
        final String bidi = "x" + Character.toString(0x202E) + "y\r\nz";
        final SourceUnit unit = sources.addRoot(SourceText.of("input", bidi));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(1, 2),
                "name" + Character.toString(0x202E));

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("error: name<U+202E>"),
                () -> assertThat(output).contains("1 | x<U+202E>y"),
                () -> assertThat(output).doesNotContain("\r"));
    }

    @Test
    @DisplayName("empty spans at EOF and in empty files retain one-column markers")
    void rendersEmptySpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit plain = sources.addRoot(SourceText.of("plain", "abc"));
        final SourceUnit trailing = sources.addRoot(SourceText.of("trailing", "abc\n"));
        final SourceUnit empty = sources.addRoot(SourceText.of("empty", ""));

        assertAll(
                () -> assertThat(renderOne(Diagnostic.error(plain.span(3, 3), "eof"), sources))
                        .contains("plain:1:4\n  |\n1 | abc\n  |    ^\n"),
                () -> assertThat(renderOne(Diagnostic.error(trailing.span(4, 4), "eof"), sources))
                        .contains("trailing:2:1\n  |\n2 |\n  | ^\n"),
                () -> assertThat(renderOne(Diagnostic.error(empty.span(), "empty"), sources))
                        .contains("empty:1:1\n  |\n1 |\n  | ^\n"));
    }

    @Test
    @DisplayName("Unicode glyphs use box drawing and close a printed snippet")
    void unicodeGlyphsUseBoxDrawing() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "bad");
        final HumanRenderer renderer = HumanRenderer.builder().glyphs(GlyphSet.UNICODE).footer(false).build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                error: bad
                  ╭▸ input:1:1
                  │
                1 │ x
                  │ ━
                  ╰╴

                """);
    }

    @Test
    @DisplayName("always colour emits exact severity and primary-underline SGR sequences")
    void colorAlwaysEmitsExactSgr() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "bad");
        final HumanRenderer renderer = HumanRenderer.builder().color(ColorMode.ALWAYS).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertAll(
                () -> assertThat(output).startsWith("\u001B[1;31merror\u001B[0m: "),
                () -> assertThat(output).contains("\u001B[1;31m^\u001B[0m"));
    }

    @Test
    @DisplayName("underline-like characters in label messages remain unstyled")
    void doesNotStyleLabelMessageGlyphs() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), "a-b^c")
                .build();
        final HumanRenderer renderer = HumanRenderer.builder().color(ColorMode.ALWAYS).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertThat(output).contains("\u001B[1;31m^\u001B[0m a-b^c");
    }

    @Test
    @DisplayName("never colour emits no escape character")
    void colorNeverEmitsNoEscape() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("plain")).build();

        assertThat(render(HumanRenderer.forTesting(), DiagnosticList.of(List.of(diagnostic)), sources))
                .doesNotContain("\u001B");
    }

    @Test
    @DisplayName("invalid palette output is isolated as AN1120 with a short fallback")
    void paletteReturningInvalidSgrIsIsolated() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "bad");
        final HumanRenderer renderer = HumanRenderer.builder().color(ColorMode.ALWAYS)
                .palette(role -> role == StyleRole.ERROR ? "31m" : "")
                .footer(false)
                .build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo(
                "internal error[AN1120]: failed to render a diagnostic: java.lang.IllegalArgumentException: "
                        + "palette returned invalid SGR for ERROR: 31m\n"
                        + "input:1:1: error: bad\n\n");
    }

    @Test
    @DisplayName("a null path formatter result is isolated without invoking it in the fallback")
    void pathFormatterReturningNullIsIsolated() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "bad");
        final HumanRenderer renderer = HumanRenderer.builder()
                .pathFormatter(ignored -> null)
                .footer(false)
                .build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo(
                "internal error[AN1120]: failed to render a diagnostic: java.lang.NullPointerException: "
                        + "pathFormatter returned null for input\n"
                        + "input:1:1: error: bad\n\n");
    }

    @Test
    @DisplayName("a callback failure replaces only its diagnostic and rendering continues")
    void isolatesOneDiagnosticInAList() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit good = sources.addRoot(SourceText.of("good", "x"));
        final SourceUnit bad = sources.addRoot(SourceText.of("bad", "x"));
        final HumanRenderer renderer = HumanRenderer.builder()
                .pathFormatter(unit -> {
                    if (unit.name().equals("bad")) {
                        throw new IllegalStateException("broken");
                    }
                    return unit.name();
                })
                .footer(false)
                .build();
        final Diagnostic first = Diagnostic.error(good.span(), "first");
        final Diagnostic middle = Diagnostic.error(bad.span(), "middle");
        final Diagnostic last = Diagnostic.error(good.span(), "last");

        final String output = render(renderer, DiagnosticList.of(List.of(first, middle, last)), sources);

        assertAll(
                () -> assertThat(output).contains("error: first", "error: last"),
                () -> assertThat(output).contains("internal error[AN1120]: failed to render a diagnostic: "
                        + "java.lang.IllegalStateException: broken\nbad:1:1: error: middle\n\n"));
    }

    @Test
    @DisplayName("unknown and invalid spans remain explicit and do not produce snippets")
    void degradesMalformedLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "abc"));
        final Diagnostic unknown = Diagnostic.error(Span.of(SourceId.of(7), 5, 9), "unknown");
        final Diagnostic invalid = Diagnostic.error(Span.of(unit.id(), 1, 900), "invalid");

        assertAll(
                () -> assertThat(renderOne(unknown, sources)).isEqualTo("""
                        error: unknown
                         --> <unknown source #7> (5..9)

                        """),
                () -> assertThat(renderOne(invalid, sources)).isEqualTo("""
                        error: invalid
                         --> input: (invalid span 1..900)

                        """));
    }

    @Test
    @DisplayName("labels in another unit create a secondary section with a shared wide gutter")
    void rendersMultipleSourceSections() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("first", "x"));
        final SourceUnit second = sources.addRoot(SourceText.of("second", "\n".repeat(11) + "y"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("two files"))
                .primary(first.span(), "first")
                .secondary(second.span(11, 12), "second")
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains(" --> first:1:1", " ::: second:12:1"),
                () -> assertThat(output).contains(" 1 | x", "12 | y"));
    }

    @Test
    @DisplayName("anonymized mode uses LL gutters but preserves location line numbers")
    void anonymizesOnlyGutterLineNumbers() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "a\nb\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "bad");
        final HumanRenderer renderer = HumanRenderer.builder().anonymizeLineNumbers(true).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertAll(
                () -> assertThat(output).contains("input:2:1"),
                () -> assertThat(output).contains("LL | b"));
    }

    @Test
    @DisplayName("presumed locations change the header while gutters remain physical")
    void appliesPresumedLocations() {
        final SourceMap sources = SourceMap.create();
        final String text = "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n";
        final SourceUnit unit = sources.addRoot(SourceText.of("physical.cfg", text));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
        final int offset = text.indexOf("e\n");
        final Diagnostic diagnostic = Diagnostic.error(unit.span(offset, offset + 1), "mapped");

        assertAll(
                () -> assertThat(renderOne(diagnostic, sources)).contains("virtual.cfg:102:1", "6 | e"),
                () -> assertThat(render(HumanRenderer.builder().presumedLocations(false).footer(false).build(),
                        DiagnosticList.of(List.of(diagnostic)), sources)).contains("physical.cfg:6:1", "6 | e"));
    }

    @Test
    @DisplayName("headline literal terminators become indented continuations while trailing empties are dropped")
    void rendersHeadlineContinuations() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic multiline = Diagnostic.builder(Severity.ERROR, Message.text("first\r\nsecond\rthird\n"))
                .build();
        final Diagnostic onlyBreaks = Diagnostic.builder(Severity.ERROR, Message.text("\n\r\n")).build();

        assertAll(
                () -> assertThat(renderOne(multiline, sources)).isEqualTo("""
                        error: first
                               second
                               third

                        """),
                () -> assertThat(renderOne(onlyBreaks, sources)).isEqualTo("error: \n\n"));
    }

    @Test
    @DisplayName("a single short replacement is embedded in the anchor label")
    void rendersInlineSuggestion() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "bad"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad value"))
                .primary(unit.span(), "invalid")
                .suggest(Suggestion.replace(unit.span(), "good", "replace it"))
                .build();

        final String output = renderOne(diagnostic, sources);

        assertThat(output).contains("^ invalid help: replace it: `good`").doesNotContain("\nhelp:");
    }

    @Test
    @DisplayName("two suggestions render separate diff blocks instead of inline help")
    void rendersTwoSuggestionDiffs() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "bad"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad value"))
                .primary(unit.span(), "invalid")
                .suggest(Suggestion.replace(unit.span(), "good", "first"))
                .suggest(Suggestion.replace(unit.span(), "best", "second"))
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("help: first", "help: second"),
                () -> assertThat(output).contains("1 - bad", "1 + good", "1 + best"));
    }

    @Test
    @DisplayName("remaining grapheme control and line-terminator cases retain exact display geometry")
    void rendersRemainingTextGeometryCases() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit tab = sources.addRoot(SourceText.of("tab", "ab\tc"));
        final SourceUnit combining = sources.addRoot(SourceText.of("combining", "éx"));
        final SourceUnit emoji = sources.addRoot(SourceText.of("emoji", "👨‍👩‍👧‍👦 ❤️ ❤"));
        final SourceUnit nul = sources.addRoot(SourceText.of("nul", "a\0b"));
        final SourceUnit lines = sources.addRoot(SourceText.of("lines", "a\rb\r\nc\n"));

        final String tabOutput = renderOne(Diagnostic.error(tab.span(3, 4), "tab"), sources);
        final String combiningOutput = renderOne(Diagnostic.error(combining.span(1, 2), "combining"), sources);
        final String emojiOutput = renderOne(Diagnostic.error(emoji.span(0, 8), "family"), sources);
        final String unicodeNul = render(HumanRenderer.builder().glyphs(GlyphSet.UNICODE).footer(false).build(),
                DiagnosticList.of(List.of(Diagnostic.error(nul.span(1, 2), "nul"))), sources);
        final String asciiNul = renderOne(Diagnostic.error(nul.span(1, 2), "nul"), sources);
        final Diagnostic acrossLines = Diagnostic.builder(Severity.ERROR, Message.text("lines"))
                .primary(lines.span(0, 7), "range")
                .build();
        final String lineOutput = render(HumanRenderer.builder().contextLines(2).footer(false).build(),
                DiagnosticList.of(List.of(acrossLines)), sources);

        assertAll(
                () -> assertThat(tabOutput).contains("1 | ab  c\n  |     ^\n"),
                () -> assertThat(combiningOutput).contains("1 | éx\n  | ^\n"),
                () -> assertThat(emojiOutput).contains("1 | 👨‍👩‍👧‍👦 ❤️ ❤\n  | ^^\n"),
                () -> assertThat(unicodeNul).contains("1 │ a␀b\n  │  ━\n"),
                () -> assertThat(asciiNul).contains("1 | a<U+0000>b\n  |  ^^^^^^^^\n"),
                () -> assertThat(lineOutput).contains("1 |   a", "2 | | b", "3 | | c"),
                () -> assertThat(lineOutput).doesNotContain("\r"));
    }

    @Test
    @DisplayName("overlapping adjacent and identical labels use deterministic underline and message rows")
    void rendersOverlappingLabelsDeterministically() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "abcdef"));
        final Diagnostic identical = Diagnostic.builder(Severity.ERROR, Message.text("identical"))
                .primary(unit.span(0, 3), "a")
                .secondary(unit.span(0, 3), "b")
                .build();
        final Diagnostic adjacent = Diagnostic.builder(Severity.ERROR, Message.text("adjacent"))
                .primary(unit.span(0, 3), "left")
                .secondary(unit.span(3, 6), "right")
                .build();

        assertAll(
                () -> assertThat(renderOne(identical, sources)).contains("  | ^^^ b\n  | a\n"),
                () -> assertThat(renderOne(adjacent, sources)).contains("  | ^^^--- right\n  | left\n"));
    }

    @Test
    @DisplayName("four concurrent multi-line labels move the overflow label to a secondary section")
    void movesFourthMultiLineLaneToExtraSection() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "a\nb\nc\nd\ne\n"));
        final Span span = unit.span(0, 9);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("lanes"))
                .primary(span, "one")
                .secondary(span, "two")
                .secondary(span, "three")
                .secondary(span, "four")
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains(" --> input:1:1", " ::: input:1:1"),
                () -> assertThat(output).contains("one", "two", "three", "four"),
                () -> assertThat(output.split(" ::: input:1:1", -1)).hasSize(2));
    }

    @Test
    @DisplayName("a ten-thousand-line label prints two endpoint pairs and one fold row")
    void foldsVeryLongMultiLineLabel() {
        final SourceMap sources = SourceMap.create();
        final String text = "x\n".repeat(10_000);
        final SourceUnit unit = sources.addRoot(SourceText.of("input", text));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("long"))
                .primary(unit.span(0, text.length() - 1), "range")
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("    1 |", "    2 |", " 9999 |", "10000 |"),
                () -> assertThat(output.split("\n\\.\\.\\.\n", -1)).hasSize(2));
    }

    @Test
    @DisplayName("a hundred-thousand-column source window keeps a distant label visible and bounded")
    void windowsMinifiedSourceAroundDistantLabel() {
        final SourceMap sources = SourceMap.create();
        final String text = "a".repeat(100_000);
        final SourceUnit unit = sources.addRoot(SourceText.of("minified", text));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(90_000, 90_001), "distant");
        final HumanRenderer renderer = HumanRenderer.builder().maxWidth(80).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);
        final List<String> rows = output.lines().filter((final String line) -> line.contains("|")).toList();

        assertAll(
                () -> assertThat(output).contains("1 | ...", "...\n  |"),
                () -> assertThat(output).contains("^"),
                () -> assertThat(rows).allSatisfy((final String row) -> assertThat(
                        TextWidth.displayWidth(row, 0, row.length(), 4, GlyphSet.ASCII)).isLessThanOrEqualTo(80)));
    }

    @Test
    @DisplayName("context lines crossing a decimal boundary widen every gutter consistently")
    void sizesGutterFromPrintedContextLines() {
        final SourceMap sources = SourceMap.create();
        final String text = "x\n".repeat(100);
        final SourceUnit unit = sources.addRoot(SourceText.of("input", text));
        final int offset = 98 * 2;
        final Diagnostic diagnostic = Diagnostic.error(unit.span(offset, offset + 1), "context");
        final HumanRenderer renderer = HumanRenderer.builder().contextLines(1).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertThat(output).contains(" 99 | x", "100 | x", "    | ^");
    }

    @Test
    @DisplayName("snippet line limit emits no count at the limit and one literal more-lines count above it")
    void appliesSnippetLineLimit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "a\nb\nc\nd\ne\n"));
        final Diagnostic.Builder fourBuilder = Diagnostic.builder(Severity.ERROR, Message.text("four"))
                .primary(unit.span(0, 1), null);
        final Diagnostic.Builder fiveBuilder = Diagnostic.builder(Severity.ERROR, Message.text("five"))
                .primary(unit.span(0, 1), null);
        for (int line = 1; line < 4; line++) {
            if (fourBuilder.secondary(unit.span(line * 2, line * 2 + 1), "line") != fourBuilder
                    || fiveBuilder.secondary(unit.span(line * 2, line * 2 + 1), "line") != fiveBuilder) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        if (fiveBuilder.secondary(unit.span(8, 9), "line") != fiveBuilder) {
            throw new AssertionError("diagnostic builder stopped returning itself");
        }
        final HumanRenderer renderer = HumanRenderer.builder().snippetLineLimit(4).footer(false).build();

        final String four = render(renderer, DiagnosticList.of(List.of(fourBuilder.build())), sources);
        final String five = render(renderer, DiagnosticList.of(List.of(fiveBuilder.build())), sources);

        assertAll(
                () -> assertThat(four).doesNotContain("more lines"),
                () -> assertThat(five).contains("| ... 1 more lines"));
    }

    @Test
    @DisplayName("located notes degrade cleanly and locationless trace frames omit the at clause")
    void rendersLocatedNotesAndTraceFallbacks() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Note unknown = Note.of(NoteKind.NOTE, Message.text("unavailable"),
                List.of(Label.secondary(Span.of(SourceId.of(99), 0, 1), "missing")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), null)
                .child(unknown)
                .trace(new TraceFrame(Message.text("evaluate rule"), null))
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("| = note: unavailable"),
                () -> assertThat(output).contains("| = note: in evaluate rule"),
                () -> assertThat(output).doesNotContain("<unknown source #99>", "evaluate rule at"));
    }

    @Test
    @DisplayName("trace elision retains both ends and inserts one deterministic skipped-frame line")
    void elidesTraceFrames() {
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text("trace"));
        for (int index = 1; index <= 7; index++) {
            if (builder.trace(new TraceFrame(Message.text("frame " + index), null)) != builder) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        final HumanRenderer renderer = HumanRenderer.builder().traceLimit(4).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(builder.build())), SourceMap.create());

        assertAll(
                () -> assertThat(output).contains("in frame 1", "in frame 2", "3 frames skipped", "in frame 6",
                        "in frame 7"),
                () -> assertThat(output).doesNotContain("in frame 3", "in frame 4", "in frame 5"));
    }

    @Test
    @DisplayName("include notes collapse only across adjacent successful diagnostics in one list call")
    void collapsesRepeatedIncludeChainsTransactionally() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "include"));
        final SourceUnit included = sources.addIncluded(root.span(), SourceText.of("included", "x"),
                ResourceId.parse("file:///included"));
        final Suggestion lateFailure = Suggestion.replace(included.span(), "y", "late help")
                .withStyle(SuggestionStyle.MESSAGE_ONLY);
        final Diagnostic failing = Diagnostic.builder(Severity.ERROR, Message.text("failing"))
                .primary(included.span(), null)
                .suggest(lateFailure)
                .build();
        final Diagnostic next = Diagnostic.error(included.span(), "next");
        final Palette palette = role -> {
            if (role == StyleRole.HELP) {
                throw new IllegalStateException("late palette failure");
            }
            return Palette.standard().sgr(role);
        };
        final HumanRenderer renderer = HumanRenderer.builder()
                .collapseRepeatedIncludeChains(true)
                .color(ColorMode.ALWAYS)
                .palette(palette)
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(failing, next)), sources);

        assertAll(
                () -> assertThat(output).contains("internal error[AN1120]", "next"),
                () -> assertThat(output.split("in file included from root:1:1", -1)).hasSize(2));
    }

    @Test
    @DisplayName("non-backtrace expansion provenance adds an inferred label and collapsed origin note")
    void rendersCollapsedExpansionProvenance() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit call = sources.addRoot(SourceText.of("call", "M()"));
        final SourceUnit expanded = sources.beginExpansion(call.span(), "M", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();
        final Diagnostic diagnostic = Diagnostic.error(expanded.span(), "bad expansion");

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("in this expansion of `M`"),
                () -> assertThat(output).contains("this error originates in the expansion of `M`"));
    }

    @Test
    @DisplayName("argument-only expansion relocation adds neither inferred label nor origin note")
    void omitsArgumentOnlyExpansionProvenance() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("input", "x"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "ID", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final Diagnostic diagnostic = Diagnostic.error(expanded.span(), "bad argument");

        final String output = renderOne(diagnostic, sources);

        assertThat(output).doesNotContain("expansion of");
    }

    @Test
    @DisplayName("macro backtrace preserves original frame numbers and renders editable definitions")
    void rendersElidedMacroBacktraceAndDefinition() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit call = sources.addRoot(SourceText.of("call", "x"));
        final SourceUnit definition = sources.addRoot(SourceText.of("definition", "body"));
        final SourceUnit first = sources.beginExpansion(call.span(), "M1", ExpansionKind.OBJECT_MACRO)
                .definition(definition.span())
                .appendSynthesized("x")
                .finish();
        final SourceUnit second = sources.beginExpansion(first.span(), "M2", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();
        final SourceUnit third = sources.beginExpansion(second.span(), "M3", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();
        final SourceUnit fourth = sources.beginExpansion(third.span(), "M4", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();
        final SourceUnit fifth = sources.beginExpansion(fourth.span(), "M5", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();
        final HumanRenderer renderer = HumanRenderer.builder()
                .macroBacktrace(true)
                .backtraceLimit(2)
                .footer(false)
                .build();

        final String output = render(renderer,
                DiagnosticList.of(List.of(Diagnostic.error(fifth.span(), "bad"))), sources);

        assertAll(
                () -> assertThat(output).contains("in this expansion of `M5` (#1)"),
                () -> assertThat(output).contains("3 expansions skipped (backtrace limit 2)"),
                () -> assertThat(output).contains("in this expansion of `M1` (#5)"),
                () -> assertThat(output).contains("in the definition of `M1`", "::: definition:1:1"));
    }

    @Test
    @DisplayName("synthetic provenance without a display reports generated text and the 256-frame truncation")
    void rendersGeneratedAndTruncatedProvenance() {
        final SourceMap sources = SourceMap.create();
        final Span[] cursor = {null};
        for (int index = 0; index < 257; index++) {
            final SourceUnit generated = sources.addSynthetic(SourceText.of("generated", "x"),
                    "generated " + index, cursor[0]);
            cursor[0] = generated.span();
        }
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("generated failure"))
                .primary(cursor[0], "generated label")
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("generated label (in generated text)"),
                () -> assertThat(output).contains("in generated text: generated 256"),
                () -> assertThat(output).contains("origin chain truncated after 256 frames"));
    }

    @Test
    @DisplayName("the anchor source section stays first when a secondary label precedes it in model order")
    void ordersAnchorSectionFirst() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit primary = sources.addRoot(SourceText.of("primary", "p"));
        final SourceUnit secondary = sources.addRoot(SourceText.of("secondary", "s"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("ordered"))
                .secondary(secondary.span(), "support")
                .primary(primary.span(), "anchor")
                .build();

        final String output = renderOne(diagnostic, sources);

        assertThat(output.indexOf("--> primary:1:1")).isLessThan(output.indexOf("::: secondary:1:1"));
    }

    @Test
    @DisplayName("multi-unit suggestion diffs retain unit order and add a secondary location for later units")
    void rendersMultiUnitSuggestionDiff() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("first", "a"));
        final SourceUnit second = sources.addRoot(SourceText.of("second", "b"));
        final Suggestion suggestion = Suggestion.of(Message.text("replace both"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(second.span(), "d"), TextEdit.replace(first.span(), "c")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(first.span(), "anchor")
                .suggest(suggestion)
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("help: replace both", "1 - a", "1 + c", "::: second:1:1",
                        "1 - b", "1 + d"),
                () -> assertThat(output.indexOf("1 - a")).isLessThan(output.indexOf("::: second:1:1")));
    }

    @Test
    @DisplayName("unmappable and presentation-only suggestions degrade or disappear as configured")
    void appliesSuggestionPresentationStyles() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("input", "x"));
        final SourceUnit generated = sources.addSynthetic(SourceText.of("generated", "x"), "generated", null);
        final Suggestion unmappable = Suggestion.replace(generated.span(), "y", "manual change");
        final Suggestion toolOnly = Suggestion.replace(root.span(), "z", "tool edit")
                .withStyle(SuggestionStyle.TOOL_ONLY);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(root.span(), null)
                .suggest(unmappable)
                .suggest(toolOnly)
                .build();

        final String output = renderOne(diagnostic, sources);

        assertAll(
                () -> assertThat(output).contains("| = help: manual change"),
                () -> assertThat(output).doesNotContain("tool edit", "1 + y", "1 + z"));
    }

    @Test
    @DisplayName("the localizer receives the diagnostic code for header and note messages")
    void localizerReceivesTheDiagnosticCode() {
        final CodeSpace space = CodeSpace.numeric("LC").build();
        final DiagnosticCode code = space.declare("LC0001", Severity.ERROR, "coded");
        final Message codedMessage = Message.format(MessageTemplate.of("coded {value}"),
                Arg.text("value", "message"));
        final Message codedNote = Message.format(MessageTemplate.of("coded note {value}"),
                Arg.text("value", "message"));
        final Message plainMessage = Message.format(MessageTemplate.of("plain {value}"),
                Arg.text("value", "message"));
        final Message plainNote = Message.format(MessageTemplate.of("plain note {value}"),
                Arg.text("value", "message"));
        final Diagnostic coded = Diagnostic.builder(code, codedMessage)
                .child(Note.of(NoteKind.NOTE, codedNote, List.of()))
                .build();
        final Diagnostic codeless = Diagnostic.builder(Severity.ERROR, plainMessage)
                .child(Note.of(NoteKind.NOTE, plainNote, List.of()))
                .build();
        final List<String> received = new ArrayList<>();
        final HumanRenderer renderer = HumanRenderer.builder()
                .localizer((template, receivedCode, locale) -> {
                    received.add(receivedCode == null ? "<null>" : receivedCode.id());
                    return null;
                }, Locale.ENGLISH)
                .footer(false)
                .build();

        render(renderer, DiagnosticList.of(List.of(coded, codeless)), SourceMap.create());

        assertThat(received).containsExactly("LC0001", "LC0001", "<null>", "<null>");
    }

    @Test
    @DisplayName("the diagnostic-scoped localizer is shared by annotated and prose layouts")
    void localizerIsSharedByBothLayouts() {
        final CodeSpace space = CodeSpace.numeric("LC").build();
        final DiagnosticCode code = space.declare("LC0001", Severity.ERROR, "coded");
        final Message headline = Message.format(MessageTemplate.of("english {value}"),
                Arg.text("value", "message"));
        final Message note = Message.format(MessageTemplate.of("english note {value}"),
                Arg.text("value", "message"));
        final Diagnostic diagnostic = Diagnostic.builder(code, headline)
                .child(Note.of(NoteKind.NOTE, note, List.of()))
                .build();
        final List<String> received = new ArrayList<>();
        final HumanRenderer base = HumanRenderer.builder()
                .localizer((template, receivedCode, locale) -> {
                    received.add(receivedCode == null ? "<null>" : receivedCode.id());
                    return template.pattern().contains("note")
                            ? "localized note {value}" : "localized {value}";
                }, Locale.ENGLISH)
                .footer(false)
                .build();

        final String annotated = render(base, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());
        final String prose = render(base.toBuilder().layout(HumanLayout.PROSE).build(),
                DiagnosticList.of(List.of(diagnostic)), SourceMap.create());

        assertAll(
                () -> assertThat(received).containsExactly("LC0001", "LC0001", "LC0001", "LC0001"),
                () -> assertThat(annotated).contains("localized message", "localized note message"),
                () -> assertThat(prose).contains("Localized message.", "Note: Localized note message."));
    }

    @Test
    @DisplayName("configured localizer drives structured headers and argument line breaks stay on the header line")
    void localizesAndBoundsStructuredHeaderArguments() {
        final Message message = Message.format(MessageTemplate.of("found {value}"),
                Arg.code("value", "abcdefghijklmnopqrstuvwxyz\nrest"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, message).build();
        final HumanRenderer renderer = HumanRenderer.builder()
                .argumentWidthLimit(16)
                .localizer((template, code, locale) -> "übersetzt {value}", Locale.GERMAN)
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());

        assertAll(
                () -> assertThat(output).startsWith("error: übersetzt "),
                () -> assertThat(output).contains("...").doesNotContain("\n       rest"));
    }

    @Test
    @DisplayName("a runtime failure without a message uses the deterministic no-message fallback")
    void rendersNoMessageForMessageLessFailure() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad")).build();
        final HumanRenderer renderer = HumanRenderer.builder()
                .color(ColorMode.ALWAYS)
                .palette(role -> {
                    throw new IllegalStateException();
                })
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());

        assertThat(output).isEqualTo("internal error[AN1120]: failed to render a diagnostic: "
                + "java.lang.IllegalStateException: no message\nerror: bad\n\n");
    }

    @Test
    @DisplayName("footer variants count bugs as errors and retain exact singular wording")
    void rendersFooterVariants() throws IOException {
        final HumanRenderer renderer = HumanRenderer.forTesting();
        final StringBuilder errors = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("e")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("w1")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("w2")).build())), errors);
        final StringBuilder bugs = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.BUG, Message.text("b")).build(),
                Diagnostic.builder(Severity.ERROR, Message.text("e")).build())), bugs);
        final StringBuilder warning = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.WARNING, Message.text("w")).build())), warning);
        final StringBuilder hints = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.HINT, Message.text("h")).build())), hints);

        assertAll(
                () -> assertThat(errors).hasToString(
                        "error: aborting due to 1 previous error; 2 warnings emitted\n"),
                () -> assertThat(bugs).hasToString("error: aborting due to 2 previous errors\n"),
                () -> assertThat(warning).hasToString("warning: 1 warning emitted\n"),
                () -> assertThat(hints).isEmpty());
    }

    @Test
    @DisplayName("explain footer lists one or several explainable codes in first appearance order")
    void rendersExplainFooter() throws IOException {
        final CodeSpace space = CodeSpace.numeric("ZZ")
                .explanations(code -> "# " + code.id())
                .build();
        final DiagnosticCode firstCode = space.declare("ZZ0001", Severity.ERROR, "first");
        final DiagnosticCode secondCode = space.declare("ZZ0002", Severity.ERROR, "second");
        final Diagnostic first = Diagnostic.builder(firstCode, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(secondCode, Message.text("second")).build();
        final HumanRenderer renderer = HumanRenderer.builder().explainCommand("nodes --explain").build();
        final StringBuilder one = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(first)), one);
        final StringBuilder several = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(second, first)), several);

        assertAll(
                () -> assertThat(one).hasToString("""
                        error: aborting due to 1 previous error
                        for more information about this error, try `nodes --explain ZZ0001`
                        """),
                () -> assertThat(several).hasToString("""
                        error: aborting due to 2 previous errors
                        some errors have detailed explanations: ZZ0002, ZZ0001.
                        for more information about an error, try `nodes --explain ZZ0002`
                        """));
    }

    @Test
    @DisplayName("explain footer omits unavailable explanations and caps detailed ids at ten")
    void filtersAndCapsExplainFooterCodes() throws IOException {
        final CodeSpace explainable = CodeSpace.numeric("XY")
                .explanations(code -> "# " + code.id())
                .build();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 1; index <= 12; index++) {
            final String id = index < 10 ? "XY000" + index : "XY00" + index;
            final DiagnosticCode code = explainable.declare(id, Severity.ERROR, "message");
            diagnostics.add(Diagnostic.builder(code, Message.text("message")).build());
        }
        final CodeSpace unavailable = CodeSpace.numeric("NX")
                .explanations(ExplanationSource.none())
                .build();
        final Diagnostic noExplanation = Diagnostic.builder(
                unavailable.declare("NX0001", Severity.ERROR, "message"), Message.text("message")).build();
        final HumanRenderer renderer = HumanRenderer.builder().explainCommand("nodes explain").build();
        final StringBuilder many = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(diagnostics), many);
        final StringBuilder none = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(noExplanation)), none);

        assertAll(
                () -> assertThat(many).hasToString("error: aborting due to 12 previous errors\n"
                        + "some errors have detailed explanations: XY0001, XY0002, XY0003, XY0004, XY0005, "
                        + "XY0006, XY0007, XY0008, XY0009, XY0010 and 2 more.\n"
                        + "for more information about an error, try `nodes explain XY0001`\n"),
                () -> assertThat(none).hasToString("error: aborting due to 1 previous error\n"));
    }

    @Test
    @DisplayName("non-ASCII documentation targets do not emit OSC 8 control sequences")
    void skipsNonAsciiCodeHyperlink() {
        final CodeSpace space = CodeSpace.numeric("UX")
                .documentationBase(URI.create("https://example.test/café/"))
                .explanations(ExplanationSource.none())
                .build();
        final DiagnosticCode code = space.declare("UX0001", Severity.ERROR, "bad");
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("bad")).build();
        final HumanRenderer renderer = HumanRenderer.builder().hyperlinks(true).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());

        assertThat(output).startsWith("error[UX0001]: bad\n").doesNotContain("\u001B]8");
    }

    @Test
    @DisplayName("documented code ids receive exact portable OSC 8 links")
    void hyperlinkWrapsTheCodeId() {
        final CodeSpace space = CodeSpace.numeric("ZZ")
                .documentationBase(URI.create("https://example.test/codes/"))
                .explanations(ExplanationSource.none())
                .build();
        final DiagnosticCode code = space.declare("ZZ0001", Severity.ERROR, "bad");
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("bad")).build();
        final HumanRenderer renderer = HumanRenderer.builder().hyperlinks(true).footer(false).build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create()))
                .startsWith("error[\u001B]8;;https://example.test/codes/ZZ0001\u001B\\ZZ0001"
                        + "\u001B]8;;\u001B\\]: bad\n");
    }

    @Test
    @DisplayName("rendering is byte deterministic and empty lists write nothing")
    void rendersDeterministically() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.error(unit.span(), "bad")));

        final String first = render(HumanRenderer.forTesting(), diagnostics, sources);
        final String second = render(HumanRenderer.forTesting(), diagnostics, sources);

        assertAll(
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(render(HumanRenderer.forTesting(), DiagnosticList.empty(), sources)).isEmpty());
    }

    @Test
    @DisplayName("builder options round-trip and the testing renderer is shared")
    void exposesStableFactoriesAndCopies() {
        final HumanRenderer renderer = HumanRenderer.builder()
                .glyphs(GlyphSet.UNICODE)
                .color(ColorMode.ALWAYS)
                .contextLines(2)
                .maxWidth(80)
                .localizer((template, code, locale) -> null, Locale.GERMAN)
                .build();

        final HumanRenderer copy = renderer.toBuilder().build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("fixed")).build()));

        assertAll(
                () -> assertThat(HumanRenderer.forTesting()).isSameAs(HumanRenderer.forTesting()),
                () -> assertThat(HumanRenderer.forTerminal()).isNotSameAs(HumanRenderer.forTerminal()),
                () -> assertThat(copy.toString()).isEqualTo(renderer.toString()),
                () -> assertThat(copy.renderToString(diagnostics, SourceMap.create()))
                        .isEqualTo(renderer.renderToString(diagnostics, SourceMap.create())),
                () -> assertThat(renderer.toString()).isEqualTo(
                        "HumanRenderer[layout=ANNOTATED, glyphs=UNICODE, color=ALWAYS, maxWidth=80, contextLines=2]"));
    }

    @Test
    @DisplayName("every numeric builder option accepts both documented boundaries")
    void acceptsNumericOptionBoundaries() {
        assertAll(
                () -> assertThatCode(() -> HumanRenderer.builder().tabWidth(1).tabWidth(16).build())
                        .doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().maxWidth(40).maxWidth(1000).build())
                        .doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().contextLines(0).contextLines(16).build())
                        .doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().snippetLineLimit(4)
                        .snippetLineLimit(1000).build()).doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().backtraceLimit(0)
                        .backtraceLimit(1000).build()).doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().traceLimit(0).traceLimit(1000).build())
                        .doesNotThrowAnyException(),
                () -> assertThatCode(() -> HumanRenderer.builder().argumentWidthLimit(16)
                        .argumentWidthLimit(4096).build()).doesNotThrowAnyException());
    }

    @Test
    @DisplayName("builders reject null references empty explain commands and every out-of-range option")
    void rejectsInvalidOptions() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> HumanRenderer.builder().layout(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> HumanRenderer.builder().glyphs(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> HumanRenderer.builder().color(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> HumanRenderer.builder().palette(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> HumanRenderer.builder().headerColumnUnit(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> HumanRenderer.builder().pathFormatter(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> HumanRenderer.builder().localizer(null, Locale.ENGLISH)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> HumanRenderer.builder().localizer((template, code, locale) -> null, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().explainCommand(""))
                        .withMessage("explainCommand must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HumanRenderer.builder().tabWidth(0))
                        .withMessage("tabWidth must be in [1, 16]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> HumanRenderer.builder().maxWidth(39))
                        .withMessage("maxWidth must be in [40, 1000]: 39"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().contextLines(17))
                        .withMessage("contextLines must be in [0, 16]: 17"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().snippetLineLimit(3))
                        .withMessage("snippetLineLimit must be in [4, 1000]: 3"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().backtraceLimit(1001))
                        .withMessage("backtraceLimit must be in [0, 1000]: 1001"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().traceLimit(-1))
                        .withMessage("traceLimit must be in [0, 1000]: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> HumanRenderer.builder().argumentWidthLimit(15))
                        .withMessage("argumentWidthLimit must be in [16, 4096]: 15"));
    }

    @Test
    @DisplayName("public render operations reject null arguments")
    void rejectsNullArguments() {
        final HumanRenderer renderer = HumanRenderer.forTesting();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad")).build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));
        final SourceMap sources = SourceMap.create();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> renderer.render(null, sources, new StringBuilder())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> renderer.render(diagnostic, null, new StringBuilder())),
                () -> assertThatNullPointerException().isThrownBy(() -> renderer.render(diagnostic, sources, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> renderer.renderAll(null, sources, new StringBuilder())),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> renderer.renderAll(diagnostics, null, new StringBuilder())),
                () -> assertThatNullPointerException().isThrownBy(() -> renderer.renderAll(diagnostics, sources, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> renderer.renderFooter(null, new StringBuilder())),
                () -> assertThatNullPointerException().isThrownBy(() -> renderer.renderFooter(diagnostics, null)));
    }

    @Test
    @DisplayName("destination IO failures propagate without retry")
    void propagatesOutputFailure() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad")).build();
        final FailingAppendable out = new FailingAppendable();

        assertThatThrownBy(() -> HumanRenderer.forTesting().render(diagnostic, sources, out))
                .isInstanceOf(IOException.class)
                .hasMessage("closed");
        assertThat(out.calls).isEqualTo(1);
    }

    @Test
    @DisplayName("the first visible source section uses its own location when the anchor is omitted")
    void locatesFirstVisibleSectionWhenAnchorIsOmitted() {
        final SourceMap syntheticSources = SourceMap.create();
        final SourceUnit root = syntheticSources.addRoot(SourceText.of("root", "hello"));
        final SourceUnit generated = syntheticSources.addSynthetic(SourceText.of("generated", "x"), "generated", null);
        final Diagnostic generatedAnchor = Diagnostic.builder(Severity.ERROR, Message.text("generated"))
                .primary(generated.span(), "anchor")
                .secondary(root.span(0, 1), "visible")
                .build();

        final SourceMap invalidSources = SourceMap.create();
        final SourceUnit invalid = invalidSources.addRoot(SourceText.of("invalid", "x"));
        final SourceUnit visible = invalidSources.addRoot(SourceText.of("visible", "hello"));
        final Diagnostic invalidAnchor = Diagnostic.builder(Severity.ERROR, Message.text("invalid"))
                .primary(Span.of(invalid.id(), 0, 500), "anchor")
                .secondary(visible.span(0, 1), "visible")
                .build();

        final String generatedOutput = renderOne(generatedAnchor, syntheticSources);
        final String invalidOutput = renderOne(invalidAnchor, invalidSources);

        assertAll(
                () -> assertThat(generatedOutput).contains(" --> root:1:1", "1 | hello"),
                () -> assertThat(invalidOutput).contains(" --> visible:1:1", "1 | hello"),
                () -> assertThat(invalidOutput).doesNotContain(" --> invalid: (invalid span 0..500)"));
    }

    @Test
    @DisplayName("an inline-eligible suggestion becomes a child when its anchor label is omitted")
    void rendersSuggestionWhenItsAnchorLabelIsOmitted() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "abc"));
        final Span invalid = Span.of(unit.id(), 1, 900);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad value"))
                .primary(invalid, "invalid")
                .suggest(Suggestion.replace(invalid, "good", "replace it"))
                .build();

        assertThat(renderOne(diagnostic, sources)).isEqualTo("""
                error: bad value
                 --> input: (invalid span 1..900)
                  |
                  | = help: replace it

                """);
    }

    @Test
    @DisplayName("renders an invalid suggestion span as a plain help child")
    void rendersInvalidSuggestionSpanAsPlainHelpChild() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "abc\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad value"))
                .primary(unit.span(0, 3), "here")
                .suggest(Suggestion.replace(Span.of(unit.id(), 1, 900), "good", "replace it"))
                .build();

        assertThat(renderOne(diagnostic, sources)).isEqualTo("""
                error: bad value
                 --> input:1:1
                  |
                1 | abc
                  | ^^^ here
                  |
                  | = help: replace it

                """);
    }

    @Test
    @DisplayName("retains a single-line marker beside a multi-line start connector")
    void retainsSingleLineMarkerBesideMultiLineStartConnector() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "pqrs\ntuvw\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("overlap"))
                .primary(unit.span(0, 1), "p")
                .secondary(unit.span(2, 8), "multi secondary")
                .build();

        assertThat(renderOne(diagnostic, sources)).isEqualTo("""
                error: overlap
                 --> input:1:1
                  |
                1 |   pqrs
                  | /_^_ p
                2 |   tuvw
                  | |___- multi secondary

                """);
    }

    @Test
    @DisplayName("does not collapse an include chain after a diagnostic without provenance")
    void doesNotCollapseIncludeChainAfterDiagnosticWithoutProvenance() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "include"));
        final SourceUnit included = sources.addIncluded(root.span(), SourceText.of("included", "x"),
                ResourceId.parse("file:///included"));
        final SourceUnit other = sources.addRoot(SourceText.of("other", "y"));
        final Diagnostic first = Diagnostic.error(included.span(), "first");
        final Diagnostic middle = Diagnostic.error(other.span(), "middle, no include chain");
        final Diagnostic third = Diagnostic.error(included.span(), "third");
        final HumanRenderer renderer = HumanRenderer.builder()
                .collapseRepeatedIncludeChains(true)
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(first, middle, third)), sources);
        final String thirdOutput = output.substring(output.indexOf("error: third"));

        assertThat(thirdOutput).contains("| = note: in file included from root:1:1");
    }

    @Test
    @DisplayName("a collapsed repeated include chain leaves no empty child separator")
    void omitsSeparatorWhenRepeatedIncludeChainIsCollapsed() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "include"));
        final SourceUnit included = sources.addIncluded(root.span(), SourceText.of("included", "x"),
                ResourceId.parse("file:///included"));
        final Diagnostic first = Diagnostic.error(included.span(), "first");
        final Diagnostic second = Diagnostic.error(included.span(), "second");
        final HumanRenderer renderer = HumanRenderer.builder()
                .collapseRepeatedIncludeChains(true)
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(first, second)), sources);
        final String secondOutput = output.substring(output.indexOf("error: second"));

        assertAll(
                () -> assertThat(output).contains("in file included from root:1:1"),
                () -> assertThat(secondOutput).doesNotContain("\n  |\n\n"));
    }

    @Test
    @DisplayName("secondary multi-line glyphs use the secondary underline palette role")
    void stylesSecondaryMultiLineGlyphsAsSecondary() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "a\nb\nc"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(0, 1), "primary")
                .secondary(unit.span(0, 5), "secondary")
                .build();
        final HumanRenderer renderer = HumanRenderer.builder()
                .color(ColorMode.ALWAYS)
                .footer(false)
                .build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertAll(
                () -> assertThat(output).contains("\u001B[1;34m/_"),
                () -> assertThat(output).contains("\u001B[1;34m|_-\u001B[0m secondary"),
                () -> assertThat(output).doesNotContain("\u001B[1;31m/_"));
    }

    @Test
    @DisplayName("annotation rows keep label messages within the configured snippet width")
    void boundsAnnotationRowsWithLongLabelMessages() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit singleLine = sources.addRoot(SourceText.of("single", "abcdefghij"));
        final SourceUnit multiLine = sources.addRoot(SourceText.of("multi", "a\nb\nc"));
        final Diagnostic singleLineDiagnostic = Diagnostic.builder(Severity.ERROR, Message.text("single"))
                .primary(singleLine.span(0, 1), null)
                .secondary(singleLine.span(2, 3), "M".repeat(200))
                .build();
        final Diagnostic multiLineDiagnostic = Diagnostic.builder(Severity.ERROR, Message.text("multi"))
                .primary(multiLine.span(0, 5), "M".repeat(150))
                .build();
        final HumanRenderer renderer = HumanRenderer.builder().maxWidth(80).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(singleLineDiagnostic, multiLineDiagnostic)),
                sources);
        final List<String> annotationRows = output.lines()
                .filter((final String line) -> line.startsWith("  |") && !line.startsWith("  | ="))
                .toList();

        assertThat(annotationRows).allSatisfy((final String row) -> assertThat(
                TextWidth.displayWidth(row, 0, row.length(), 4, GlyphSet.ASCII)).isLessThanOrEqualTo(80));
    }

    /**
     * Renders one diagnostic without a footer.
     *
     * @param diagnostic diagnostic to render
     * @param sources owning source map
     * @return exact annotated rendering
     */
    @NotNull
    private static String renderOne(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources) {
        return render(HumanRenderer.builder().footer(false).build(),
                DiagnosticList.of(List.of(diagnostic)), sources);
    }

    /**
     * Renders one immutable list without exposing checked append failures from a string builder.
     *
     * @param renderer renderer under test
     * @param diagnostics diagnostics to render
     * @param sources owning source map
     * @return complete rendering
     */
    @NotNull
    private static String render(@NotNull final HumanRenderer renderer,
                                 @NotNull final DiagnosticList diagnostics,
                                 @NotNull final SourceMap sources) {
        return renderer.renderToString(diagnostics, sources);
    }

    /**
     * Fails every append while recording the number of attempts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Number of append attempts.
         */
        private int calls;

        /**
         * Creates an appendable with no attempts.
         */
        private FailingAppendable() {
        }

        /**
         * Rejects a complete character sequence.
         *
         * @param value ignored sequence
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence value) throws IOException {
            this.calls++;
            throw new IOException("closed");
        }

        /**
         * Rejects a character-sequence range.
         *
         * @param value ignored sequence
         * @param start ignored start
         * @param end ignored end
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence value, final int start,
                                 final int end) throws IOException {
            this.calls++;
            throw new IOException("closed");
        }

        /**
         * Rejects one character.
         *
         * @param value ignored character
         * @return never returns
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char value) throws IOException {
            this.calls++;
            throw new IOException("closed");
        }
    }
}
