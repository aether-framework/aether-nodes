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
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies raw semantic records, physical locations, edit mapping, escaping and origin output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RawRendererTest {

    @Test
    @DisplayName("renders every semantic child kind in deterministic model order")
    void rendersCompleteDiagnostic() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file.cfg", "abcd\nefgh\n"));
        final Suggestion suggestion = Suggestion.of(
                Message.text("replace both"), Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(unit.span(0, 1), "A"),
                        TextEdit.replace(unit.span(6, 7), "G")));
        final Note note = Note.of(NoteKind.NOTE, Message.text("located note"),
                List.of(Label.secondary(unit.span(5, 6), "")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("headline"))
                .code(ReportingCodes.RENDER_FAILURE)
                .primary(unit.span(1, 2), "anchor")
                .secondary(unit.span(5, 6), "support")
                .child(note)
                .help("plain help")
                .suggest(suggestion)
                .trace(new TraceFrame(Message.text("called here"), unit.span(2, 3)))
                .tag(DiagnosticTag.DEPRECATED)
                .tag(DiagnosticTag.UNNECESSARY)
                .build();

        assertThat(render(diagnostic, sources, RawRenderer.standard())).isEqualTo("""
                file.cfg:1:2-1:3: error AN1120 "headline"
                  label secondary file.cfg:2:1-2:2 "support"
                  note file.cfg:2:1-2:2 "located note"
                  help - "plain help"
                  fix MACHINE_APPLICABLE file.cfg:1:1-1:2 "A"
                  fix MACHINE_APPLICABLE file.cfg:2:2-2:3 "G"
                  trace file.cfg:1:3-1:4 "called here"
                  tag unnecessary
                  tag deprecated
                """);
    }

    @Test
    @DisplayName("locationless unknown invalid and bug headers use stable single-field spellings")
    void rendersHeaderEdgeCases() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file", "x"));
        final Diagnostic locationless = Diagnostic.builder(Severity.BUG, Message.text("broken")).build();
        final Diagnostic unknown = Diagnostic.error(Span.of(SourceId.of(7), 5, 9), "unknown");
        final Diagnostic invalid = Diagnostic.error(Span.of(unit.id(), 0, 9), "invalid");

        assertAll(
                () -> assertThat(render(locationless, sources, RawRenderer.standard()))
                        .isEqualTo("-: bug - \"broken\"\n"),
                () -> assertThat(render(unknown, sources, RawRenderer.standard()))
                        .isEqualTo("\"<unknown source #7>:5..9\": error - \"unknown\"\n"),
                () -> assertThat(render(invalid, sources, RawRenderer.standard()))
                        .isEqualTo("\"file:(invalid span 0..9)\": error - \"invalid\"\n"));
    }

    @Test
    @DisplayName("raw locations remain physical when presumed line remaps are registered")
    void ignoresPresumedLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("physical", "a\nb\nc\n"));
        sources.setLineRemaps(unit.id(), List.of(new de.splatgames.aether.nodes.source.LineRemap(
                2, 50, "virtual")));

        assertThat(render(Diagnostic.error(unit.span(4, 5), "mapped"), sources, RawRenderer.standard()))
                .isEqualTo("physical:3:1-3:2: error - \"mapped\"\n");
    }

    @Test
    @DisplayName("formatted messages retain canonical raw argument maps rather than wording")
    void rendersFormattedMessagesRaw() {
        final de.splatgames.aether.nodes.diagnostic.message.MessageTemplate template =
                de.splatgames.aether.nodes.diagnostic.message.MessageTemplate.of("hello {name}");
        final Message message = template.bind(
                de.splatgames.aether.nodes.diagnostic.message.Arg.text("name", "world"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.INFO, message).build();

        assertThat(render(diagnostic, SourceMap.create(), RawRenderer.standard()))
                .isEqualTo("-: info - {name=\"world\"}\n");
    }

    @Test
    @DisplayName("replacement escaping names quotes slashes whitespace C1 controls and lone surrogates")
    void escapesReplacementText() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file", "x"));
        final String replacement = "\"\\\t\n" + Character.toString(0x85) + "\uD83D";
        final Suggestion suggestion = Suggestion.of(
                Message.text("replace"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(unit.span(), replacement)));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("broken"))
                .primary(unit.span(), null)
                .suggest(suggestion)
                .build();

        assertThat(render(diagnostic, sources, RawRenderer.standard()))
                .isEqualTo("""
                        file:1:1-1:2: error - "broken"
                          fix MAYBE_INCORRECT file:1:1-1:2 "\\\"\\\\\\t\\n\\u0085\\uD83D"
                        """);
    }

    @Test
    @DisplayName("macro definition suggestions produce one unmappable record")
    void rendersUnmappableSuggestionOnce() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "argBODY"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(0, 3), "M", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(3, 7), SegmentRole.DEFINITION)
                .finish();
        final Suggestion suggestion = Suggestion.of(
                Message.text("body"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(expanded.span(4, 5), "x")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("broken"))
                .primary(expanded.span(0, 1), null)
                .suggest(suggestion)
                .build();

        assertThat(render(diagnostic, sources, RawRenderer.standard()))
                .endsWith("  fix unmappable\n");
    }

    @Test
    @DisplayName("enabled origins reuse the anchor resolution and preserve innermost-first order")
    void rendersOriginFrames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        final SourceUnit outer = sources.beginExpansion(
                        root.span(), "outer", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit inner = sources.beginExpansion(
                        outer.span(), "inner", ExpansionKind.OBJECT_MACRO)
                .appendCopied(outer.span(), SegmentRole.ARGUMENT)
                .finish();
        final Diagnostic diagnostic = Diagnostic.error(inner.span(), "nested");

        assertThat(render(diagnostic, sources, RawRenderer.builder().includeOrigins(true).build()))
                .isEqualTo("""
                        root:1:1-1:2: error - "nested"
                          origin expanded inner root:1:1-1:2
                          origin expanded outer root:1:1-1:2
                        """);
    }

    @Test
    @DisplayName("quotes whitespace-bearing location and origin-name fields")
    void quotesWhitespaceBearingLocationAndOriginFields() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("my file.cfg", "x"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(), "macro name", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final Diagnostic diagnostic = Diagnostic.error(expanded.span(), "boom");

        assertThat(render(diagnostic, sources, RawRenderer.builder().includeOrigins(true).build()))
                .isEqualTo("""
                        "my file.cfg:1:1-1:2": error - "boom"
                          origin expanded "macro name" "my file.cfg:1:1-1:2"
                        """);
    }

    @Test
    @DisplayName("repeated occurrences of one span resolve and format only once")
    void cachesDistinctSpanLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file", "x"));
        final AtomicInteger calls = new AtomicInteger();
        final RawRenderer renderer = RawRenderer.builder()
                .pathFormatter((final SourceUnit formatted) -> {
                    calls.incrementAndGet();
                    return formatted.name();
                })
                .build();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("same span"))
                .primary(unit.span(), null)
                .secondary(unit.span(), "support")
                .build();

        final String output = render(diagnostic, sources, renderer);

        assertAll(
                () -> assertThat(output).contains("file:1:1-1:2: error"),
                () -> assertThat(output).contains("label secondary file:1:1-1:2"),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("standard renderer is shared builders are independent and output is deterministic")
    void exposesStableFactoriesAndDeterminism() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.INFO, Message.text("same")).build();
        final RawRenderer built = RawRenderer.builder().includeOrigins(true).build();
        final String first = render(diagnostic, sources, RawRenderer.standard());
        final String second = render(diagnostic, sources, RawRenderer.standard());

        assertAll(
                () -> assertThat(RawRenderer.standard()).isSameAs(RawRenderer.standard()),
                () -> assertThat(built).isNotSameAs(RawRenderer.standard()),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(RawRenderer.standard().toString())
                        .isEqualTo("RawRenderer[includeOrigins=false]"));
    }

    @Test
    @DisplayName("renderer and builder public methods reject null arguments")
    void rejectsNullArguments() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("x")).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RawRenderer.standard().render(null, sources, new StringBuilder()))
                        .withMessage("diagnostic"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RawRenderer.standard().render(diagnostic, null, new StringBuilder()))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RawRenderer.standard().render(diagnostic, sources, null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RawRenderer.builder().pathFormatter(null)).withMessage("formatter"));
    }

    @NotNull
    private static String render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                 @NotNull final RawRenderer renderer) {
        return renderer.renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
    }
}
