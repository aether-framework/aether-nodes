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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies prose framing, sentences, shared geometry, child wording and footer output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HumanRendererProseTest {

    /**
     * Deterministic prose renderer used by ordinary golden cases.
     */
    @NotNull
    private static final HumanRenderer PROSE = HumanRenderer.forTesting().toBuilder()
            .layout(HumanLayout.PROSE)
            .build();

    @Test
    @DisplayName("renders the beginner example as title message snippet and footer blocks")
    void rendersTheBeginnerExample() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");

        assertThat(render(PROSE, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR ------------------------------------------------------------ input.calc

                Expected an expression, found `*`.

                1| 1 + * 2
                       ^

                Error: Aborting due to 1 previous error.
                """);
    }

    @Test
    @DisplayName("renders label messages below the snippet and help children as hints")
    void rendersLabelAndHint() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an expression"))
                .primary(unit.span(4, 5), "expected an expression")
                .help("insert a value before the operator")
                .build();

        assertThat(render(PROSE, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR ------------------------------------------------------------ input.calc

                Expected an expression.

                1| 1 + * 2
                       ^
                Expected an expression.

                Hint: Insert a value before the operator.

                Error: Aborting due to 1 previous error.
                """);
    }

    @Test
    @DisplayName("renders primary label sentences before positional secondary label sentences")
    void rendersSeveralLabelsAsSentences() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("net.mcfg",
                "[net]\nname = x\nport = @default_port(80)\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR,
                        Message.text("`port` must be an integer, found `80:tcp`"))
                .primary(unit.span(19, 21), "in this expansion of `default_port`")
                .secondary(unit.span(0, 5), "section declared here")
                .help("use a macro that produces a plain integer")
                .note("values are parsed strictly")
                .build();

        assertThat(render(PROSE, DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR -------------------------------------------------------------- net.mcfg

                `port` must be an integer, found `80:tcp`.

                1| [net]
                   -----
                2| name = x
                3| port = @default_port(80)
                       ^^
                In this expansion of `default_port`.
                Section declared here.

                Hint: Use a macro that produces a plain integer.
                Note: Values are parsed strictly.

                Error: Aborting due to 1 previous error.
                """);
    }

    @Test
    @DisplayName("renders a located note as a prose child section")
    void rendersLocatedNote() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("one.calc", "aaa"));
        final SourceUnit second = sources.addRoot(SourceText.of("two.calc", "ccc"));
        final Note note = Note.of(NoteKind.NOTE, Message.text("see here"),
                List.of(Label.secondary(second.span(), "over there")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(first.span(), null)
                .child(note)
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR -------------------------------------------------------------- one.calc

                Bad.

                1| aaa
                   ^^^

                Note: See here.
                In two.calc:1:1:
                1| ccc
                   ---
                Over there.

                """);
    }

    @Test
    @DisplayName("uses an upper-case code summary and linked id in the title rule")
    void rendersTitleFromTheCodeSummary() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode code = space.declare("MC2004", Severity.ERROR, "value is not an integer");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("net.mcfg", "x"));
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("bad value"))
                .primary(unit.span(), null)
                .build();

        final String rule = render(PROSE, DiagnosticList.of(List.of(diagnostic)), sources).lines().findFirst()
                .orElseThrow();

        assertThat(rule)
                .isEqualTo("-- VALUE IS NOT AN INTEGER [MC2004] ----------------------------------- net.mcfg")
                .hasSize(80);
    }

    @Test
    @DisplayName("elides long wide titles and near-maximum identifier codes within the rule")
    void elidesLongTitlesAndIdentifiers() {
        final CodeSpace longSpace = CodeSpace.numeric("LT").build();
        final DiagnosticCode longCode = longSpace.declare("LT0001", Severity.ERROR,
                "界".repeat(2_500) + '\u0001');
        final CodeSpace identifierSpace = CodeSpace.identifier("a".repeat(32)).build();
        final DiagnosticCode identifierCode = identifierSpace.declare(
                "a".repeat(32) + ':' + "A".repeat(64), Severity.ERROR, "title");
        final HumanRenderer renderer = PROSE.toBuilder().maxWidth(40).footer(false).build();

        final String longRule = render(renderer, DiagnosticList.of(List.of(
                Diagnostic.builder(longCode, Message.text("bad")).build())), SourceMap.create())
                .lines().findFirst().orElseThrow();
        final String identifierRule = render(renderer, DiagnosticList.of(List.of(
                Diagnostic.builder(identifierCode, Message.text("bad")).build())), SourceMap.create())
                .lines().findFirst().orElseThrow();

        assertAll(
                () -> assertThat(TextWidth.displayWidth(longRule, 0, longRule.length(), 4, GlyphSet.ASCII))
                        .isEqualTo(40),
                () -> assertThat(longRule).contains("...", "<U+0001>"),
                () -> assertThat(identifierRule)
                        .isEqualTo("-- ... [aaaaaaaaaaaa...AAAAAAAAAAAA] ---")
                        .hasSize(40));
    }

    @Test
    @DisplayName("uses the severity title for codeless diagnostics")
    void rendersSeverityTitleWithoutACode() {
        final HumanRenderer renderer = proseWithoutFooter();

        assertAll(
                () -> assertThat(firstLine(renderer, Severity.WARNING)).startsWith("-- WARNING "),
                () -> assertThat(firstLine(renderer, Severity.HINT)).startsWith("-- HINT "),
                () -> assertThat(firstLine(renderer, Severity.INFO)).startsWith("-- INFO "),
                () -> assertThat(firstLine(renderer, Severity.BUG)).startsWith("-- INTERNAL ERROR "));
    }

    @Test
    @DisplayName("keeps a path with three remaining dashes and moves a one-column-longer path")
    void movesALongPathToItsOwnLine() {
        final SourceMap fitSources = SourceMap.create();
        final SourceUnit fitUnit = fitSources.addRoot(SourceText.of("a".repeat(67), "x"));
        final SourceMap movedSources = SourceMap.create();
        final SourceUnit movedUnit = movedSources.addRoot(SourceText.of("a".repeat(68), "x"));
        final HumanRenderer renderer = proseWithoutFooter();

        final String fit = render(renderer,
                DiagnosticList.of(List.of(Diagnostic.error(fitUnit.span(), "bad"))), fitSources);
        final String moved = render(renderer,
                DiagnosticList.of(List.of(Diagnostic.error(movedUnit.span(), "bad"))), movedSources);

        assertAll(
                () -> assertThat(fit.lines().findFirst().orElseThrow()).isEqualTo(
                        "-- ERROR --- aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"),
                () -> assertThat(moved.lines().limit(2).toList()).containsExactly(
                        "-- ERROR -----------------------------------------------------------------------",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
    }

    @Test
    @DisplayName("renders a locationless diagnostic as a title and message only")
    void rendersLocationlessDiagnostics() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad")).build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), SourceMap.create()))
                .isEqualTo("""
                        -- ERROR -----------------------------------------------------------------------

                        Bad.

                        """);
    }

    @Test
    @DisplayName("uses the Unicode gutter while retaining ASCII title dashes")
    void usesUnicodeGutterAndCarets() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final HumanRenderer renderer = PROSE.toBuilder().glyphs(GlyphSet.UNICODE).footer(false).build();
        final String output = render(renderer,
                DiagnosticList.of(List.of(Diagnostic.error(unit.span(4, 5), "bad"))), sources);

        assertAll(
                () -> assertThat(output).contains("1│ 1 + * 2\n       ━\n"),
                () -> assertThat(output.lines().findFirst().orElseThrow()).contains("---"),
                () -> assertThat(output).doesNotContain("╰╴"));
    }

    @Test
    @DisplayName("retains existing terminators and never capitalizes leading argument text")
    void appendsNoPeriodToTerminatedSentences() {
        final Message argumentFirst = Message.format(MessageTemplate.of("{key} must be set"),
                Arg.code("key", "key"));
        final HumanRenderer renderer = proseWithoutFooter();

        assertAll(
                () -> assertThat(renderMessage(renderer, Message.text("is this a port?")))
                        .contains("\nIs this a port?\n"),
                () -> assertThat(renderMessage(renderer, Message.text("`port` must be set")))
                        .contains("\n`port` must be set.\n"),
                () -> assertThat(renderMessage(renderer, argumentFirst)).contains("\nkey must be set.\n"));
    }

    @Test
    @DisplayName("drops an empty message block without leaving a second blank line")
    void dropsTheMessageBlockWhenTheMessageIsEmpty() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("\n\r"))
                .primary(unit.span(), null)
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR ----------------------------------------------------------------- input

                1| x
                   ^

                """);
    }

    @Test
    @DisplayName("renders literal headline continuations without leading blank rows")
    void rendersLiteralHeadlineContinuations() {
        final HumanRenderer renderer = proseWithoutFooter();

        assertAll(
                () -> assertThat(renderMessage(renderer, Message.text("a\nb"))).isEqualTo("""
                        -- ERROR -----------------------------------------------------------------------

                        A
                        b.

                        """),
                () -> assertThat(renderMessage(renderer, Message.text("\nabc"))).isEqualTo("""
                        -- ERROR -----------------------------------------------------------------------

                        Abc.

                        """),
                () -> assertThat(renderMessage(renderer, Message.text("abc\n\ndef"))).isEqualTo("""
                        -- ERROR -----------------------------------------------------------------------

                        Abc

                        def.

                        """),
                () -> assertThat(renderMessage(renderer, Message.text("  \nabc"))).isEqualTo("""
                        -- ERROR -----------------------------------------------------------------------

                        Abc.

                        """));
    }

    @Test
    @DisplayName("renders multi-line label lanes without annotation bars")
    void rendersMultiLineLabelLanes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "aaa\nbbb\nccc"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(1, 10), "this whole region")
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR ----------------------------------------------------------------- input

                Bad.

                1|   aaa
                   /__
                2| | bbb
                3|   ccc
                   |__^
                This whole region.

                """);
    }

    @Test
    @DisplayName("introduces every secondary source section with its location")
    void rendersSecondSectionIntroLine() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("first.calc", "x"));
        final SourceUnit second = sources.addRoot(SourceText.of("other.calc", "y"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(first.span(), "first")
                .secondary(second.span(), "second")
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources))
                .contains("\nIn other.calc:1:1:\n");
    }

    @Test
    @DisplayName("uses prose expansion and include provenance sentences")
    void rendersProvenanceSentences() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.mcfg", "include\n"));
        final SourceUnit included = sources.addIncluded(root.span(), SourceText.of("included.mcfg", "M()"),
                ResourceId.parse("file:///included.mcfg"));
        final SourceUnit expanded = sources.beginExpansion(included.span(), "default_port", ExpansionKind.OBJECT_MACRO)
                .appendSynthesized("x")
                .finish();

        final String output = render(proseWithoutFooter(),
                DiagnosticList.of(List.of(Diagnostic.error(expanded.span(), "bad"))), sources);

        assertThat(output).contains(
                "This comes from the expansion of `default_port`.",
                "This file is included from main.mcfg:1:1.");
    }

    @Test
    @DisplayName("renders located prose trace frames and their elision row")
    void rendersTraceFramesAndElision() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic.Builder builder = Diagnostic.builder(Severity.ERROR, Message.text("trace"));
        for (int index = 1; index <= 7; index++) {
            if (builder.trace(new TraceFrame(Message.text("frame " + index), unit.span())) != builder) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        final HumanRenderer renderer = proseWithoutFooter().toBuilder().traceLimit(4).build();

        assertThat(render(renderer, DiagnosticList.of(List.of(builder.build())), sources)).contains(
                "Note: In frame 1 at input:1:1.",
                "Note: In frame 2 at input:1:1.",
                "Note: ... 3 frames skipped ...",
                "Note: In frame 6 at input:1:1.",
                "Note: In frame 7 at input:1:1.");
    }

    @Test
    @DisplayName("renders prose provenance and fold rows at column zero")
    void rendersProseProvenanceAndFoldRows() {
        final SourceMap includeSources = SourceMap.create();
        final SourceUnit root = includeSources.addRoot(SourceText.of("root", "include"));
        SourceUnit included = root;
        for (int index = 1; index <= 5; index++) {
            included = includeSources.addIncluded(included.span(), SourceText.of("included" + index, "x"),
                    ResourceId.parse("file:///included" + index));
        }
        final HumanRenderer elidingRenderer = proseWithoutFooter().toBuilder().backtraceLimit(2).build();
        final String includes = render(elidingRenderer,
                DiagnosticList.of(List.of(Diagnostic.error(included.span(), "include"))), includeSources);

        final SourceMap foldingSources = SourceMap.create();
        final SourceUnit lines = foldingSources.addRoot(SourceText.of("lines", "a\nb\nc\nd\ne\n"));
        final Diagnostic.Builder sections = Diagnostic.builder(Severity.ERROR, Message.text("sections"))
                .primary(lines.span(0, 1), null);
        for (int index = 1; index < 5; index++) {
            if (sections.secondary(lines.span(index * 2, index * 2 + 1), "line") != sections) {
                throw new AssertionError("diagnostic builder stopped returning itself");
            }
        }
        final Suggestion suggestion = Suggestion.replace(lines.span(), "A\nB\nC\nD\nE\n", "replace all");
        final Diagnostic diff = Diagnostic.builder(Severity.ERROR, Message.text("diff"))
                .primary(lines.span(0, 1), null)
                .suggest(suggestion)
                .build();
        final HumanRenderer foldingRenderer = proseWithoutFooter().toBuilder().snippetLineLimit(4).build();
        final String sectionsOutput = render(foldingRenderer, DiagnosticList.of(List.of(sections.build())),
                foldingSources);
        final String diffOutput = render(proseWithoutFooter(), DiagnosticList.of(List.of(diff)), foldingSources);

        assertAll(
                () -> assertThat(includes).contains("Note: ... 3 more include levels ..."),
                () -> assertThat(sectionsOutput).contains("... 1 more lines"),
                () -> assertThat(diffOutput).contains("... 2 more changed lines"));
    }

    @Test
    @DisplayName("renders prose expansion name elision and backtrace fold rows")
    void rendersExpansionElisionAndFoldRows() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit call = sources.addRoot(SourceText.of("call", "x"));
        final SourceUnit first = sources.beginExpansion(call.span(), "M1", ExpansionKind.OBJECT_MACRO)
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
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.error(fifth.span(), "bad")));
        final HumanRenderer namesRenderer = proseWithoutFooter().toBuilder().backtraceLimit(2).build();
        final HumanRenderer foldRenderer = namesRenderer.toBuilder().macroBacktrace(true).build();
        final String nameElision = "This comes from the expansion of `M5` (which comes from the expansion of "
                + "... 3 more ..., `M1`).";

        assertAll(
                () -> assertThat(render(namesRenderer, diagnostics, sources)).contains(nameElision),
                () -> assertThat(render(foldRenderer, diagnostics, sources)).contains(
                        "... 3 expansions skipped (backtrace limit 2) ..."));
    }

    @Test
    @DisplayName("renders suggestion explanations and changed rows as separate blocks")
    void rendersSuggestionDiff() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "a\nb\nold\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(4, 7), null)
                .suggest(Suggestion.replace(unit.span(4, 7), "new", "replace the value"))
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources))
                .contains("""
                        Hint: Replace the value.

                        3- old
                        3+ new
                        """);
    }

    @Test
    @DisplayName("renders changed rows from each suggested source unit")
    void rendersSuggestionDiffAcrossUnits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("one.calc", "aaa"));
        final SourceUnit second = sources.addRoot(SourceText.of("two.calc", "ccc"));
        final Suggestion suggestion = Suggestion.of(Message.text("replace both"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(second.span(), "CCC"), TextEdit.replace(first.span(), "AAA")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(first.span(), null)
                .suggest(suggestion)
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR -------------------------------------------------------------- one.calc

                Bad.

                1| aaa
                   ^^^

                Hint: Replace both.

                1- aaa
                1+ AAA
                In two.calc:1:1:
                1- ccc
                1+ CCC

                """);
    }

    @Test
    @DisplayName("never embeds an inline-eligible suggestion in a prose label")
    void neverInlinesASuggestion() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "old"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), "anchor")
                .suggest(Suggestion.replace(unit.span(), "new", "replace it"))
                .build();

        final String output = render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources);

        assertAll(
                () -> assertThat(output).contains("Anchor.\n\nHint: Replace it.\n\n1- old\n1+ new\n"),
                () -> assertThat(output).doesNotContain("help: replace it"));
    }

    @Test
    @DisplayName("omits tool-only suggestions without leaving a prose block separator")
    void omitsToolOnlySuggestions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "old"));
        final Suggestion suggestion = Suggestion.replace(unit.span(), "new", "apply automatically")
                .withStyle(SuggestionStyle.TOOL_ONLY);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), null)
                .suggest(suggestion)
                .build();

        assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(diagnostic)), sources)).isEqualTo("""
                -- ERROR ----------------------------------------------------------------- input

                Bad.

                1| old
                   ^^^

                """);
    }

    @Test
    @DisplayName("renders prose counting and explanation footer variants")
    void rendersFooterVariants() throws IOException {
        final HumanRenderer renderer = PROSE.toBuilder().explainCommand("calc --explain").build();
        final StringBuilder errors = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("e")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("w1")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("w2")).build())), errors);
        final StringBuilder warning = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.WARNING, Message.text("w")).build())), warning);
        final CodeSpace space = CodeSpace.numeric("MC").explanations(code -> "# " + code.id()).build();
        final DiagnosticCode firstCode = space.declare("MC2004", Severity.ERROR, "first");
        final DiagnosticCode secondCode = space.declare("MC2005", Severity.ERROR, "second");
        final StringBuilder one = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(firstCode, Message.text("e")).build())), one);
        final StringBuilder many = new StringBuilder();
        renderer.renderFooter(DiagnosticList.of(List.of(
                Diagnostic.builder(firstCode, Message.text("e")).build(),
                Diagnostic.builder(secondCode, Message.text("e")).build())), many);

        assertAll(
                () -> assertThat(errors).hasToString(
                        "Error: Aborting due to 1 previous error; 2 warnings emitted.\n"),
                () -> assertThat(warning).hasToString("Warning: 1 warning emitted.\n"),
                () -> assertThat(one).hasToString("""
                        Error: Aborting due to 1 previous error.
                        For more information about this error, try `calc --explain MC2004`.
                        """),
                () -> assertThat(many).hasToString("""
                        Error: Aborting due to 2 previous errors.
                        Some errors have detailed explanations: MC2004, MC2005.
                        For more information about an error, try `calc --explain MC2004`.
                        """));
    }

    @Test
    @DisplayName("emits no trailing spaces across source child and diff rows")
    void emitsNoTrailingSpaces() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input ", "\nold "));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad  \nnext"))
                .primary(unit.span(0, 0), "")
                .secondary(unit.span(0, 4), "multi-line label")
                .help("")
                .suggest(Suggestion.replace(unit.span(1, 4), "", "change"))
                .build();

        final String output = render(PROSE, DiagnosticList.of(List.of(diagnostic)), sources);

        assertThat(output.lines()).allSatisfy((final String line) -> assertThat(line).doesNotEndWith(" "));
    }

    @Test
    @DisplayName("emits no trailing spaces across an eight-fixture prose corpus")
    void emitsNoTrailingSpacesAcrossTheProseCorpus() {
        final SourceMap sourceRows = SourceMap.create();
        final SourceUnit sourceRow = sourceRows.addRoot(SourceText.of("source ", "text "));
        final SourceMap labelRows = SourceMap.create();
        final SourceUnit labelRow = labelRows.addRoot(SourceText.of("label", "text "));
        final SourceMap childRows = SourceMap.create();
        final SourceUnit childRow = childRows.addRoot(SourceText.of("child", "text"));
        final SourceMap diffRows = SourceMap.create();
        final SourceUnit diffRow = diffRows.addRoot(SourceText.of("diff", "old "));
        final SourceMap secondaryRows = SourceMap.create();
        final SourceUnit first = secondaryRows.addRoot(SourceText.of("first", "one"));
        final SourceUnit second = secondaryRows.addRoot(SourceText.of("second", "two "));
        final HumanRenderer renderer = proseWithoutFooter();
        final List<String> outputs = List.of(
                renderMessage(renderer, Message.text("message  ")),
                renderMessage(renderer, Message.text("message  \ncontinuation  ")),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.error(sourceRow.span(), "message"))), sourceRows),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.builder(Severity.ERROR, Message.text("message"))
                        .primary(labelRow.span(), "label  ")
                        .build())), labelRows),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.builder(Severity.ERROR, Message.text("message"))
                        .primary(childRow.span(), null)
                        .note("note  ")
                        .help("help  ")
                        .build())), childRows),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.builder(Severity.ERROR, Message.text("message"))
                        .primary(diffRow.span(), null)
                        .suggest(Suggestion.replace(diffRow.span(), "new ", "replace  "))
                        .build())), diffRows),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.builder(Severity.ERROR, Message.text("message"))
                        .primary(first.span(), null)
                        .secondary(second.span(), "second  ")
                        .build())), secondaryRows),
                render(renderer, DiagnosticList.of(List.of(Diagnostic.builder(Severity.ERROR, Message.text("message"))
                        .primary(sourceRow.span(), null)
                        .suggest(Suggestion.replace(sourceRow.span(), "new", "replace"))
                        .build())), sourceRows));

        assertThat(outputs).allSatisfy((final String output) -> assertThat(output.lines())
                .allSatisfy((final String line) -> assertThat(line).doesNotEndWith(" ")));
    }

    @Test
    @DisplayName("renders identically under a Turkish default locale")
    void rendersDeterministicallyUnderAnyDefaultLocale() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode code = space.declare("MC2004", Severity.ERROR, "invalid port");
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("invalid port")).build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));
        final String before = render(PROSE, diagnostics, SourceMap.create());
        final Locale previous = Locale.getDefault();
        final String after;
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            after = render(PROSE, diagnostics, SourceMap.create());
        } finally {
            Locale.setDefault(previous);
        }

        assertAll(
                () -> assertThat(after).isEqualTo(before),
                () -> assertThat(after).contains("INVALID PORT").doesNotContain("İNVALİD PORT"));
    }

    @Test
    @DisplayName("anonymizes source and diff line numbers with LL gutters")
    void anonymizesLineNumbers() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "old"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), null)
                .suggest(Suggestion.replace(unit.span(), "new", "change"))
                .build();
        final HumanRenderer renderer = PROSE.toBuilder().anonymizeLineNumbers(true).footer(false).build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), sources))
                .contains("LL| old", "LL- old", "LL+ new");
    }

    @Test
    @DisplayName("caps the prose title rule at eighty display columns")
    void rendersMaxWidthRuleWidths() {
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("bad")).build()));

        assertAll(
                () -> assertThat(ruleAtWidth(40, diagnostics)).hasSize(40),
                () -> assertThat(ruleAtWidth(80, diagnostics)).hasSize(80),
                () -> assertThat(ruleAtWidth(100, diagnostics)).hasSize(80),
                () -> assertThat(ruleAtWidth(1000, diagnostics)).hasSize(80));
    }

    @Test
    @DisplayName("keeps unknown and invalid locations visible in the title block")
    void keepsDegradedLocationsInTheRule() {
        final SourceMap unknownSources = SourceMap.create();
        final Diagnostic unknown = Diagnostic.error(Span.of(SourceId.of(7), 5, 9), "bad");
        final SourceMap invalidSources = SourceMap.create();
        final SourceUnit unit = invalidSources.addRoot(SourceText.of("net.mcfg", "small"));
        final Diagnostic invalid = Diagnostic.error(Span.of(unit.id(), 5, 900), "bad");

        assertAll(
                () -> assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(unknown)), unknownSources))
                        .contains("<unknown source #7> (5..9)"),
                () -> assertThat(render(proseWithoutFooter(), DiagnosticList.of(List.of(invalid)), invalidSources))
                        .contains("net.mcfg: (invalid span 5..900)"));
    }

    @Test
    @DisplayName("applies prose title note hint and primary-underline terminal roles")
    void colorsProseRoles() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input", "x"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad"))
                .primary(unit.span(), null)
                .note("note")
                .help("help")
                .build();
        final HumanRenderer renderer = PROSE.toBuilder().color(ColorMode.ALWAYS).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), sources);

        assertThat(output).contains(
                "\u001B[36m-- \u001B[0m",
                "\u001B[1;31m^\u001B[0m",
                "\u001B[1;32mNote:\u001B[0m",
                "\u001B[1;36mHint:\u001B[0m");
    }

    @Test
    @DisplayName("styles the complete prose title rule including its dashes")
    void colorsTheCompleteProseTitleRule() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("bad")).build();
        final HumanRenderer renderer = proseWithoutFooter().toBuilder().color(ColorMode.ALWAYS).build();

        assertThat(render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create())).startsWith(
                "\u001B[36m-- \u001B[0m\u001B[36mERROR\u001B[0m\u001B[36m \u001B[0m"
                        + "\u001B[36m"
                        + "-----------------------------------------------------------------------\u001B[0m\n");
    }

    @Test
    @DisplayName("links only the visible code id inside prose title brackets")
    void hyperlinksTheProseCodeId() {
        final CodeSpace space = CodeSpace.numeric("MC")
                .documentationBase(URI.create("https://example.test/codes/"))
                .build();
        final DiagnosticCode code = space.declare("MC2004", Severity.ERROR, "bad value");
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("bad")).build();
        final HumanRenderer renderer = PROSE.toBuilder().hyperlinks(true).footer(false).build();

        final String output = render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());

        assertThat(output).startsWith("-- BAD VALUE [\u001B]8;;https://example.test/codes/MC2004\u001B\\MC2004"
                + "\u001B]8;;\u001B\\] ");
    }

    /**
     * Returns a deterministic prose renderer without aggregate footer output.
     *
     * @return immutable prose renderer
     */
    @NotNull
    private static HumanRenderer proseWithoutFooter() {
        return PROSE.toBuilder().footer(false).build();
    }

    /**
     * Renders one codeless locationless severity and returns its title row.
     *
     * @param renderer prose renderer
     * @param severity severity to render
     * @return first output row
     */
    @NotNull
    private static String firstLine(@NotNull final HumanRenderer renderer, @NotNull final Severity severity) {
        final Diagnostic diagnostic = Diagnostic.builder(severity, Message.text("message")).build();
        return render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create())
                .lines().findFirst().orElseThrow();
    }

    /**
     * Renders one structured locationless message.
     *
     * @param renderer prose renderer
     * @param message structured message
     * @return complete output
     */
    @NotNull
    private static String renderMessage(@NotNull final HumanRenderer renderer, @NotNull final Message message) {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, message).build();
        return render(renderer, DiagnosticList.of(List.of(diagnostic)), SourceMap.create());
    }

    /**
     * Returns a locationless title rule at one configured width.
     *
     * @param width renderer width
     * @param diagnostics fixed diagnostic list
     * @return first output row
     */
    @NotNull
    private static String ruleAtWidth(final int width, @NotNull final DiagnosticList diagnostics) {
        final HumanRenderer renderer = PROSE.toBuilder().maxWidth(width).footer(false).build();
        return render(renderer, diagnostics, SourceMap.create()).lines().findFirst().orElseThrow();
    }

    /**
     * Renders one immutable list without exposing append failures.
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
}
