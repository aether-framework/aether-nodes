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
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.source.LineRemap;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compact diagnostic output, location degradation, presumed positions and builder defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShortRendererTest {

    @Test
    @DisplayName("renders coded and uncoded diagnostics with exact compact syntax")
    void rendersCodedAndUncodedDiagnostics() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("net.cfg", "port = xx\n"));
        final Diagnostic coded = Diagnostic.builder(Severity.ERROR, Message.text("invalid port"))
                .code(ReportingCodes.RENDER_FAILURE)
                .primary(unit.span(7, 9), null)
                .build();
        final Diagnostic uncoded = Diagnostic.warning(unit.span(0, 4), "old port");

        assertAll(
                () -> assertThat(render(coded, sources, ShortRenderer.standard()))
                        .isEqualTo("net.cfg:1:8: error[AN1120]: invalid port\n"),
                () -> assertThat(render(uncoded, sources, ShortRenderer.standard()))
                        .isEqualTo("net.cfg:1:1: warning: old port\n"));
    }

    @Test
    @DisplayName("locationless unknown unresolvable and invalid anchors degrade explicitly")
    void degradesLocationFailures() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.cfg", "abc"));
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("generated", "x"), "generated", null);
        final Diagnostic locationless = Diagnostic.builder(Severity.ERROR, Message.text("none")).build();
        final Diagnostic unknown = Diagnostic.error(Span.of(SourceId.of(7), 5, 9), "unknown");
        final Diagnostic invalid = Diagnostic.error(Span.of(root.id(), 1, 90), "invalid");
        final Diagnostic unresolved = Diagnostic.error(synthetic.span(), "detached");

        assertAll(
                () -> assertThat(render(locationless, sources, ShortRenderer.standard()))
                        .isEqualTo("error: none\n"),
                () -> assertThat(render(unknown, sources, ShortRenderer.standard()))
                        .isEqualTo("<unknown source #7>: error: unknown (5..9)\n"),
                () -> assertThat(render(invalid, sources, ShortRenderer.standard()))
                        .isEqualTo("root.cfg: error: invalid (invalid span 1..90)\n"),
                () -> assertThat(render(unresolved, sources, ShortRenderer.standard()))
                        .isEqualTo("error: detached\n"));
    }

    @Test
    @DisplayName("empty files terminal positions CRLF and astral columns use source line maps")
    void rendersPositionEdgeCases() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit empty = sources.addRoot(SourceText.of("empty", ""));
        final SourceUnit trailing = sources.addRoot(SourceText.of("trailing", "abc\n"));
        final SourceUnit crlf = sources.addRoot(SourceText.of("crlf", "a\r\nb"));
        final SourceUnit astral = sources.addRoot(SourceText.of("astral", "😀x"));

        assertAll(
                () -> assertThat(render(Diagnostic.error(empty.span(), "empty"), sources, ShortRenderer.standard()))
                        .isEqualTo("empty:1:1: error: empty\n"),
                () -> assertThat(render(Diagnostic.error(trailing.span(4, 4), "end"), sources,
                        ShortRenderer.standard())).isEqualTo("trailing:2:1: error: end\n"),
                () -> assertThat(render(Diagnostic.error(crlf.span(2, 2), "between"), sources,
                        ShortRenderer.standard())).isEqualTo("crlf:1:2: error: between\n"),
                () -> assertThat(render(Diagnostic.error(astral.span(2, 3), "point"), sources,
                        ShortRenderer.standard())).isEqualTo("astral:1:2: error: point\n"),
                () -> assertThat(render(Diagnostic.error(astral.span(2, 3), "utf16"), sources,
                        ShortRenderer.builder().columnUnit(ColumnUnit.UTF16).build()))
                        .isEqualTo("astral:1:3: error: utf16\n"));
    }

    @Test
    @DisplayName("presumed locations replace line and optional name while physical mode ignores them")
    void appliesPresumedLocations() {
        final SourceMap sources = SourceMap.create();
        final String text = "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n";
        final SourceUnit unit = sources.addRoot(SourceText.of("physical.cfg", text));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
        final int offset = text.indexOf("e\n");
        final Diagnostic diagnostic = Diagnostic.error(unit.span(offset, offset + 1), "mapped");

        assertAll(
                () -> assertThat(render(diagnostic, sources, ShortRenderer.standard()))
                        .isEqualTo("virtual.cfg:102:1: error: mapped\n"),
                () -> assertThat(render(diagnostic, sources,
                        ShortRenderer.builder().presumedLocations(false).build()))
                        .isEqualTo("physical.cfg:6:1: error: mapped\n"));
    }

    @Test
    @DisplayName("unnamed presumed remaps retain the configured physical path")
    void keepsFormattedPathForUnnamedRemap() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("physical.cfg", "a\nb\nc\n"));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(2, 50, null)));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "mapped");
        final ShortRenderer renderer = ShortRenderer.builder()
                .pathFormatter((final SourceUnit ignored) -> "chosen/path.cfg")
                .build();

        assertThat(render(diagnostic, sources, renderer))
                .isEqualTo("chosen/path.cfg:50:1: error: mapped\n");
    }

    @Test
    @DisplayName("a sweep during presumed lookup falls back to the captured physical location")
    void fallsBackToPhysicalLocationWhenUnitIsSweptDuringPresumedLookup() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("physical.cfg", "a\nb"));
        sources.setLineRemaps(unit.id(), List.of(new LineRemap(1, 100, "virtual.cfg")));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "mapped");
        final ShortRenderer renderer = ShortRenderer.builder()
                .pathFormatter((final SourceUnit ignored) -> {
                    sources.sweep((final SourceUnit root) -> false);
                    return "captured.cfg";
                })
                .build();

        assertThat(render(diagnostic, sources, renderer))
                .isEqualTo("captured.cfg:2:1: error: mapped\n");
    }

    @Test
    @DisplayName("enabled notes use their first label or fall back to the diagnostic anchor")
    void rendersNotesInOrder() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file.cfg", "abc\ndef"));
        final Note located = Note.of(NoteKind.NOTE, Message.text("at second line"),
                List.of(Label.secondary(unit.span(4, 5), "")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("headline"))
                .primary(unit.span(1, 2), null)
                .child(located)
                .help("try again")
                .build();

        assertThat(render(diagnostic, sources, ShortRenderer.builder().includeNotes(true).build()))
                .isEqualTo("""
                        file.cfg:1:2: error: headline
                        file.cfg:2:1: note: at second line
                        file.cfg:1:2: help: try again
                        """);
    }

    @Test
    @DisplayName("each append receives an immutable assembled output line")
    void writesStableLinesToRetainingAppendable() throws IOException {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("my file.cfg", "abc"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("boom"))
                .primary(unit.span(0, 1), null)
                .note("first note")
                .help("second note")
                .build();
        final RetainingAppendable out = new RetainingAppendable();

        ShortRenderer.builder().includeNotes(true).build().render(diagnostic, sources, out);

        assertThat(out.parts).containsExactly(
                "my file.cfg:1:1: error: boom\n",
                "my file.cfg:1:1: note: first note\n",
                "my file.cfg:1:1: help: second note\n");
    }

    @Test
    @DisplayName("messages remain one line and expose rather than apply bidi controls")
    void sanitizesHeadlineAndNotes() {
        final SourceMap sources = SourceMap.create();
        final String message = "line\nname" + Character.toString(0x202E);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text(message))
                .help("help\r\nnext")
                .build();

        assertThat(render(diagnostic, sources, ShortRenderer.builder().includeNotes(true).build()))
                .isEqualTo("error: line name<U+202E>\nhelp: help next\n");
    }

    @Test
    @DisplayName("first primary label anchors output even after an earlier secondary label")
    void usesFirstPrimaryAnchor() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("file", "abc"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("anchor"))
                .label(Label.secondary(unit.span(0, 1), "secondary"))
                .label(Label.primary(unit.span(2, 3)))
                .build();

        assertThat(render(diagnostic, sources, ShortRenderer.standard()))
                .isEqualTo("file:1:3: error: anchor\n");
    }

    @Test
    @DisplayName("renderAll is deterministic concatenation and empty string rendering stays empty")
    void rendersListsDeterministically() {
        final SourceMap sources = SourceMap.create();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.HINT, Message.text("one")).build(),
                Diagnostic.builder(Severity.INFO, Message.text("two")).build(),
                Diagnostic.builder(Severity.WARNING, Message.text("three")).build()));

        final String first = ShortRenderer.standard().renderToString(diagnostics, sources);
        final String second = ShortRenderer.standard().renderToString(diagnostics, sources);

        assertAll(
                () -> assertThat(first).isEqualTo("hint: one\ninfo: two\nwarning: three\n"),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(ShortRenderer.standard()
                        .renderToString(DiagnosticList.empty(), sources)).isEmpty());
    }

    @Test
    @DisplayName("standard instances are shared and builders produce independent option snapshots")
    void exposesStableFactoriesAndSummary() {
        final ShortRenderer.Builder builder = ShortRenderer.builder().includeNotes(true);
        final ShortRenderer enabled = builder.build();
        final ShortRenderer disabled = builder.includeNotes(false).build();

        assertAll(
                () -> assertThat(ShortRenderer.standard()).isSameAs(ShortRenderer.standard()),
                () -> assertThat(enabled).isNotSameAs(disabled),
                () -> assertThat(ShortRenderer.standard().toString()).isEqualTo(
                        "ShortRenderer[columnUnit=CODE_POINT, includeNotes=false, presumedLocations=true]"),
                () -> assertThat(enabled.toString()).contains("includeNotes=true"));
    }

    @Test
    @DisplayName("path formatter exceptions propagate and null callback results name the unit")
    void propagatesPathFormatterFailures() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("unit.cfg", "x"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(), "broken");
        final ShortRenderer throwing = ShortRenderer.builder()
                .pathFormatter((final SourceUnit ignored) -> {
                    throw new IllegalStateException("formatter failed");
                })
                .build();
        final ShortRenderer returningNull = ShortRenderer.builder()
                .pathFormatter((final SourceUnit ignored) -> null)
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> render(diagnostic, sources, throwing))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessage("formatter failed"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> render(diagnostic, sources, returningNull))
                        .withMessage("pathFormatter returned null for unit.cfg"));
    }

    @Test
    @DisplayName("renderer and builder public methods reject null arguments")
    void rejectsNullArguments() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("x")).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ShortRenderer.standard().render(null, sources, new StringBuilder()))
                        .withMessage("diagnostic"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ShortRenderer.standard().render(diagnostic, null, new StringBuilder()))
                        .withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ShortRenderer.standard().render(diagnostic, sources, null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ShortRenderer.builder().columnUnit(null)).withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ShortRenderer.builder().pathFormatter(null)).withMessage("formatter"));
    }

    /**
     * Retains the precise character-sequence instances passed to it for output ownership assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RetainingAppendable implements Appendable {

        /**
         * Character sequences in their write order.
         */
        @NotNull
        private final List<CharSequence> parts = new ArrayList<>();

        /**
         * Creates an empty retaining appendable.
         */
        private RetainingAppendable() {
        }

        /**
         * Retains one complete sequence.
         *
         * @param sequence the sequence to retain, or {@code null}
         * @return this appendable
         */
        @Override
        public @NotNull Appendable append(@Nullable final CharSequence sequence) {
            this.parts.add(sequence == null ? "null" : sequence);
            return this;
        }

        /**
         * Retains a requested sequence range.
         *
         * @param sequence the source sequence, or {@code null}
         * @param start the inclusive range start
         * @param end the exclusive range end
         * @return this appendable
         */
        @Override
        public @NotNull Appendable append(@Nullable final CharSequence sequence, final int start, final int end) {
            final CharSequence value = sequence == null ? "null" : sequence;
            this.parts.add(value.subSequence(start, end));
            return this;
        }

        /**
         * Retains one character as a standalone immutable sequence.
         *
         * @param value the character to retain
         * @return this appendable
         */
        @Override
        public @NotNull Appendable append(final char value) {
            this.parts.add(Character.toString(value));
            return this;
        }
    }

    @NotNull
    private static String render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                 @NotNull final ShortRenderer renderer) {
        return renderer.renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
    }
}
