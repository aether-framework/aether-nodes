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
import de.splatgames.aether.nodes.diagnostic.LabelStyle;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.ArgKind;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageLocalizer;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyler;
import de.splatgames.aether.nodes.diagnostic.render.internal.AnsiWriter;
import de.splatgames.aether.nodes.diagnostic.render.internal.LineCells;
import de.splatgames.aether.nodes.diagnostic.render.internal.ProseText;
import de.splatgames.aether.nodes.diagnostic.render.internal.SnippetLayout;
import de.splatgames.aether.nodes.diagnostic.render.internal.TerminalProbe;
import de.splatgames.aether.nodes.diagnostic.render.internal.TextSanitizer;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.PresumedPosition;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Renders diagnostics with source snippets, compiler-style annotations, child notes and suggestions.
 *
 * <p>The annotated layout writes a structured header, one section per display source, bounded source windows,
 * deterministic label rows, provenance and trace notes, suggestion diffs and an optional summary footer. Tabs,
 * grapheme clusters, East Asian width, unsafe controls, CR/LF variants and malformed spans remain explicit and never
 * alter output structure. Every line ends in LF. Source and annotation rows, including label messages, retain the
 * configured display width; annotation messages are cluster-safe middle-elided when necessary. Headers and child
 * notes remain unwrapped.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=humanRender :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");
 * return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Prose layout</h2>
 * The optional prose layout presents the same prepared source geometry with a title rule, sentence-cased messages,
 * bare gutters and prose child lines:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=proseRender :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");
 * return HumanRenderer.forTesting().toBuilder().layout(HumanLayout.PROSE).build()
 *         .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failure isolation</h2>
 * Each diagnostic is assembled in a private buffer and appended atomically. A {@link RuntimeException} from layout or
 * a configured callback discards that diagnostic's partial text and writes {@code AN1120} plus a standard short
 * rendering when possible. Rendering then continues with the next diagnostic. {@link Error} and an {@link IOException}
 * from the destination are never caught.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when their palette, path formatter and optional localizer are thread-safe.
 * Builders are mutable and confined to one thread. Repeated-include-chain state exists only for one
 * {@link #renderAll(DiagnosticList, SourceMap, Appendable)} call.
 *
 * <h2>Performance</h2>
 * Work per diagnostic is linear in each printed source line, plus {@code O(K log K + K * D)} for {@code K} labels on
 * one line and message-row depth {@code D}. The message-placement term is quadratic when every label requires a
 * separate row. Source windows retain at most the configured width in row buffers, although mapping a non-ASCII long
 * line still requires a linear grapheme pass. Provenance and trace walks are bounded by their configured limits. No
 * cancellation overload is offered because the rendering package has no control-module dependency. The prose
 * layout adds work linear in the produced text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticRenderer
 * @see Builder
 */
public final class HumanRenderer implements DiagnosticRenderer {

    /**
     * Fixed number of simultaneously rendered multi-line lanes.
     */
    private static final int MAX_LANES = 3;

    /**
     * Maximum number of suggestion diff rows before a folded count row.
     */
    private static final int MAX_DIFF_ROWS = 8;

    /**
     * Maximum number of detailed code ids named in the footer.
     */
    private static final int MAX_EXPLAIN_IDS = 10;

    /**
     * Shared deterministic renderer used by examples and golden tests.
     */
    @NotNull
    private static final HumanRenderer TESTING = new Builder().build();

    /**
     * Selected presentation layout.
     */
    @NotNull
    private final HumanLayout layout;

    /**
     * Selected renderer-owned glyph repertoire.
     */
    @NotNull
    private final GlyphSet glyphs;

    /**
     * Colour enablement policy.
     */
    @NotNull
    private final ColorMode color;

    /**
     * Semantic terminal palette.
     */
    @NotNull
    private final Palette palette;

    /**
     * Tab-stop width.
     */
    private final int tabWidth;

    /**
     * Maximum intended snippet-row display width.
     */
    private final int maxWidth;

    /**
     * Number of context lines around directly labelled lines.
     */
    private final int contextLines;

    /**
     * Maximum selected source lines in one section.
     */
    private final int snippetLineLimit;

    /**
     * Column unit used by location headers.
     */
    @NotNull
    private final ColumnUnit headerColumnUnit;

    /**
     * Whether presentation-only line remaps are applied.
     */
    private final boolean presumedLocations;

    /**
     * Whether expansion frames receive separate source sections.
     */
    private final boolean macroBacktrace;

    /**
     * Retained provenance-frame limit, where zero disables elision.
     */
    private final int backtraceLimit;

    /**
     * Retained trace-frame limit, where zero disables elision.
     */
    private final int traceLimit;

    /**
     * Whether model notes and help children are emitted.
     */
    private final boolean includeNotes;

    /**
     * Whether adjacent equal include blocks in one list render are collapsed.
     */
    private final boolean collapseRepeatedIncludeChains;

    /**
     * Whether portable OSC 8 links are emitted.
     */
    private final boolean hyperlinks;

    /**
     * Source path presentation policy.
     */
    @NotNull
    private final PathFormatter pathFormatter;

    /**
     * Explain-command prefix, or {@code null} when disabled.
     */
    @Nullable
    private final String explainCommand;

    /**
     * Whether list and streaming footer output is enabled.
     */
    private final boolean footer;

    /**
     * Whether snippet and diff line numbers become {@code LL}.
     */
    private final boolean anonymizeLineNumbers;

    /**
     * Display-column limit for one structured headline argument.
     */
    private final int argumentWidthLimit;

    /**
     * Optional experimental localized-pattern provider.
     */
    @Nullable
    private final MessageLocalizer localizer;

    /**
     * Locale paired atomically with {@link #localizer}.
     */
    @Nullable
    private final Locale locale;

    /**
     * Copies a validated builder into one immutable renderer.
     *
     * @param builder the validated option source
     */
    private HumanRenderer(@NotNull final Builder builder) {
        this.layout = builder.layout;
        this.glyphs = builder.glyphs;
        this.color = builder.color;
        this.palette = builder.palette;
        this.tabWidth = builder.tabWidth;
        this.maxWidth = builder.maxWidth;
        this.contextLines = builder.contextLines;
        this.snippetLineLimit = builder.snippetLineLimit;
        this.headerColumnUnit = builder.headerColumnUnit;
        this.presumedLocations = builder.presumedLocations;
        this.macroBacktrace = builder.macroBacktrace;
        this.backtraceLimit = builder.backtraceLimit;
        this.traceLimit = builder.traceLimit;
        this.includeNotes = builder.includeNotes;
        this.collapseRepeatedIncludeChains = builder.collapseRepeatedIncludeChains;
        this.hyperlinks = builder.hyperlinks;
        this.pathFormatter = builder.pathFormatter;
        this.explainCommand = builder.explainCommand;
        this.footer = builder.footer;
        this.anonymizeLineNumbers = builder.anonymizeLineNumbers;
        this.argumentWidthLimit = builder.argumentWidthLimit;
        this.localizer = builder.localizer;
        this.locale = builder.locale;
    }

    /**
     * Creates a terminal-oriented renderer from current charset and column environment values.
     *
     * <p>The factory probes the stderr charset for all Unicode renderer glyphs, reads a valid {@code COLUMNS} value and
     * selects automatic colour. Each call returns a new immutable renderer. Colour terminal state is resolved later,
     * once per top-level render call.
     *
     * @return a new terminal-oriented renderer
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static HumanRenderer forTerminal() {
        final Map<String, String> environment = TerminalProbe.environment();
        return new Builder()
                .glyphs(TerminalProbe.glyphsFor(TerminalProbe.stderrCharsetName()))
                .color(ColorMode.AUTO)
                .maxWidth(TerminalProbe.columns(environment, 100))
                .build();
    }

    /**
     * Returns the shared deterministic golden-test renderer.
     *
     * <p>The profile uses ASCII glyphs, no colour, width 100, tab width 4, a footer, physical unit-name paths and no
     * explain command.
     *
     * @return the same immutable renderer on every call
     */
    @NotNull
    @Contract(pure = true)
    public static HumanRenderer forTesting() {
        return TESTING;
    }

    /**
     * Starts an independent builder carrying deterministic library defaults.
     *
     * @return a new thread-confined builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Copies every option, including the optional localizer pair, into a new builder.
     *
     * @return a new thread-confined builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Writes one complete diagnostic including its trailing blank line.
     *
     * <p>Automatic colour is resolved once. The complete result or its isolated failure replacement reaches the target
     * in one append call.
     *
     * @param diagnostic the immutable diagnostic to render
     * @param sources the source-map lineage that owns its spans
     * @param out the appendable receiving deterministic output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects the atomic append
     */
    @Override
    @Blocking
    public void render(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                       @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(out, "out");
        final boolean useColor = this.resolveColor();
        out.append(this.renderIsolated(diagnostic, sources, useColor, new RenderState()));
    }

    /**
     * Writes diagnostics in list order and then the configured footer.
     *
     * <p>An empty list writes nothing. Automatic colour is resolved once for the whole call. Failure of one diagnostic
     * does not change adjacent diagnostics or stop the list.
     *
     * @param diagnostics the ordered immutable diagnostic list
     * @param sources the source-map lineage that owns every span
     * @param out the appendable receiving deterministic output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Override
    @Blocking
    public void renderAll(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                          @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(out, "out");
        if (diagnostics.isEmpty()) {
            return;
        }
        final boolean useColor = this.resolveColor();
        final RenderState state = new RenderState();
        for (final Diagnostic diagnostic : diagnostics) {
            out.append(this.renderIsolated(diagnostic, sources, useColor, state));
        }
        if (this.footer) {
            final String footerText = this.footerText(diagnostics, useColor);
            if (!footerText.isEmpty()) {
                out.append(footerText);
            }
        }
    }

    /**
     * Writes only the configured aggregate footer for streaming diagnostic sinks.
     *
     * <p>An empty list, a disabled footer and a list requiring no counting or explanation line write nothing. Footer
     * output has no trailing blank line.
     *
     * @param diagnostics the complete ordered diagnostic list
     * @param out the appendable receiving deterministic output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects the append
     */
    @Blocking
    public void renderFooter(@NotNull final DiagnosticList diagnostics,
                             @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(out, "out");
        if (!this.footer || diagnostics.isEmpty()) {
            return;
        }
        final String text = this.footerText(diagnostics, this.resolveColor());
        if (!text.isEmpty()) {
            out.append(text);
        }
    }

    /**
     * Returns a bounded summary of options that change the annotated output shape.
     *
     * @return layout, glyph, colour, width and context-line settings
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "HumanRenderer[layout=" + this.layout + ", glyphs=" + this.glyphs + ", color=" + this.color
                + ", maxWidth=" + this.maxWidth + ", contextLines=" + this.contextLines + "]";
    }

    /**
     * Resolves the configured colour policy for one top-level operation.
     *
     * @return whether SGR output is enabled
     */
    private boolean resolveColor() {
        return switch (this.color) {
            case ALWAYS -> true;
            case NEVER -> false;
            case AUTO -> TerminalProbe.colorAllowed(TerminalProbe.environment(), TerminalProbe.isTerminal());
        };
    }

    /**
     * Renders one diagnostic with runtime-failure isolation.
     *
     * @param diagnostic the diagnostic to render
     * @param sources the owning source map
     * @param colorEnabled resolved colour state
     * @param state state shared only by one list render
     * @return complete diagnostic text including its blank line
     */
    @NotNull
    private String renderIsolated(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                  final boolean colorEnabled, @NotNull final RenderState state) {
        final String previousIncludeBlock = state.previousIncludeBlock();
        try {
            return this.renderDiagnostic(diagnostic, sources, colorEnabled, state);
        } catch (final RuntimeException exception) {
            state.previousIncludeBlock(previousIncludeBlock);
            return this.failureText(diagnostic, sources, exception);
        }
    }

    /**
     * Builds the deterministic {@code AN1120} replacement for one failed diagnostic.
     *
     * @param diagnostic the diagnostic whose rendering failed
     * @param sources the owning source map
     * @param failure the runtime failure
     * @return fallback header, optional short line and a blank line
     */
    @NotNull
    private String failureText(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                               @NotNull final RuntimeException failure) {
        final String type = TextSanitizer.sanitizeMessage(failure.getClass().getName(), this.glyphs);
        final String rawMessage = failure.getMessage() == null ? "no message" : failure.getMessage();
        final String message = TextSanitizer.sanitizeMessage(rawMessage, this.glyphs);
        final StringBuilder result = new StringBuilder();
        result.append("internal error[AN1120]: failed to render a diagnostic: ")
                .append(type).append(": ").append(message).append('\n');
        try {
            result.append(ShortRenderer.standard()
                    .renderToString(DiagnosticList.of(List.of(diagnostic)), sources));
        } catch (final RuntimeException ignored) {
            // The standard short fallback has no user callback; malformed concurrent source state can still defeat it.
        }
        result.append('\n');
        return result.toString();
    }

    /**
     * Builds one successful diagnostic before it is atomically appended.
     *
     * @param diagnostic the diagnostic to render
     * @param sources the owning source map
     * @param colorEnabled resolved colour state
     * @param state state shared only by one list render
     * @return complete diagnostic text including its blank line
     */
    @NotNull
    private String renderDiagnostic(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                    final boolean colorEnabled, @NotNull final RenderState state) {
        final MessageLocalizer bound = this.bind(diagnostic.code());
        final PreparedDiagnostic prepared = this.prepare(diagnostic, sources, bound);
        final StringBuilder buffer = new StringBuilder();
        final AnsiWriter writer = new AnsiWriter(buffer, this.palette, colorEnabled, this.hyperlinks);
        final RenderContext context = new RenderContext(writer, sources, diagnostic.severity(), prepared.gutterWidth(),
                bound, this.palette, colorEnabled, this.hyperlinks);
        if (this.layout == HumanLayout.PROSE) {
            return this.renderProseDiagnostic(context, diagnostic, prepared, state);
        }
        this.writeHeader(context, diagnostic);
        if (prepared.sections().isEmpty() && prepared.anchorLocationSpan() != null) {
            final Location location = this.location(prepared.anchorLocationSpan(), sources);
            if (location.text() != null) {
                this.writeLocationRow(context, location.text(), false);
            }
        }
        for (int index = 0; index < prepared.sections().size(); index++) {
            if (index == prepared.expansionFoldIndex()) {
                this.writeBar(context, this.foldGlyph() + " " + prepared.expansionsSkipped()
                        + " expansions skipped (backtrace limit " + this.backtraceLimit + ") " + this.foldGlyph());
            }
            final Section section = prepared.sections().get(index);
            this.writeSection(context, section, index > 0 || section.alwaysSecondary());
        }
        this.writeChildren(context, diagnostic, prepared, state);
        if (this.glyphs == GlyphSet.UNICODE && context.snippetPrinted()) {
            writer.repeat(' ', prepared.gutterWidth() + 1);
            writer.styled(StyleRole.GUTTER, "╰╴");
            writer.newLine();
        }
        writer.newLine();
        return buffer.toString();
    }

    /**
     * Builds one prose diagnostic as non-empty complete-line blocks separated by one blank line.
     *
     * @param context active diagnostic context
     * @param diagnostic diagnostic to render
     * @param prepared resolved per-diagnostic data
     * @param state state shared only by one list render
     * @return complete prose diagnostic text including its closing blank line
     */
    @NotNull
    private String renderProseDiagnostic(@NotNull final RenderContext context,
                                         @NotNull final Diagnostic diagnostic,
                                         @NotNull final PreparedDiagnostic prepared,
                                         @NotNull final RenderState state) {
        final List<String> blocks = new ArrayList<>();
        context.beginBlock();
        this.writeProseTitle(context, diagnostic, prepared);
        addBlock(blocks, context.endBlock());

        context.beginBlock();
        final ProseStyler styler = new ProseStyler(this.glyphs, this.argumentWidthLimit);
        this.appendMessage(diagnostic.message(), styler, context.localizer());
        styler.writeTo(context.writer());
        addBlock(blocks, context.endBlock());

        for (int index = 0; index < prepared.sections().size(); index++) {
            context.beginBlock();
            if (index == prepared.expansionFoldIndex()) {
                this.writeBar(context, this.foldGlyph() + " " + prepared.expansionsSkipped()
                        + " expansions skipped (backtrace limit " + this.backtraceLimit + ") " + this.foldGlyph());
            }
            final Section section = prepared.sections().get(index);
            this.writeSection(context, section, index > 0 || section.alwaysSecondary());
            addBlock(blocks, context.endBlock());
        }
        this.writeProseChildBlocks(context, diagnostic, prepared, state, blocks);
        return String.join("\n", blocks) + '\n';
    }

    /**
     * Writes the bounded title rule with a title-styled dash run and an optional overflow path line.
     *
     * @param context active diagnostic context
     * @param diagnostic diagnostic supplying title and code values
     * @param prepared resolved location data
     */
    private void writeProseTitle(@NotNull final RenderContext context, @NotNull final Diagnostic diagnostic,
                                 @NotNull final PreparedDiagnostic prepared) {
        final AnsiWriter writer = context.writer();
        final DiagnosticCode code = diagnostic.code();
        final String rawTitle = code == null ? diagnostic.severity().label() : code.summary();
        final String title = TextSanitizer.sanitizeMessage(rawTitle.toUpperCase(Locale.ROOT), this.glyphs);
        final int ruleWidth = Math.min(this.maxWidth, 80);
        final int budget = ruleWidth - 7;
        String shownId = "";
        String idText = "";
        if (code != null) {
            final String sanitizedId = TextSanitizer.sanitizeMessage(code.id(), this.glyphs);
            shownId = sanitizedId;
            idText = " [" + shownId + ']';
            if (displayWidth(idText, this.glyphs) > budget - 3) {
                shownId = TextSanitizer.middleElide(sanitizedId, budget - 6, this.glyphs);
                idText = " [" + shownId + ']';
            }
        }
        final int titleBudget = Math.max(1, budget - displayWidth(idText, this.glyphs));
        final String shownTitle = TextSanitizer.middleElide(title, titleBudget, this.glyphs);
        final int titleWidth = displayWidth(shownTitle + idText, this.glyphs);
        final int fixed = 3 + titleWidth + 1;
        final String rawPath = this.prosePath(prepared, context.sources());
        final String strippedPath = rawPath == null ? null : trimTrailing(rawPath);
        final String path = strippedPath == null || strippedPath.isEmpty() ? null : strippedPath;
        final int pathDashes = path == null ? -1
                : ruleWidth - fixed - 1 - displayWidth(path, this.glyphs);
        final boolean inlinePath = path != null && pathDashes >= 3;
        final int dashes = inlinePath ? pathDashes : Math.max(3, ruleWidth - fixed);

        writer.styled(StyleRole.TITLE, "-- ");
        writer.styled(StyleRole.TITLE, shownTitle);
        if (code != null) {
            writer.styled(StyleRole.TITLE, " [");
            writer.link(code.space().documentationFor(code), StyleRole.TITLE, shownId);
            writer.styled(StyleRole.TITLE, "]");
        }
        writer.styled(StyleRole.TITLE, " ");
        writer.styledRepeat(StyleRole.TITLE, '-', dashes);
        if (inlinePath) {
            writer.append(' ');
            writer.styled(StyleRole.PATH, Objects.requireNonNull(path, "path"));
        }
        writer.newLine();
        if (path != null && !inlinePath) {
            writer.styled(StyleRole.PATH, path);
            writer.newLine();
        }
    }

    /**
     * Resolves the path carried by the prose title rule.
     *
     * @param prepared resolved section and anchor data
     * @param sources owning source map
     * @return printable path or degraded location text, or {@code null}
     */
    @Nullable
    private String prosePath(@NotNull final PreparedDiagnostic prepared, @NotNull final SourceMap sources) {
        if (!prepared.sections().isEmpty()) {
            return this.location(prepared.sections().getFirst().locationSpan(), sources).path();
        }
        if (prepared.anchorLocationSpan() != null) {
            return this.location(prepared.anchorLocationSpan(), sources).path();
        }
        return null;
    }

    /**
     * Writes prose child runs and isolates every suggestion diff into a hint block and a row block.
     *
     * @param context active diagnostic context
     * @param diagnostic source diagnostic
     * @param prepared resolved per-diagnostic data
     * @param state state shared only by one list render
     * @param blocks destination non-empty block list
     */
    private void writeProseChildBlocks(@NotNull final RenderContext context,
                                       @NotNull final Diagnostic diagnostic,
                                       @NotNull final PreparedDiagnostic prepared,
                                       @NotNull final RenderState state,
                                       @NotNull final List<String> blocks) {
        final ProvenanceChildren provenance = this.provenanceChildren(prepared.anchorResolved(), context.sources(),
                state);
        state.previousIncludeBlock(provenance.includeKey());
        context.beginBlock();
        if (this.includeNotes) {
            for (final Note note : diagnostic.notes()) {
                this.writeNote(context, note);
            }
        }
        for (final String message : prepared.droppedMessages()) {
            this.writeChildLine(context, NoteKind.NOTE, message + " (in generated text)");
        }
        this.writeProvenance(context, diagnostic, prepared.anchorResolved(), provenance);
        this.writeTrace(context, diagnostic.trace());
        for (int index = 0; index < diagnostic.suggestions().size(); index++) {
            if (index == prepared.inlineSuggestionIndex()) {
                continue;
            }
            final Suggestion original = diagnostic.suggestions().get(index);
            if (original.style() == SuggestionStyle.TOOL_ONLY) {
                continue;
            }
            final String message = this.messageText(original.message(), context.localizer());
            final Suggestion mapped = Provenance.mapToEditable(original, context.sources());
            if (mapped == null || original.style() == SuggestionStyle.MESSAGE_ONLY
                    || !this.hasRenderableSuggestionGroup(context, mapped)) {
                this.writeChildLine(context, NoteKind.HELP, message);
                continue;
            }
            addBlock(blocks, context.endBlock());
            context.beginBlock();
            this.writeChildLine(context, NoteKind.HELP, message);
            addBlock(blocks, context.endBlock());
            context.beginBlock();
            this.writeProseSuggestionRows(context, mapped);
            addBlock(blocks, context.endBlock());
            context.beginBlock();
        }
        addBlock(blocks, context.endBlock());
    }

    /**
     * Writes only the changed rows of one prose suggestion diff.
     *
     * @param context active diagnostic context
     * @param suggestion mapped editable suggestion
     */
    private void writeProseSuggestionRows(@NotNull final RenderContext context,
                                           @NotNull final Suggestion suggestion) {
        final LinkedHashMap<SourceId, List<TextEdit>> groups = new LinkedHashMap<>();
        for (final TextEdit edit : suggestion.edits()) {
            groups.computeIfAbsent(edit.span().unit(), ignored -> new ArrayList<>()).add(edit);
        }
        int emitted = 0;
        int total = 0;
        boolean firstUnit = true;
        for (final List<TextEdit> edits : groups.values()) {
            final SourceUnit unit = context.sources().findUnit(edits.getFirst().span().unit());
            if (unit == null || edits.stream().anyMatch(edit -> edit.span().end() > unit.length())) {
                continue;
            }
            if (!firstUnit) {
                final Location location = this.location(edits.getFirst().span(), context.sources());
                if (location.text() != null) {
                    this.writeLocationRow(context, location.text(), true);
                }
            }
            firstUnit = false;
            final DiffBlock block = diffBlock(unit, edits);
            total += block.oldLines().size() + block.newLines().size();
            for (int index = 0; index < block.oldLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                this.writeDiffRow(context, block.firstLine() + index, '-', block.oldLines().get(index));
                emitted++;
            }
            for (int index = 0; index < block.newLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                this.writeDiffRow(context, block.firstLine() + index, '+', block.newLines().get(index));
                emitted++;
            }
        }
        if (total > emitted) {
            this.writeBar(context, this.foldGlyph() + " " + (total - emitted) + " more changed lines");
        }
    }

    /**
     * Reports whether at least one edit group has live source text for a diff.
     *
     * @param context active diagnostic context
     * @param suggestion mapped editable suggestion
     * @return {@code true} when changed rows can be prepared
     */
    private boolean hasRenderableSuggestionGroup(@NotNull final RenderContext context,
                                                 @NotNull final Suggestion suggestion) {
        final LinkedHashMap<SourceId, List<TextEdit>> groups = new LinkedHashMap<>();
        for (final TextEdit edit : suggestion.edits()) {
            groups.computeIfAbsent(edit.span().unit(), ignored -> new ArrayList<>()).add(edit);
        }
        for (final List<TextEdit> edits : groups.values()) {
            final SourceUnit unit = context.sources().findUnit(edits.getFirst().span().unit());
            if (unit != null && edits.stream().noneMatch(edit -> edit.span().end() > unit.length())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds one completed block unless it is empty.
     *
     * @param blocks destination block list
     * @param block complete-line block, possibly empty
     */
    private static void addBlock(@NotNull final List<String> blocks, @NotNull final String block) {
        if (!block.isEmpty()) {
            blocks.add(block);
        }
    }

    /**
     * Resolves labels, sections, inline-help eligibility and gutter width before output starts.
     *
     * @param diagnostic the diagnostic to prepare
     * @param sources the owning source map
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return immutable per-diagnostic presentation data
     */
    @NotNull
    private PreparedDiagnostic prepare(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                       @Nullable final MessageLocalizer bound) {
        final Label anchor = diagnostic.anchor();
        int anchorModelIndex = -1;
        for (int index = 0; index < diagnostic.labels().size(); index++) {
            if (diagnostic.labels().get(index).isPrimary()) {
                anchorModelIndex = index;
                break;
            }
        }
        final ResolvedSpan anchorResolved = anchor == null ? null : Provenance.resolve(anchor.span(), sources);
        final InlineHelp inlineHelp = this.inlineHelp(diagnostic, sources, anchorResolved, bound);
        final List<String> droppedMessages = new ArrayList<>();
        final List<LabelInfo> infos = new ArrayList<>();
        int anchorInfoIndex = -1;
        for (int index = 0; index < diagnostic.labels().size(); index++) {
            final Label label = diagnostic.labels().get(index);
            final ResolvedSpan resolved = Provenance.resolve(label.span(), sources);
            final Span display = resolved.display();
            String message = label.message() == null ? null : this.messageText(label.message(), bound);
            if (index == anchorModelIndex) {
                if (message == null) {
                    message = expansionAnchorMessage(resolved);
                }
            }
            if (display == null) {
                if (message != null) {
                    droppedMessages.add(message);
                }
                continue;
            }
            final SourceUnit unit = sources.findUnit(display.unit());
            if (unit == null || display.end() > unit.length()) {
                continue;
            }
            if (index == anchorModelIndex && inlineHelp != null) {
                message = message == null || message.isEmpty()
                        ? inlineHelp.text()
                        : message + " " + inlineHelp.text();
            }
            final LineMap lines = unit.text().lines();
            final int startLine = lines.lineOf(display.start());
            final int endLine = lines.lineOf(display.end());
            final LabelInfo info = new LabelInfo(label, resolved, display, unit, startLine, endLine, index, message);
            if (index == anchorModelIndex) {
                anchorInfoIndex = infos.size();
            }
            infos.add(info);
        }

        final LinkedHashMap<SourceId, List<LabelInfo>> grouped = new LinkedHashMap<>();
        if (anchorInfoIndex >= 0) {
            final LabelInfo anchorInfo = infos.get(anchorInfoIndex);
            grouped.put(anchorInfo.display().unit(), new ArrayList<>());
        }
        for (final LabelInfo info : infos) {
            grouped.computeIfAbsent(info.display().unit(), ignored -> new ArrayList<>()).add(info);
        }
        final List<Section> sections = new ArrayList<>();
        boolean first = true;
        for (final List<LabelInfo> group : grouped.values()) {
            if (group.isEmpty()) {
                continue;
            }
            final Span locationSpan = first && anchorInfoIndex >= 0
                    ? infos.get(anchorInfoIndex).display()
                    : group.getFirst().display();
            this.addLaneSections(sections, group.getFirst().unit(), group, locationSpan);
            first = false;
        }
        ExpansionFold expansionFold = ExpansionFold.NONE;
        if (this.macroBacktrace && anchorResolved != null) {
            expansionFold = this.addExpansionSections(sections, anchorResolved, sources, bound);
        }
        final int inlineSuggestionIndex = inlineHelp == null || anchorInfoIndex < 0
                ? -1
                : inlineHelp.suggestionIndex();
        final int gutterWidth = this.gutterWidth(diagnostic, sections, sources, inlineSuggestionIndex, bound);
        return new PreparedDiagnostic(List.copyOf(sections), List.copyOf(droppedMessages), gutterWidth,
                anchor == null ? null : anchor.span(), anchorResolved, inlineSuggestionIndex,
                expansionFold.sectionIndex(), expansionFold.skipped());
    }

    /**
     * Adds a regular section plus one endpoint-only section for each fourth concurrent lane.
     *
     * @param target destination section list
     * @param unit live display unit shared by the group
     * @param labels labels in stable model order
     * @param locationSpan location printed for the regular section
     */
    private void addLaneSections(@NotNull final List<Section> target, @NotNull final SourceUnit unit,
                                 @NotNull final List<LabelInfo> labels, @NotNull final Span locationSpan) {
        final List<LabelInfo> multi = labels.stream().filter(LabelInfo::multiLine).toList();
        final int[] starts = new int[multi.size()];
        final int[] ends = new int[multi.size()];
        for (int index = 0; index < multi.size(); index++) {
            starts[index] = multi.get(index).startLine();
            ends[index] = multi.get(index).endLine();
        }
        final int[] lanes = SnippetLayout.allocateLanes(starts, ends, MAX_LANES);
        final Set<LabelInfo> overflow = new LinkedHashSet<>();
        for (int index = 0; index < multi.size(); index++) {
            if (lanes[index] < 0) {
                overflow.add(multi.get(index));
            }
        }
        final List<LabelInfo> regular = labels.stream().filter(label -> !overflow.contains(label)).toList();
        if (!regular.isEmpty()) {
            target.add(new Section(unit, List.copyOf(regular), locationSpan, false, false));
        }
        for (final LabelInfo label : overflow) {
            target.add(new Section(unit, List.of(label), label.display(), true, false));
        }
    }

    /**
     * Adds source sections for retained expansion frames.
     *
     * @param target destination section list
     * @param anchor resolved anchor provenance
     * @param sources owning source map
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return expansion fold placement, or the shared no-elision marker
     */
    @NotNull
    private ExpansionFold addExpansionSections(@NotNull final List<Section> target,
                                                @NotNull final ResolvedSpan anchor,
                                                @NotNull final SourceMap sources,
                                                @Nullable final MessageLocalizer bound) {
        final List<OriginFrame> frames = anchor.expansionFrames();
        final Elision<OriginFrame> shown = Elision.of(frames, this.backtraceLimit);
        for (int index = 0; index < shown.head().size(); index++) {
            this.addExpansionFrameSections(target, shown.head().get(index), index + 1, sources, bound);
        }
        final int foldIndex = shown.skipped() == 0 ? -1 : target.size();
        final int tailStart = frames.size() - shown.tail().size();
        for (int index = 0; index < shown.tail().size(); index++) {
            this.addExpansionFrameSections(target, shown.tail().get(index), tailStart + index + 1, sources, bound);
        }
        return shown.skipped() == 0 ? ExpansionFold.NONE : new ExpansionFold(foldIndex, shown.skipped());
    }

    /**
     * Adds source sections for one retained expansion call and editable definition.
     *
     * @param target destination section list
     * @param frame retained expansion frame
     * @param number one-based position in the complete innermost-first expansion chain
     * @param sources owning source map
     * @param bound diagnostic-scoped localizer, or {@code null}
     */
    private void addExpansionFrameSections(@NotNull final List<Section> target,
                                           @NotNull final OriginFrame frame, final int number,
                                           @NotNull final SourceMap sources,
                                           @Nullable final MessageLocalizer bound) {
        if (frame.site() == null) {
            return;
        }
        final Label siteLabel = Label.secondary(frame.site(),
                "in this expansion of `" + frame.name() + "` (#" + number + ")");
        final LabelInfo site = this.resolveLabel(siteLabel, 0, sources, bound);
        final LabelInfo definition;
        if (frame.definition() == null) {
            definition = null;
        } else {
            final Label definitionLabel = Label.secondary(frame.definition(),
                    "in the definition of `" + frame.name() + "`");
            definition = this.resolveLabel(definitionLabel, 1, sources, bound);
        }
        if (site != null) {
            final List<LabelInfo> siteLabels = new ArrayList<>();
            siteLabels.add(site);
            if (definition != null && definition.unit().id().equals(site.unit().id())) {
                siteLabels.add(definition);
            }
            target.add(new Section(site.unit(), List.copyOf(siteLabels), frame.site(), false, true));
        }
        if (definition != null && (site == null || !definition.unit().id().equals(site.unit().id()))) {
            target.add(new Section(definition.unit(), List.of(definition),
                    Objects.requireNonNull(frame.definition(), "definition"), false, true));
        }
    }

    /**
     * Resolves one synthetic renderer label and omits it unless its display span is printable.
     *
     * @param label the label to resolve
     * @param index stable tie-break index
     * @param sources owning source map
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return a printable label or {@code null}
     */
    @Nullable
    private LabelInfo resolveLabel(@NotNull final Label label, final int index, @NotNull final SourceMap sources,
                                   @Nullable final MessageLocalizer bound) {
        final ResolvedSpan resolved = Provenance.resolve(label.span(), sources);
        final Span display = resolved.display();
        if (display == null) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null || display.end() > unit.length()) {
            return null;
        }
        final LineMap lines = unit.text().lines();
        return new LabelInfo(label, resolved, display, unit, lines.lineOf(display.start()),
                lines.lineOf(display.end()), index,
                label.message() == null ? null : this.messageText(label.message(), bound));
    }

    /**
     * Selects compact inline suggestion help for the anchor label.
     *
     * @param diagnostic the diagnostic being prepared
     * @param sources owning source map
     * @param anchor resolved anchor, or {@code null}
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return inline text and original suggestion index, or {@code null}
     */
    @Nullable
    private InlineHelp inlineHelp(@NotNull final Diagnostic diagnostic, @NotNull final SourceMap sources,
                                  @Nullable final ResolvedSpan anchor,
                                  @Nullable final MessageLocalizer bound) {
        if (this.layout == HumanLayout.PROSE || diagnostic.suggestions().size() != 1
                || anchor == null || anchor.display() == null) {
            return null;
        }
        final Suggestion original = diagnostic.suggestions().getFirst();
        if (original.style() != SuggestionStyle.AUTO && original.style() != SuggestionStyle.INLINE) {
            return null;
        }
        final Suggestion mapped = Provenance.mapToEditable(original, sources);
        if (mapped == null || mapped.edits().size() != 1) {
            return null;
        }
        final TextEdit edit = mapped.edits().getFirst();
        if (!edit.span().equals(anchor.display()) || edit.replacement().indexOf('\n') >= 0
                || edit.replacement().indexOf('\r') >= 0) {
            return null;
        }
        final String message = this.messageText(mapped.message(), bound);
        final String replacement = TextSanitizer.sanitizeMessage(edit.replacement(), this.glyphs);
        if (displayWidth(message, this.glyphs) > 40 || displayWidth(replacement, this.glyphs) > 30) {
            return null;
        }
        return new InlineHelp("help: " + message + ": `" + replacement + '`', 0);
    }

    /**
     * Computes the decimal gutter width across snippets, located notes and mapped suggestions.
     *
     * @param diagnostic the diagnostic being prepared
     * @param sections prepared main and expansion sections
     * @param sources owning source map
     * @param inlineSuggestionIndex suggestion embedded in the anchor, or {@code -1}
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return {@code 2} in anonymized mode, otherwise at least {@code 1}
     */
    private int gutterWidth(@NotNull final Diagnostic diagnostic, @NotNull final List<Section> sections,
                            @NotNull final SourceMap sources, final int inlineSuggestionIndex,
                            @Nullable final MessageLocalizer bound) {
        if (this.anonymizeLineNumbers) {
            return 2;
        }
        int largest = 1;
        for (final Section section : sections) {
            largest = Math.max(largest, this.largestSelectedLine(section));
        }
        if (this.includeNotes) {
            for (final Note note : diagnostic.notes()) {
                final LinkedHashMap<SourceId, List<LabelInfo>> groups = new LinkedHashMap<>();
                for (int index = 0; index < note.labels().size(); index++) {
                    final LabelInfo resolved = this.resolveLabel(note.labels().get(index), index, sources, bound);
                    if (resolved != null) {
                        groups.computeIfAbsent(resolved.display().unit(), ignored -> new ArrayList<>()).add(resolved);
                    }
                }
                for (final List<LabelInfo> group : groups.values()) {
                    final Section section = new Section(group.getFirst().unit(), List.copyOf(group),
                            group.getFirst().display(), false, false);
                    largest = Math.max(largest, this.largestSelectedLine(section));
                }
            }
        }
        for (int suggestionIndex = 0; suggestionIndex < diagnostic.suggestions().size(); suggestionIndex++) {
            final Suggestion original = diagnostic.suggestions().get(suggestionIndex);
            if (suggestionIndex == inlineSuggestionIndex || original.style() == SuggestionStyle.TOOL_ONLY
                    || original.style() == SuggestionStyle.MESSAGE_ONLY) {
                continue;
            }
            final Suggestion mapped = Provenance.mapToEditable(original, sources);
            if (mapped == null) {
                continue;
            }
            final LinkedHashMap<SourceId, List<TextEdit>> groups = new LinkedHashMap<>();
            for (final TextEdit edit : mapped.edits()) {
                groups.computeIfAbsent(edit.span().unit(), ignored -> new ArrayList<>()).add(edit);
            }
            int emitted = 0;
            for (final List<TextEdit> edits : groups.values()) {
                final SourceUnit unit = sources.findUnit(edits.getFirst().span().unit());
                if (unit == null || edits.stream().anyMatch(edit -> edit.span().end() > unit.length())) {
                    continue;
                }
                final DiffBlock block = diffBlock(unit, edits);
                for (int index = 0; index < block.oldLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                    largest = Math.max(largest, incrementSaturated(block.firstLine() + index));
                    emitted++;
                }
                for (int index = 0; index < block.newLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                    largest = Math.max(largest, incrementSaturated(block.firstLine() + index));
                    emitted++;
                }
            }
        }
        return Integer.toString(largest).length();
    }

    /**
     * Returns the largest one-based physical line selected for one source section.
     *
     * @param section prepared source section
     * @return at least {@code 1}
     */
    private int largestSelectedLine(@NotNull final Section section) {
        int largest = 1;
        for (final int line : this.selectLines(section).lines()) {
            largest = Math.max(largest, incrementSaturated(line));
        }
        return largest;
    }

    /**
     * Writes the severity, optional linked code id and structured headline.
     *
     * @param context active diagnostic render context
     * @param diagnostic diagnostic supplying header values
     */
    private void writeHeader(@NotNull final RenderContext context, @NotNull final Diagnostic diagnostic) {
        final AnsiWriter writer = context.writer();
        final StyleRole severity = severityRole(diagnostic.severity());
        writer.styled(severity, diagnostic.severity().label());
        final DiagnosticCode code = diagnostic.code();
        if (code != null) {
            writer.styled(severity, "[");
            final URI documentation = code.space().documentationFor(code);
            writer.link(documentation, severity, code.id());
            writer.styled(severity, "]");
        }
        writer.append(": ");
        final HeaderStyler styler = new HeaderStyler(writer, this.glyphs, this.argumentWidthLimit,
                diagnostic.severity().label().length() + 2);
        this.appendMessage(diagnostic.message(), styler, context.localizer());
        writer.newLine();
    }

    /**
     * Writes one source section including its arrow, selected lines and annotation rows.
     *
     * @param context active diagnostic render context
     * @param section section to write
     * @param secondary whether the section uses the secondary location arrow
     */
    private void writeSection(@NotNull final RenderContext context, @NotNull final Section section,
                              final boolean secondary) {
        final Location location = this.location(section.locationSpan(), context.sources());
        if (location.text() != null) {
            this.writeLocationRow(context, location.text(), secondary);
        }
        if (section.labels().isEmpty()) {
            return;
        }
        this.writeBar(context, "");
        final List<LabelInfo> multi = section.labels().stream().filter(LabelInfo::multiLine).toList();
        final int[] starts = new int[multi.size()];
        final int[] ends = new int[multi.size()];
        for (int index = 0; index < multi.size(); index++) {
            starts[index] = multi.get(index).startLine();
            ends[index] = multi.get(index).endLine();
        }
        final int[] lanes = SnippetLayout.allocateLanes(starts, ends, MAX_LANES);
        int laneCount = 0;
        for (final int lane : lanes) {
            laneCount = Math.max(laneCount, lane + 1);
        }
        final int laneWidth = laneCount == 0 ? 0 : laneCount + 1;
        final SelectedLines selected = this.selectLines(section);
        int previous = -1;
        for (final int line : selected.lines()) {
            if (previous >= 0 && line - previous >= 2) {
                context.writer().append(this.foldGlyph());
                context.writer().newLine();
            }
            this.writeSnippetLine(context, section, line, multi, lanes, laneWidth);
            previous = line;
        }
        if (selected.dropped() > 0) {
            this.writeBar(context, this.foldGlyph() + " " + selected.dropped() + " more lines");
        }
        if (this.layout == HumanLayout.PROSE) {
            this.writeLabelSentences(context, section);
        }
    }

    /**
     * Writes prose label messages after their complete source section.
     *
     * @param context active diagnostic context
     * @param section section whose messages are emitted
     */
    private void writeLabelSentences(@NotNull final RenderContext context, @NotNull final Section section) {
        final List<LabelInfo> labels = new ArrayList<>();
        for (final LabelInfo label : section.labels()) {
            if (label.message() != null) {
                labels.add(label);
            }
        }
        labels.sort(Comparator.comparing((final LabelInfo label) -> !label.label().isPrimary())
                .thenComparingInt(LabelInfo::startLine)
                .thenComparingInt(label -> label.display().start())
                .thenComparingInt(LabelInfo::index));
        for (final LabelInfo label : labels) {
            final String sentence = ProseText.sentence(Objects.requireNonNull(label.message(), "message"));
            if (!sentence.isEmpty()) {
                context.writer().append(sentence);
                context.writer().newLine();
            }
        }
    }

    /**
     * Chooses and bounds physical source lines for one section.
     *
     * @param section section whose labels drive selection
     * @return sorted retained lines plus a dropped count
     */
    @NotNull
    private SelectedLines selectLines(@NotNull final Section section) {
        final int lineCount = section.unit().text().lines().lineCount();
        final LinkedHashSet<Integer> ordered = new LinkedHashSet<>();
        for (final LabelInfo label : section.labels()) {
            final List<Integer> direct = new ArrayList<>();
            direct.add(label.startLine());
            if (label.multiLine()) {
                if (section.endpointsOnly() || label.endLine() - label.startLine() > 4) {
                    direct.add(Math.min(label.endLine(), label.startLine() + 1));
                    direct.add(Math.max(label.startLine(), label.endLine() - 1));
                }
                direct.add(label.endLine());
            }
            for (final int line : direct) {
                final int first = Math.max(0, line - this.contextLines);
                final int last = Math.min(lineCount - 1, line + this.contextLines);
                for (int context = first; context <= last; context++) {
                    ordered.add(context);
                }
            }
        }
        final List<Integer> initial = new ArrayList<>(ordered);
        initial.sort(Integer::compareTo);
        final LinkedHashSet<Integer> merged = new LinkedHashSet<>();
        for (int index = 0; index < initial.size(); index++) {
            final int line = initial.get(index);
            if (index > 0 && line - initial.get(index - 1) == 2) {
                merged.add(line - 1);
            }
            merged.add(line);
        }
        final int total = merged.size();
        final List<Integer> retained;
        if (total <= this.snippetLineLimit) {
            retained = new ArrayList<>(merged);
        } else {
            final LinkedHashSet<Integer> byLabelOrder = new LinkedHashSet<>();
            for (final int line : ordered) {
                if (byLabelOrder.size() == this.snippetLineLimit) {
                    break;
                }
                byLabelOrder.add(line);
            }
            retained = new ArrayList<>(byLabelOrder);
            retained.sort(Integer::compareTo);
        }
        return new SelectedLines(List.copyOf(retained), Math.max(0, total - retained.size()));
    }

    /**
     * Writes one prepared source row and all annotation rows belonging to that physical line.
     *
     * @param context active diagnostic context
     * @param section owning source section
     * @param line zero-based physical line
     * @param multi multi-line labels in lane-allocation order
     * @param lanes lane index per multi-line label
     * @param laneWidth reserved lane-gutter width
     */
    private void writeSnippetLine(@NotNull final RenderContext context, @NotNull final Section section,
                                  final int line, @NotNull final List<LabelInfo> multi,
                                  @NotNull final int[] lanes, final int laneWidth) {
        final SourceText text = section.unit().text();
        final LineMap lines = text.lines();
        final LineCells cells = LineCells.prepare(text.asString(), lines.lineStart(line),
                lines.lineContentEnd(line), this.tabWidth, this.glyphs);
        final List<SnippetLayout.Annotation> annotations = new ArrayList<>();
        final List<SnippetLayout.Annotation> windowAnnotations = new ArrayList<>();
        for (final LabelInfo label : section.labels()) {
            if (line < label.startLine() || line > label.endLine()) {
                continue;
            }
            final Columns columns = columnsForLine(label, line, lines, cells);
            final SnippetLayout.Annotation annotation = new SnippetLayout.Annotation(columns.start(), columns.end(),
                    label.label().style() == LabelStyle.PRIMARY,
                    this.layout == HumanLayout.PROSE || label.multiLine() ? null : label.message());
            windowAnnotations.add(annotation);
            if (!label.multiLine()) {
                annotations.add(annotation);
            }
        }
        final int available = Math.max(1, this.maxWidth - this.chromeWidth(context) - laneWidth);
        final SnippetLayout layout = SnippetLayout.of(
                cells, annotations, windowAnnotations, available, this.glyphs);
        final String laneSource = sourceLaneGutter(line, multi, lanes, laneWidth);
        this.writeSourceRow(context, line, laneSource, cells, layout);
        context.markSnippetPrinted();

        final StringBuilder underline = new StringBuilder(" ".repeat(laneWidth)).append(layout.underline());
        final List<SnippetLayout.Connector> underlineConnectors = new ArrayList<>();
        final List<String> endMessages = new ArrayList<>();
        for (int index = 0; index < multi.size(); index++) {
            final LabelInfo label = multi.get(index);
            final int lane = lanes[index];
            if (lane < 0 || (line != label.startLine() && line != label.endLine())) {
                continue;
            }
            final Columns columns = columnsForLine(label, line, lines, cells);
            if (line == label.startLine()) {
                final int target = laneWidth + shiftedColumn(layout, columns.start(), this.glyphs);
                ensureLength(underline, Math.max(target, lane) + 1);
                underline.setCharAt(lane, this.glyphs == GlyphSet.ASCII ? '/' : '┏');
                underlineConnectors.add(new SnippetLayout.Connector(lane, label.label().isPrimary()));
                final char horizontal = this.glyphs == GlyphSet.ASCII ? '_'
                        : label.label().isPrimary() ? '━' : '─';
                for (int column = lane + 1; column < target; column++) {
                    if (underline.charAt(column) == ' ') {
                        underline.setCharAt(column, horizontal);
                        underlineConnectors.add(new SnippetLayout.Connector(column, label.label().isPrimary()));
                    }
                }
            } else {
                final int target = laneWidth + shiftedColumn(layout, columns.end(), this.glyphs);
                ensureLength(underline, Math.max(target, lane + 1) + 1);
                underline.setCharAt(lane, this.glyphs == GlyphSet.ASCII ? '|' : '┗');
                underlineConnectors.add(new SnippetLayout.Connector(lane, label.label().isPrimary()));
                final char horizontal = this.glyphs == GlyphSet.ASCII ? '_'
                        : label.label().isPrimary() ? '━' : '─';
                for (int column = lane + 1; column < Math.max(lane + 1, target - 1); column++) {
                    if (underline.charAt(column) == ' ') {
                        underline.setCharAt(column, horizontal);
                        underlineConnectors.add(new SnippetLayout.Connector(column, label.label().isPrimary()));
                    }
                }
                if (target > lane + 1 && underline.charAt(target - 1) == ' ') {
                    underline.setCharAt(target - 1,
                            label.label().isPrimary()
                                    ? (this.glyphs == GlyphSet.ASCII ? '^' : '━')
                                    : (this.glyphs == GlyphSet.ASCII ? '-' : '─'));
                    underlineConnectors.add(new SnippetLayout.Connector(target - 1, label.label().isPrimary()));
                }
                if (this.layout != HumanLayout.PROSE && label.message() != null) {
                    endMessages.add(label.message());
                }
            }
        }
        final String trimmedUnderline = trimTrailing(underline.toString());
        if (!trimmedUnderline.isEmpty() || !layout.inlineMessage().isEmpty() || !endMessages.isEmpty()) {
            final StringBuilder messageSuffix = new StringBuilder();
            if (!layout.inlineMessage().isEmpty()) {
                this.appendBoundedAnnotationMessage(context, trimmedUnderline, messageSuffix, layout.inlineMessage());
            }
            for (final String message : endMessages) {
                this.appendBoundedAnnotationMessage(context, trimmedUnderline, messageSuffix, message);
            }
            this.writeAnnotationRow(context, trimmedUnderline, messageSuffix.toString(), underlineConnectors);
        }
        for (int row = 0; row < layout.messageRows().size(); row++) {
            this.writeMessageAnnotationRow(context, " ".repeat(laneWidth) + layout.messageRows().get(row),
                    laneWidth, layout.messageConnectors(row));
        }
    }

    /**
     * Adds one cluster-safe middle-elided message when its annotation row has room.
     *
     * @param context active diagnostic context
     * @param decoration existing annotation decoration
     * @param suffix destination suffix including earlier messages
     * @param message safe one-line message text
     */
    private void appendBoundedAnnotationMessage(@NotNull final RenderContext context,
                                                @NotNull final String decoration,
                                                @NotNull final StringBuilder suffix,
                                                @NotNull final String message) {
        final int used = this.chromeWidth(context) + displayWidth(decoration, this.glyphs)
                + displayWidth(suffix.toString(), this.glyphs);
        final int messageColumns = this.maxWidth - used - 1;
        if (messageColumns <= 0) {
            return;
        }
        final String shown = TextSanitizer.middleElide(message, messageColumns, this.glyphs);
        if (!shown.isEmpty()) {
            suffix.append(' ').append(shown);
        }
    }

    /**
     * Maps one label's span to prepared columns on a selected physical line.
     *
     * @param label resolved display label
     * @param line selected physical line
     * @param lines unit line map
     * @param cells prepared selected line
     * @return non-negative half-open prepared columns, with empty spans widened to one
     */
    @NotNull
    private static Columns columnsForLine(@NotNull final LabelInfo label, final int line,
                                          @NotNull final LineMap lines, @NotNull final LineCells cells) {
        int start = label.startLine() < line ? 0 : cells.columnAt(label.display().start());
        int end = label.endLine() > line ? cells.width() : cells.endColumnAt(label.display().end());
        if (label.display().start() >= lines.lineContentEnd(line)) {
            start = cells.width();
        }
        start = clamp(start, 0, cells.width());
        end = clamp(end, start, cells.width());
        if (start == end) {
            end = start + 1;
        }
        return new Columns(start, end);
    }

    /**
     * Builds lane glyphs printed before one source line's text.
     *
     * @param line physical line
     * @param labels multi-line labels
     * @param lanes allocated lanes
     * @param width lane-gutter width
     * @return fixed-width lane gutter
     */
    @NotNull
    private String sourceLaneGutter(final int line, @NotNull final List<LabelInfo> labels,
                                    @NotNull final int[] lanes, final int width) {
        final char[] result = new char[width];
        Arrays.fill(result, ' ');
        for (int index = 0; index < labels.size(); index++) {
            if (lanes[index] >= 0 && line > labels.get(index).startLine() && line < labels.get(index).endLine()) {
                result[lanes[index]] = this.glyphs == GlyphSet.ASCII ? '|' : '┃';
            }
        }
        return new String(result);
    }

    /**
     * Converts an unwindowed display column to a window-relative content column.
     *
     * @param layout computed source window
     * @param column unwindowed display column
     * @param glyphs selected glyph repertoire
     * @return a clipped column after any leading fold marker
     */
    private static int shiftedColumn(@NotNull final SnippetLayout layout, final int column,
                                     @NotNull final GlyphSet glyphs) {
        final int prefix = layout.foldedLeft() ? (glyphs == GlyphSet.ASCII ? 3 : 1) : 0;
        final int suffix = layout.foldedRight() ? (glyphs == GlyphSet.ASCII ? 3 : 1) : 0;
        final int content = Math.max(0, layout.windowWidth() - prefix - suffix);
        return clamp(column - layout.windowStart(), 0, content) + prefix;
    }

    /**
     * Writes one numbered source row.
     *
     * @param context active diagnostic context
     * @param line zero-based physical line
     * @param laneGutter fixed-width lane prefix
     * @param cells prepared complete source line
     * @param layout computed retained window
     */
    private void writeSourceRow(@NotNull final RenderContext context, final int line,
                                @NotNull final String laneGutter, @NotNull final LineCells cells,
                                @NotNull final SnippetLayout layout) {
        final AnsiWriter writer = context.writer();
        writer.styled(StyleRole.LINE_NUMBER, this.lineNumber(line, context.gutterWidth()));
        if (this.layout != HumanLayout.PROSE) {
            writer.append(' ');
        }
        writer.styled(StyleRole.GUTTER, this.gutterBar());
        final String lineText = this.layout == HumanLayout.PROSE
                ? trimTrailing(layout.lineText()) : layout.lineText();
        if (this.layout == HumanLayout.PROSE && lineText.isEmpty()) {
            final String visibleLanes = trimTrailing(laneGutter);
            if (!visibleLanes.isEmpty()) {
                writer.append(' ');
                writer.append(visibleLanes);
            }
        } else if (!laneGutter.isEmpty() || !lineText.isEmpty()) {
            writer.append(' ');
            writer.append(laneGutter);
            this.writeWindowedSource(writer, cells, layout, lineText);
        }
        writer.newLine();
    }

    /**
     * Writes one source window while styling only visible escaped clusters.
     *
     * @param writer destination writer
     * @param cells prepared complete source line
     * @param layout computed retained window
     * @param lineText retained window text, with layout-specific trailing-space handling
     */
    private void writeWindowedSource(@NotNull final AnsiWriter writer, @NotNull final LineCells cells,
                                     @NotNull final SnippetLayout layout, @NotNull final String lineText) {
        final String fold = this.foldGlyph();
        if (layout.foldedLeft()) {
            writer.append(fold);
        }
        final int prefix = layout.foldedLeft() ? fold.length() : 0;
        final int suffix = layout.foldedRight() ? fold.length() : 0;
        final int contentEnd = lineText.length() - suffix;
        final String content = lineText.substring(prefix, contentEnd);
        final int preparedStart = cells.indexAtColumn(layout.windowStart());
        int cursor = 0;
        for (int cluster = 0; cluster < cells.clusterCount(); cluster++) {
            final int clusterStart = cells.indexOfCluster(cluster);
            final int clusterEnd = cells.indexOfCluster(cluster + 1);
            if (clusterEnd <= preparedStart) {
                continue;
            }
            final int relativeStart = Math.max(0, clusterStart - preparedStart);
            if (relativeStart >= content.length()) {
                break;
            }
            if (relativeStart > cursor) {
                writer.append(content.substring(cursor, relativeStart));
            }
            final int relativeEnd = Math.min(content.length(), clusterEnd - preparedStart);
            final String piece = content.substring(relativeStart, relativeEnd);
            if (cells.isEscaped(cluster)) {
                writer.styled(StyleRole.ESCAPE, piece);
            } else {
                writer.append(piece);
            }
            cursor = relativeEnd;
        }
        if (cursor < content.length()) {
            writer.append(content.substring(cursor));
        }
        if (layout.foldedRight()) {
            writer.append(fold);
        }
    }

    /**
     * Writes one annotation or message row beneath a source line.
     *
     * @param context active diagnostic context
     * @param decoration trailing-space-trimmed renderer decoration
     * @param messageSuffix unstyled message suffix including its leading separator, or empty
     * @param connectors explicit primary/secondary styling metadata for multi-line glyphs
     */
    private void writeAnnotationRow(@NotNull final RenderContext context,
                                    @NotNull final String decoration, @NotNull final String messageSuffix,
                                    @NotNull final List<SnippetLayout.Connector> connectors) {
        final AnsiWriter writer = context.writer();
        if (this.layout == HumanLayout.PROSE) {
            writer.repeat(' ', context.gutterWidth() + 2);
            this.writeAnnotationText(context, decoration, connectors);
            writer.append(messageSuffix);
        } else {
            writer.repeat(' ', context.gutterWidth() + 1);
            writer.styled(StyleRole.GUTTER, this.gutterBar());
            if (!decoration.isEmpty() || !messageSuffix.isEmpty()) {
                writer.append(' ');
                this.writeAnnotationText(context, decoration, connectors);
                writer.append(messageSuffix);
            }
        }
        writer.newLine();
    }

    /**
     * Writes one label-message row while styling only renderer-owned connector positions.
     *
     * <p>Explicit connector metadata prevents identical glyphs in user message text from receiving terminal style.
     *
     * @param context active diagnostic context
     * @param text trailing-space-trimmed message row including any lane prefix
     * @param prefixWidth UTF-16 width of the lane prefix prepended to the layout row
     * @param connectors connector positions relative to the layout row
     */
    private void writeMessageAnnotationRow(@NotNull final RenderContext context, @NotNull final String text,
                                           final int prefixWidth,
                                           @NotNull final List<SnippetLayout.Connector> connectors) {
        final AnsiWriter writer = context.writer();
        if (this.layout == HumanLayout.PROSE) {
            writer.repeat(' ', context.gutterWidth() + 2);
        } else {
            writer.repeat(' ', context.gutterWidth() + 1);
            writer.styled(StyleRole.GUTTER, this.gutterBar());
            if (!text.isEmpty()) {
                writer.append(' ');
            }
        }
        if (!text.isEmpty()) {
            int cursor = 0;
            for (final SnippetLayout.Connector connector : connectors) {
                final int index = prefixWidth + connector.index();
                if (index > cursor) {
                    writer.append(text.substring(cursor, index));
                }
                final String glyph = text.substring(index, index + 1);
                if (connector.primary()) {
                    writer.styled(StyleRole.PRIMARY_UNDERLINE, severityRole(context.severity()), glyph);
                } else {
                    writer.styled(StyleRole.SECONDARY_UNDERLINE, glyph);
                }
                cursor = index + 1;
            }
            if (cursor < text.length()) {
                writer.append(text.substring(cursor));
            }
        }
        writer.newLine();
    }

    /**
     * Styles primary and secondary underline glyph runs while leaving label text unstyled.
     *
     * @param context active diagnostic context
     * @param text annotation row text
     * @param connectors explicit primary/secondary metadata for otherwise ambiguous multi-line glyphs
     */
    private void writeAnnotationText(@NotNull final RenderContext context, @NotNull final String text,
                                     @NotNull final List<SnippetLayout.Connector> connectors) {
        final AnsiWriter writer = context.writer();
        int index = 0;
        while (index < text.length()) {
            final int role = annotationRole(text.charAt(index), index, connectors);
            int end = index + 1;
            while (end < text.length() && role == annotationRole(text.charAt(end), end, connectors)) {
                end++;
            }
            final String run = text.substring(index, end);
            if (role == 1) {
                writer.styled(StyleRole.PRIMARY_UNDERLINE, severityRole(context.severity()), run);
            } else if (role == 2) {
                writer.styled(StyleRole.SECONDARY_UNDERLINE, run);
            } else {
                writer.append(run);
            }
            index = end;
        }
    }

    /**
     * Classifies one annotation character for run grouping.
     *
     * @param value character to classify
     * @param index UTF-16 index of {@code value} in the annotation text
     * @param connectors explicit roles for ambiguous renderer-owned multi-line glyphs
     * @return {@code 1} primary, {@code 2} secondary or {@code 0} ordinary
     */
    private static int annotationRole(final char value, final int index,
                                      @NotNull final List<SnippetLayout.Connector> connectors) {
        for (final SnippetLayout.Connector connector : connectors) {
            if (connector.index() == index) {
                return connector.primary() ? 1 : 2;
            }
        }
        if (value == '^' || value == '━') {
            return 1;
        }
        return value == '-' || value == '─' ? 2 : 0;
    }

    /**
     * Writes one location arrow row.
     *
     * @param context active diagnostic context
     * @param location safe printable location text
     * @param secondary whether to use the secondary arrow
     */
    private void writeLocationRow(@NotNull final RenderContext context, @NotNull final String location,
                                  final boolean secondary) {
        final AnsiWriter writer = context.writer();
        if (this.layout == HumanLayout.PROSE) {
            if (secondary) {
                writer.append("In ");
                writer.styled(StyleRole.PATH, location);
                writer.append(':');
                writer.newLine();
            }
            return;
        }
        if (this.glyphs == GlyphSet.ASCII) {
            writer.repeat(' ', context.gutterWidth());
            writer.styled(StyleRole.GUTTER, secondary ? "::: " : "--> ");
        } else {
            writer.repeat(' ', context.gutterWidth() + 1);
            writer.styled(StyleRole.GUTTER, secondary ? "├▸ " : "╭▸ ");
        }
        writer.styled(StyleRole.PATH, location);
        writer.newLine();
    }

    /**
     * Writes an empty or textual gutter child row.
     *
     * @param context active diagnostic context
     * @param text safe printable child text, possibly empty
     */
    private void writeBar(@NotNull final RenderContext context, @NotNull final String text) {
        final AnsiWriter writer = context.writer();
        if (this.layout == HumanLayout.PROSE) {
            if (!text.isEmpty()) {
                writer.append(text);
                writer.newLine();
            }
            return;
        }
        writer.repeat(' ', context.gutterWidth() + 1);
        writer.styled(StyleRole.GUTTER, this.gutterBar());
        if (!text.isEmpty()) {
            writer.append(' ');
            writer.append(text);
        }
        writer.newLine();
    }

    /**
     * Resolves one location while preserving explicit malformed-source text.
     *
     * @param span source span to locate
     * @param sources owning source map
     * @return optional printable location and display span
     */
    @NotNull
    private Location location(@NotNull final Span span, @NotNull final SourceMap sources) {
        final SourceUnit original = sources.findUnit(span.unit());
        if (original == null) {
            final String unknown = "<unknown source " + span.unit() + "> (" + span.start() + ".." + span.end()
                    + ")";
            return new Location(unknown, null, unknown);
        }
        final ResolvedSpan resolved = Provenance.resolve(span, sources);
        final Span display = resolved.display();
        if (display == null) {
            return Location.NONE;
        }
        final SourceUnit unit = sources.findUnit(display.unit());
        if (unit == null) {
            final String unknown = "<unknown source " + display.unit() + "> (" + display.start() + ".."
                    + display.end() + ")";
            return new Location(unknown, null, unknown);
        }
        final String path = this.formatPath(unit);
        if (display.end() > unit.length()) {
            final String invalid = path + ": (invalid span " + display.start() + ".." + display.end() + ')';
            return new Location(invalid, null, invalid);
        }
        if (this.presumedLocations) {
            try {
                if (!sources.lineRemaps(unit.id()).isEmpty()) {
                    final PresumedPosition position = sources.presumedPosition(
                            unit.id(), display.start(), this.headerColumnUnit);
                    final String shownPath = position.name().equals(unit.name()) ? path
                            : TextSanitizer.sanitizeMessage(position.name(), this.glyphs);
                    return new Location(shownPath + ':' + position.line() + ':' + position.column(), display,
                            shownPath);
                }
            } catch (final IllegalArgumentException ignored) {
                // A concurrent source-map sweep can invalidate a remap query after the display unit was captured.
            }
        }
        final LineMap lines = unit.text().lines();
        final int line = incrementSaturated(lines.lineOf(display.start()));
        final int column = incrementSaturated(lines.column(display.start(), this.headerColumnUnit));
        return new Location(path + ':' + line + ':' + column, display, path);
    }

    /**
     * Invokes and validates the configured path formatter, then sanitizes terminal structure.
     *
     * @param unit live display unit
     * @return non-null safe printable path
     * @throws NullPointerException if the formatter returns {@code null}
     */
    @NotNull
    private String formatPath(@NotNull final SourceUnit unit) {
        final String value = this.pathFormatter.format(unit);
        final String required = Objects.requireNonNull(value,
                "pathFormatter returned null for " + unit.name());
        return TextSanitizer.sanitizeMessage(required, this.glyphs);
    }

    /**
     * Writes all child material after main source sections in stable category order.
     *
     * @param context active diagnostic context
     * @param diagnostic source diagnostic
     * @param prepared resolved per-diagnostic data
     * @param state state shared only by one list render
     */
    private void writeChildren(@NotNull final RenderContext context, @NotNull final Diagnostic diagnostic,
                               @NotNull final PreparedDiagnostic prepared, @NotNull final RenderState state) {
        final ProvenanceChildren provenance = this.provenanceChildren(prepared.anchorResolved(), context.sources(),
                state);
        state.previousIncludeBlock(provenance.includeKey());
        if (!this.hasChildren(diagnostic, prepared, provenance)) {
            return;
        }
        this.writeBar(context, "");
        if (this.includeNotes) {
            for (final Note note : diagnostic.notes()) {
                this.writeNote(context, note);
            }
        }
        for (final String message : prepared.droppedMessages()) {
            this.writeChildLine(context, NoteKind.NOTE, message + " (in generated text)");
        }
        this.writeProvenance(context, diagnostic, prepared.anchorResolved(), provenance);
        this.writeTrace(context, diagnostic.trace());
        this.writeSuggestions(context, diagnostic, prepared.inlineSuggestionIndex());
    }

    /**
     * Reports whether any enabled child category can produce output.
     *
     * @param diagnostic diagnostic to inspect
     * @param prepared resolved presentation data
     * @param provenance already prepared visible provenance child data
     * @return {@code true} when a child separator and at least one child are required
     */
    private boolean hasChildren(@NotNull final Diagnostic diagnostic, @NotNull final PreparedDiagnostic prepared,
                                @NotNull final ProvenanceChildren provenance) {
        if (this.includeNotes && !diagnostic.notes().isEmpty()) {
            return true;
        }
        if (!prepared.droppedMessages().isEmpty() || !diagnostic.trace().isEmpty() || provenance.visible()) {
            return true;
        }
        for (int index = 0; index < diagnostic.suggestions().size(); index++) {
            if (index != prepared.inlineSuggestionIndex()
                    && diagnostic.suggestions().get(index).style() != SuggestionStyle.TOOL_ONLY) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves visible provenance children once so their separator and output agree.
     *
     * @param resolved resolved anchor, or {@code null}
     * @param sources owning source map
     * @param state state shared only by one list render
     * @return prepared visible provenance child data
     */
    @NotNull
    private ProvenanceChildren provenanceChildren(@Nullable final ResolvedSpan resolved,
                                                  @NotNull final SourceMap sources,
                                                  @NotNull final RenderState state) {
        if (resolved == null) {
            return ProvenanceChildren.NONE;
        }
        final StringBuilder includeKey = new StringBuilder();
        final List<String> includeLines = new ArrayList<>();
        final Elision<OriginFrame> includes = Elision.of(resolved.includeFrames(), this.backtraceLimit);
        for (final OriginFrame frame : includes.head()) {
            this.addIncludeLine(includeLines, includeKey, frame, sources);
        }
        if (includes.skipped() > 0) {
            final String line = "... " + includes.skipped() + " more include levels ...";
            includeLines.add(line);
            includeKey.append(line).append('\n');
        }
        for (final OriginFrame frame : includes.tail()) {
            this.addIncludeLine(includeLines, includeKey, frame, sources);
        }
        final String key = includeKey.toString();
        final boolean repeated = this.collapseRepeatedIncludeChains && !key.isEmpty()
                && key.equals(state.previousIncludeBlock());
        final boolean expansion = !this.macroBacktrace
                && resolved.expansionFrames().stream().anyMatch(frame -> !frame.argument());
        final boolean generated = resolved.display() == null
                && resolved.frames().stream().anyMatch(frame -> frame.kind() == OriginKind.SYNTHETIC);
        return new ProvenanceChildren(List.copyOf(includeLines), key, repeated, expansion, generated,
                resolved.truncated());
    }

    /**
     * Writes one model note as a flat line or a located secondary section.
     *
     * @param context active diagnostic context
     * @param note note to write
     */
    private void writeNote(@NotNull final RenderContext context, @NotNull final Note note) {
        final String message = this.messageText(note.message(), context.localizer());
        if (!note.isLocated()) {
            this.writeChildLine(context, note.kind(), message);
            return;
        }
        final List<LabelInfo> labels = new ArrayList<>();
        for (int index = 0; index < note.labels().size(); index++) {
            final Label source = note.labels().get(index);
            final Label secondary = new Label(source.span(), source.message(), LabelStyle.SECONDARY);
            final LabelInfo resolved = this.resolveLabel(secondary, index, context.sources(), context.localizer());
            if (resolved != null) {
                labels.add(resolved);
            }
        }
        if (labels.isEmpty()) {
            this.writeChildLine(context, note.kind(), message);
            return;
        }
        this.writeChildLine(context, note.kind(), message);
        final LinkedHashMap<SourceId, List<LabelInfo>> groups = new LinkedHashMap<>();
        for (final LabelInfo label : labels) {
            groups.computeIfAbsent(label.display().unit(), ignored -> new ArrayList<>()).add(label);
        }
        for (final List<LabelInfo> group : groups.values()) {
            final Section section = new Section(group.getFirst().unit(), List.copyOf(group),
                    group.getFirst().display(), false, false);
            this.writeSection(context, section, true);
        }
    }

    /**
     * Writes a styled flat note or help child line.
     *
     * @param context active diagnostic context
     * @param kind note/help keyword selection
     * @param message safe one-line message text
     */
    private void writeChildLine(@NotNull final RenderContext context, @NotNull final NoteKind kind,
                                @NotNull final String message) {
        final AnsiWriter writer = context.writer();
        if (this.layout == HumanLayout.PROSE) {
            writer.styled(kind == NoteKind.NOTE ? StyleRole.NOTE : StyleRole.HELP,
                    kind == NoteKind.NOTE ? "Note:" : "Hint:");
            final String sentence = ProseText.sentence(message);
            if (!sentence.isEmpty()) {
                writer.append(' ');
                writer.append(sentence);
            }
            writer.newLine();
            return;
        }
        writer.repeat(' ', context.gutterWidth() + 1);
        writer.styled(StyleRole.GUTTER, this.gutterBar());
        writer.append(" = ");
        writer.styled(kind == NoteKind.NOTE ? StyleRole.NOTE : StyleRole.HELP,
                kind == NoteKind.NOTE ? "note:" : "help:");
        writer.append(' ');
        writer.append(message);
        writer.newLine();
    }

    /**
     * Writes expansion, include, synthetic and truncation provenance notes for the anchor.
     *
     * @param context active diagnostic context
     * @param diagnostic diagnostic supplying severity wording
     * @param resolved resolved anchor, or {@code null}
     * @param provenance resolved visible provenance child data
     */
    private void writeProvenance(@NotNull final RenderContext context, @NotNull final Diagnostic diagnostic,
                                 @Nullable final ResolvedSpan resolved,
                                 @NotNull final ProvenanceChildren provenance) {
        if (resolved == null) {
            return;
        }
        if (!this.macroBacktrace) {
            final List<String> names = new ArrayList<>();
            for (final OriginFrame frame : resolved.expansionFrames()) {
                if (!frame.argument()) {
                    names.add(TextSanitizer.sanitizeMessage(frame.name(), this.glyphs));
                }
            }
            if (!names.isEmpty()) {
                if (this.layout == HumanLayout.PROSE) {
                    this.writeProseLine(context, ProseText.sentence(expansionOriginText(
                            "This comes from the expansion of ", names, this.backtraceLimit)));
                } else {
                    this.writeChildLine(context, NoteKind.NOTE,
                            expansionOriginText("this " + diagnostic.severity().label()
                                    + " originates in the expansion of ", names, this.backtraceLimit));
                }
            }
        }

        if (!provenance.repeated()) {
            for (final String line : provenance.includeLines()) {
                if (this.layout == HumanLayout.PROSE && line.startsWith("in file included from ")) {
                    this.writeProseLine(context, ProseText.sentence(
                            "This file is included from " + line.substring("in file included from ".length())));
                } else {
                    this.writeChildLine(context, NoteKind.NOTE, line);
                }
            }
        }
        if (resolved.display() == null) {
            for (final OriginFrame frame : resolved.frames()) {
                if (frame.kind() == OriginKind.SYNTHETIC) {
                    this.writeChildLine(context, NoteKind.NOTE,
                            "in generated text: " + TextSanitizer.sanitizeMessage(frame.name(), this.glyphs));
                    break;
                }
            }
        }
        if (resolved.truncated()) {
            this.writeChildLine(context, NoteKind.NOTE, "origin chain truncated after 256 frames");
        }
    }

    /**
     * Writes one already cased prose line without a note or hint prefix.
     *
     * @param context active diagnostic context
     * @param text complete safe prose line
     */
    private void writeProseLine(@NotNull final RenderContext context, @NotNull final String text) {
        if (!text.isEmpty()) {
            context.writer().append(text);
            context.writer().newLine();
        }
    }

    /**
     * Adds one formatted include-chain line and its comparison key.
     *
     * @param lines destination visible lines
     * @param key deterministic block-comparison key
     * @param frame include provenance frame
     * @param sources owning source map
     */
    private void addIncludeLine(@NotNull final List<String> lines, @NotNull final StringBuilder key,
                                @NotNull final OriginFrame frame, @NotNull final SourceMap sources) {
        if (frame.site() == null) {
            return;
        }
        final Location location = this.location(frame.site(), sources);
        if (location.text() == null) {
            return;
        }
        final String line = "in file included from " + location.text();
        lines.add(line);
        key.append(line).append('\n');
    }

    /**
     * Writes an elided trace in innermost-first model order.
     *
     * @param context active diagnostic context
     * @param frames immutable trace frames
     */
    private void writeTrace(@NotNull final RenderContext context, @NotNull final List<TraceFrame> frames) {
        final Elision<TraceFrame> shown = Elision.of(frames, this.traceLimit);
        for (final TraceFrame frame : shown.head()) {
            this.writeTraceFrame(context, frame);
        }
        if (shown.skipped() > 0) {
            this.writeChildLine(context, NoteKind.NOTE,
                    "... " + shown.skipped() + " frames skipped ...");
        }
        for (final TraceFrame frame : shown.tail()) {
            this.writeTraceFrame(context, frame);
        }
    }

    /**
     * Writes one located or locationless trace frame.
     *
     * @param context active diagnostic context
     * @param frame trace frame to write
     */
    private void writeTraceFrame(@NotNull final RenderContext context, @NotNull final TraceFrame frame) {
        final String description = this.messageText(frame.description(), context.localizer());
        if (frame.span() == null) {
            this.writeChildLine(context, NoteKind.NOTE, "in " + description);
            return;
        }
        final Location location = this.location(frame.span(), context.sources());
        final String suffix = location.text() == null ? "" : " at " + location.text();
        this.writeChildLine(context, NoteKind.NOTE, "in " + description + suffix);
    }

    /**
     * Writes non-inline suggestions in model order.
     *
     * @param context active diagnostic context
     * @param diagnostic source diagnostic
     * @param inlineIndex original suggestion index already embedded in the anchor label
     */
    private void writeSuggestions(@NotNull final RenderContext context, @NotNull final Diagnostic diagnostic,
                                  final int inlineIndex) {
        for (int index = 0; index < diagnostic.suggestions().size(); index++) {
            if (index == inlineIndex) {
                continue;
            }
            final Suggestion original = diagnostic.suggestions().get(index);
            if (original.style() == SuggestionStyle.TOOL_ONLY) {
                continue;
            }
            final String message = this.messageText(original.message(), context.localizer());
            final Suggestion mapped = Provenance.mapToEditable(original, context.sources());
            if (mapped == null || original.style() == SuggestionStyle.MESSAGE_ONLY) {
                this.writeChildLine(context, NoteKind.HELP, message);
                continue;
            }
            this.writeSuggestionDiff(context, mapped, message);
        }
    }

    /**
     * Writes one before-and-after suggestion diff, bounded to eight changed rows.
     *
     * <p>When no mapped edit group can produce source rows, writes the explanation as a plain help child instead.
     *
     * @param context active diagnostic context
     * @param suggestion mapped editable suggestion
     * @param message safe suggestion explanation
     */
    private void writeSuggestionDiff(@NotNull final RenderContext context, @NotNull final Suggestion suggestion,
                                     @NotNull final String message) {
        final LinkedHashMap<SourceId, List<TextEdit>> groups = new LinkedHashMap<>();
        for (final TextEdit edit : suggestion.edits()) {
            groups.computeIfAbsent(edit.span().unit(), ignored -> new ArrayList<>()).add(edit);
        }
        boolean hasRenderableGroup = false;
        for (final List<TextEdit> edits : groups.values()) {
            final SourceUnit unit = context.sources().findUnit(edits.getFirst().span().unit());
            if (unit != null && edits.stream().noneMatch(edit -> edit.span().end() > unit.length())) {
                hasRenderableGroup = true;
                break;
            }
        }
        if (!hasRenderableGroup) {
            this.writeChildLine(context, NoteKind.HELP, message);
            return;
        }
        final AnsiWriter writer = context.writer();
        writer.styled(StyleRole.HELP, "help:");
        writer.append(' ');
        writer.append(message);
        writer.newLine();
        this.writeBar(context, "");
        int emitted = 0;
        int total = 0;
        boolean firstUnit = true;
        for (final List<TextEdit> edits : groups.values()) {
            final SourceUnit unit = context.sources().findUnit(edits.getFirst().span().unit());
            if (unit == null || edits.stream().anyMatch(edit -> edit.span().end() > unit.length())) {
                continue;
            }
            if (!firstUnit) {
                final Location location = this.location(edits.getFirst().span(), context.sources());
                if (location.text() != null) {
                    this.writeLocationRow(context, location.text(), true);
                }
            }
            firstUnit = false;
            final DiffBlock block = diffBlock(unit, edits);
            total += block.oldLines().size() + block.newLines().size();
            for (int index = 0; index < block.oldLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                this.writeDiffRow(context, block.firstLine() + index, '-', block.oldLines().get(index));
                emitted++;
            }
            for (int index = 0; index < block.newLines().size() && emitted < MAX_DIFF_ROWS; index++) {
                this.writeDiffRow(context, block.firstLine() + index, '+', block.newLines().get(index));
                emitted++;
            }
        }
        if (total > emitted) {
            this.writeBar(context, this.foldGlyph() + " " + (total - emitted) + " more changed lines");
        }
        this.writeBar(context, "");
    }

    /**
     * Builds old and edited line lists for one suggestion unit.
     *
     * @param unit editable source unit
     * @param edits sorted edits in that unit
     * @return immutable block lines and first physical line
     */
    @NotNull
    private static DiffBlock diffBlock(@NotNull final SourceUnit unit, @NotNull final List<TextEdit> edits) {
        final SourceText source = unit.text();
        final LineMap lines = source.lines();
        final int firstLine = lines.lineOf(edits.getFirst().span().start());
        final int lastLine = lines.lineOf(edits.getLast().span().end());
        final int blockStart = lines.lineStart(firstLine);
        final int blockEnd = Math.max(lines.lineContentEnd(lastLine), edits.getLast().span().end());
        final String oldBlock = source.slice(blockStart, blockEnd);
        final StringBuilder changed = new StringBuilder(oldBlock);
        for (int index = edits.size() - 1; index >= 0; index--) {
            final TextEdit edit = edits.get(index);
            changed.replace(edit.span().start() - blockStart, edit.span().end() - blockStart,
                    edit.replacement());
        }
        final boolean emptyInsertion = oldBlock.isEmpty()
                && edits.stream().allMatch(TextEdit::isInsertion);
        final List<String> oldLines = emptyInsertion ? List.of() : splitLines(oldBlock);
        final List<String> newLines = splitLines(changed.toString());
        return new DiffBlock(firstLine, oldLines, newLines);
    }

    /**
     * Splits text with source line-map semantics while excluding terminators.
     *
     * @param value text to split
     * @return immutable line-content list with at least one element for non-empty text
     */
    @NotNull
    private static List<String> splitLines(@NotNull final String value) {
        if (value.isEmpty()) {
            return List.of();
        }
        final SourceText text = SourceText.of("<suggestion>", value);
        final LineMap lines = text.lines();
        final List<String> result = new ArrayList<>(lines.lineCount());
        for (int line = 0; line < lines.lineCount(); line++) {
            if (line + 1 == lines.lineCount() && lines.lineStart(line) == value.length()) {
                break;
            }
            result.add(text.slice(lines.lineStart(line), lines.lineContentEnd(line)));
        }
        return List.copyOf(result);
    }

    /**
     * Writes one bounded deletion or insertion row.
     *
     * @param context active diagnostic context
     * @param line zero-based physical line to number
     * @param sign {@code -} or {@code +}
     * @param rawLine raw changed line content
     */
    private void writeDiffRow(@NotNull final RenderContext context, final int line, final char sign,
                              @NotNull final String rawLine) {
        final LineCells cells = LineCells.prepare(rawLine, 0, rawLine.length(), this.tabWidth, this.glyphs);
        final int available = Math.max(1, this.maxWidth - this.chromeWidth(context));
        final SnippetLayout layout = SnippetLayout.of(cells, List.of(), available, this.glyphs);
        final AnsiWriter writer = context.writer();
        writer.styled(StyleRole.LINE_NUMBER, this.lineNumber(line, context.gutterWidth()));
        if (this.layout != HumanLayout.PROSE) {
            writer.append(' ');
        }
        final String lineText = this.layout == HumanLayout.PROSE
                ? trimTrailing(layout.lineText()) : layout.lineText();
        final String row = this.layout == HumanLayout.PROSE && lineText.isEmpty()
                ? Character.toString(sign) : sign + " " + lineText;
        writer.styled(sign == '+' ? StyleRole.INSERTION : StyleRole.DELETION, row);
        writer.newLine();
    }

    /**
     * Builds aggregate counting and explanation footer text.
     *
     * @param diagnostics complete diagnostic list
     * @param colorEnabled resolved colour state
     * @return footer text without a trailing blank line
     */
    @NotNull
    private String footerText(@NotNull final DiagnosticList diagnostics, final boolean colorEnabled) {
        final StringBuilder buffer = new StringBuilder();
        final AnsiWriter writer = new AnsiWriter(buffer, this.palette, colorEnabled, this.hyperlinks);
        final int errors = diagnostics.count(Severity.ERROR) + diagnostics.count(Severity.BUG);
        final int warnings = diagnostics.count(Severity.WARNING);
        if (errors > 0) {
            final StringBuilder counting = new StringBuilder("aborting due to ")
                    .append(errors)
                    .append(errors == 1 ? " previous error" : " previous errors");
            if (warnings > 0) {
                counting.append("; ").append(warnings)
                        .append(warnings == 1 ? " warning emitted" : " warnings emitted");
            }
            this.writeFooterCountingLine(writer, StyleRole.ERROR, "error:", counting.toString());
        } else if (warnings > 0) {
            final String counting = warnings + (warnings == 1 ? " warning emitted" : " warnings emitted");
            this.writeFooterCountingLine(writer, StyleRole.WARNING, "warning:", counting);
        }
        if (this.explainCommand != null) {
            final LinkedHashMap<String, DiagnosticCode> explainable = new LinkedHashMap<>();
            for (final Diagnostic diagnostic : diagnostics) {
                final DiagnosticCode code = diagnostic.code();
                if (code != null && !explainable.containsKey(code.id())
                        && code.space().explanation(code) != null) {
                    explainable.put(code.id(), code);
                }
            }
            if (explainable.size() == 1) {
                final String id = explainable.keySet().iterator().next();
                final String line = "for more information about this error, try `"
                        + TextSanitizer.sanitizeMessage(this.explainCommand, this.glyphs) + ' ' + id + '`';
                this.writeFooterSentence(writer, line);
            } else if (explainable.size() > 1) {
                final StringBuilder detailed = new StringBuilder("some errors have detailed explanations: ");
                int index = 0;
                String first = null;
                for (final String id : explainable.keySet()) {
                    if (first == null) {
                        first = id;
                    }
                    if (index == MAX_EXPLAIN_IDS) {
                        break;
                    }
                    if (index > 0) {
                        detailed.append(", ");
                    }
                    detailed.append(id);
                    index++;
                }
                if (explainable.size() > MAX_EXPLAIN_IDS) {
                    detailed.append(" and ").append(explainable.size() - MAX_EXPLAIN_IDS).append(" more");
                }
                detailed.append('.');
                this.writeFooterSentence(writer, detailed.toString());
                final String line = "for more information about an error, try `"
                        + TextSanitizer.sanitizeMessage(this.explainCommand, this.glyphs) + ' '
                        + Objects.requireNonNull(first, "first") + '`';
                this.writeFooterSentence(writer, line);
            }
        }
        return buffer.toString();
    }

    /**
     * Writes one styled counting footer line in layout-specific sentence casing.
     *
     * @param writer destination footer writer
     * @param role severity style role
     * @param keyword lower-case annotated keyword including its colon
     * @param text uncapitalized counting text without a terminator
     */
    private void writeFooterCountingLine(@NotNull final AnsiWriter writer, @NotNull final StyleRole role,
                                         @NotNull final String keyword, @NotNull final String text) {
        writer.styled(role, this.layout == HumanLayout.PROSE ? ProseText.capitalize(keyword) : keyword);
        writer.append(' ');
        writer.append(this.layout == HumanLayout.PROSE ? ProseText.sentence(text) : text);
        writer.newLine();
    }

    /**
     * Writes one explanation footer line with prose casing only in the prose layout.
     *
     * @param writer destination footer writer
     * @param text complete annotated-layout line text
     */
    private void writeFooterSentence(@NotNull final AnsiWriter writer, @NotNull final String text) {
        writer.append(this.layout == HumanLayout.PROSE ? ProseText.sentence(text) : text);
        writer.newLine();
    }

    /**
     * Renders one structured non-headline message as safe one-line text.
     *
     * @param message structured message
     * @param bound diagnostic-scoped localizer, or {@code null}
     * @return localized when configured, then sanitized plain text
     */
    @NotNull
    private String messageText(@NotNull final Message message, @Nullable final MessageLocalizer bound) {
        final PlainMessageStyler styler = new PlainMessageStyler();
        this.appendMessage(message, styler, bound);
        return TextSanitizer.sanitizeMessage(styler.text(), this.glyphs);
    }

    /**
     * Binds the current diagnostic code to the optional user localizer.
     *
     * @param code current diagnostic code, or {@code null}
     * @return one diagnostic-scoped adapter, or {@code null} when localization is disabled
     */
    @Nullable
    private MessageLocalizer bind(@Nullable final DiagnosticCode code) {
        if (this.localizer == null) {
            return null;
        }
        return (template, ignored, locale) -> this.localizer.localize(template, code, locale);
    }

    /**
     * Streams one message through its English pattern or the diagnostic-scoped localizer.
     *
     * @param message structured message to stream
     * @param styler destination callback
     * @param bound diagnostic-scoped localizer, or {@code null}
     */
    private void appendMessage(@NotNull final Message message, @NotNull final MessageStyler styler,
                               @Nullable final MessageLocalizer bound) {
        if (bound == null) {
            message.appendTo(styler);
        } else {
            message.appendTo(styler, bound, Objects.requireNonNull(this.locale, "locale"));
        }
    }

    /**
     * Builds the anchor annotation inferred from the outermost non-argument expansion.
     *
     * @param resolved resolved anchor
     * @return inferred text, or {@code null}
     */
    @Nullable
    private String expansionAnchorMessage(@NotNull final ResolvedSpan resolved) {
        String name = null;
        for (final OriginFrame frame : resolved.expansionFrames()) {
            if (!frame.argument()) {
                name = TextSanitizer.sanitizeMessage(frame.name(), this.glyphs);
            }
        }
        return name == null ? null : "in this expansion of `" + name + '`';
    }

    /**
     * Builds the collapsed expansion-origin note text.
     *
     * @param lead complete text before the first expansion name
     * @param names innermost-first expansion names
     * @param limit retained-name limit where zero disables elision
     * @return complete safe note text
     */
    @NotNull
    private static String expansionOriginText(@NotNull final String lead, @NotNull final List<String> names,
                                              final int limit) {
        final Elision<String> shown = Elision.of(names, limit);
        final List<String> parts = new ArrayList<>();
        for (final String name : shown.head()) {
            parts.add('`' + name + '`');
        }
        if (shown.skipped() > 0) {
            parts.add("... " + shown.skipped() + " more ...");
        }
        for (final String name : shown.tail()) {
            parts.add('`' + name + '`');
        }
        final StringBuilder result = new StringBuilder(lead).append(parts.getFirst());
        if (parts.size() > 1) {
            result.append(" (which comes from the expansion of ");
            for (int index = 1; index < parts.size(); index++) {
                if (index > 1) {
                    result.append(", ");
                }
                result.append(parts.get(index));
            }
            result.append(')');
        }
        return result.toString();
    }

    /**
     * Returns the display width reserved before source or diff content.
     *
     * @param context active diagnostic context
     * @return gutter width plus the selected layout's fixed chrome
     */
    private int chromeWidth(@NotNull final RenderContext context) {
        return context.gutterWidth() + (this.layout == HumanLayout.PROSE ? 2 : 3);
    }

    /**
     * Returns the line-number field for one physical line.
     *
     * @param zeroBased zero-based physical line
     * @param width gutter field width
     * @return right-aligned decimal text or {@code LL}
     */
    @NotNull
    private String lineNumber(final int zeroBased, final int width) {
        if (this.anonymizeLineNumbers) {
            return "LL";
        }
        final String value = Integer.toString(incrementSaturated(zeroBased));
        return " ".repeat(Math.max(0, width - value.length())) + value;
    }

    /**
     * Returns the selected single-column gutter bar.
     *
     * @return ASCII or Unicode gutter glyph
     */
    @NotNull
    private String gutterBar() {
        return this.glyphs == GlyphSet.ASCII ? "|" : "│";
    }

    /**
     * Returns the selected fold marker.
     *
     * @return three ASCII dots or one Unicode ellipsis
     */
    @NotNull
    private String foldGlyph() {
        return this.glyphs == GlyphSet.ASCII ? "..." : "…";
    }

    /**
     * Maps a severity to its semantic palette role.
     *
     * @param severity severity to map
     * @return corresponding style role
     */
    @NotNull
    private static StyleRole severityRole(@NotNull final Severity severity) {
        return switch (severity) {
            case ERROR -> StyleRole.ERROR;
            case WARNING -> StyleRole.WARNING;
            case INFO -> StyleRole.INFO;
            case HINT -> StyleRole.HINT;
            case BUG -> StyleRole.BUG;
        };
    }

    /**
     * Measures already safe text in selected renderer glyph semantics.
     *
     * @param value text to measure
     * @param glyphs selected glyph repertoire
     * @return saturated terminal-cell width
     */
    private static int displayWidth(@NotNull final String value, @NotNull final GlyphSet glyphs) {
        return TextSanitizer.displayWidth(value, 0, value.length(), 4, glyphs);
    }

    /**
     * Converts a non-negative zero-based value to one-based form without wrapping.
     *
     * @param value zero-based value
     * @return {@code value + 1}, saturated at {@link Integer#MAX_VALUE}
     */
    private static int incrementSaturated(final int value) {
        return value == Integer.MAX_VALUE ? value : value + 1;
    }

    /**
     * Clamps one integer to inclusive bounds.
     *
     * @param value candidate value
     * @param minimum inclusive lower bound
     * @param maximum inclusive upper bound
     * @return nearest in-range value
     */
    private static int clamp(final int value, final int minimum, final int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    /**
     * Extends a row builder with blanks until it reaches a required length.
     *
     * @param value mutable row
     * @param length required minimum length
     */
    private static void ensureLength(@NotNull final StringBuilder value, final int length) {
        while (value.length() < length) {
            value.append(' ');
        }
    }

    /**
     * Removes trailing ASCII blanks from one row.
     *
     * @param value row text
     * @return unchanged text or a trailing-space-free prefix
     */
    @NotNull
    private static String trimTrailing(@NotNull final String value) {
        int end = value.length();
        while (end > 0 && value.charAt(end - 1) == ' ') {
            end--;
        }
        return value.substring(0, end);
    }

    /**
     * Builds immutable human renderers from progressively selected options.
     *
     * <p>A new builder selects the annotated layout, ASCII glyphs, no colour, the standard palette, width 100, tab
     * width 4, no context lines, 16 snippet lines, presumed code-point locations, no macro backtrace, six retained
     * provenance and trace frames, notes and footer enabled, unit-name paths and no hyperlinks or explain command.
     *
     * <!-- @formatter:off -->
     * <p>{@snippet lang=java id=humanRenderLabelled :
     * final SourceMap sources = SourceMap.create();
     * final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
     * final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an expression"))
     *         .primary(unit.span(4, 5), "expected an expression")
     *         .help("insert a value before the operator")
     *         .build();
     * return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
     * }
     * <!-- @formatter:on -->
     *
     * <p>Builders are mutable and confined to one thread. Built renderers are immutable and independent of later
     * builder changes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Current presentation layout.
         */
        @NotNull
        private HumanLayout layout = HumanLayout.ANNOTATED;

        /**
         * Current renderer-owned glyph repertoire.
         */
        @NotNull
        private GlyphSet glyphs = GlyphSet.ASCII;

        /**
         * Current colour policy.
         */
        @NotNull
        private ColorMode color = ColorMode.NEVER;

        /**
         * Current semantic palette.
         */
        @NotNull
        private Palette palette = Palette.standard();

        /**
         * Current tab stop width.
         */
        private int tabWidth = 4;

        /**
         * Current intended snippet-row width.
         */
        private int maxWidth = 100;

        /**
         * Current context-line count.
         */
        private int contextLines;

        /**
         * Current source-line cap per section.
         */
        private int snippetLineLimit = 16;

        /**
         * Current location-header column unit.
         */
        @NotNull
        private ColumnUnit headerColumnUnit = ColumnUnit.CODE_POINT;

        /**
         * Whether presumed line remaps are applied.
         */
        private boolean presumedLocations = true;

        /**
         * Whether expansion backtraces receive source sections.
         */
        private boolean macroBacktrace;

        /**
         * Current retained provenance-frame limit.
         */
        private int backtraceLimit = 6;

        /**
         * Current retained trace-frame limit.
         */
        private int traceLimit = 6;

        /**
         * Whether model note and help children are emitted.
         */
        private boolean includeNotes = true;

        /**
         * Whether equal adjacent include blocks are collapsed per list render.
         */
        private boolean collapseRepeatedIncludeChains;

        /**
         * Whether portable OSC 8 links are emitted.
         */
        private boolean hyperlinks;

        /**
         * Current path presentation policy.
         */
        @NotNull
        private PathFormatter pathFormatter = PathFormatter.unitName();

        /**
         * Current explain-command prefix, or {@code null}.
         */
        @Nullable
        private String explainCommand;

        /**
         * Whether footer output is enabled.
         */
        private boolean footer = true;

        /**
         * Whether snippet and diff line numbers are anonymized.
         */
        private boolean anonymizeLineNumbers;

        /**
         * Current structured-argument width limit.
         */
        private int argumentWidthLimit = 256;

        /**
         * Current optional localized-pattern provider.
         */
        @Nullable
        private MessageLocalizer localizer;

        /**
         * Locale paired with {@link #localizer}.
         */
        @Nullable
        private Locale locale;

        /**
         * Creates a builder carrying documented deterministic defaults.
         */
        private Builder() {
        }

        /**
         * Copies every renderer option into an independent builder.
         *
         * @param renderer immutable option source
         */
        private Builder(@NotNull final HumanRenderer renderer) {
            this.layout = renderer.layout;
            this.glyphs = renderer.glyphs;
            this.color = renderer.color;
            this.palette = renderer.palette;
            this.tabWidth = renderer.tabWidth;
            this.maxWidth = renderer.maxWidth;
            this.contextLines = renderer.contextLines;
            this.snippetLineLimit = renderer.snippetLineLimit;
            this.headerColumnUnit = renderer.headerColumnUnit;
            this.presumedLocations = renderer.presumedLocations;
            this.macroBacktrace = renderer.macroBacktrace;
            this.backtraceLimit = renderer.backtraceLimit;
            this.traceLimit = renderer.traceLimit;
            this.includeNotes = renderer.includeNotes;
            this.collapseRepeatedIncludeChains = renderer.collapseRepeatedIncludeChains;
            this.hyperlinks = renderer.hyperlinks;
            this.pathFormatter = renderer.pathFormatter;
            this.explainCommand = renderer.explainCommand;
            this.footer = renderer.footer;
            this.anonymizeLineNumbers = renderer.anonymizeLineNumbers;
            this.argumentWidthLimit = renderer.argumentWidthLimit;
            this.localizer = renderer.localizer;
            this.locale = renderer.locale;
        }

        /**
         * Selects the overall human-readable layout.
         *
         * @param value replacement layout
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder layout(@NotNull final HumanLayout value) {
            this.layout = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects ASCII or Unicode renderer-owned glyphs.
         *
         * @param value replacement glyph repertoire
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder glyphs(@NotNull final GlyphSet value) {
            this.glyphs = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects colour enablement policy.
         *
         * @param value replacement colour policy
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder color(@NotNull final ColorMode value) {
            this.color = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects the semantic SGR palette.
         *
         * @param value replacement palette
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder palette(@NotNull final Palette value) {
            this.palette = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects tab-stop width for source and diff preparation.
         *
         * @param value width in {@code [1, 16]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [1, 16]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder tabWidth(@Range(from = 1, to = 16) final int value) {
            this.tabWidth = requireRange("tabWidth", value, 1, 16);
            return this;
        }

        /**
         * Selects the intended maximum display width of snippet and diff rows.
         *
         * @param value width in {@code [40, 1000]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [40, 1000]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder maxWidth(@Range(from = 40, to = 1000) final int value) {
            this.maxWidth = requireRange("maxWidth", value, 40, 1000);
            return this;
        }

        /**
         * Selects context lines shown on both sides of directly selected lines.
         *
         * @param value count in {@code [0, 16]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [0, 16]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder contextLines(@Range(from = 0, to = 16) final int value) {
            this.contextLines = requireRange("contextLines", value, 0, 16);
            return this;
        }

        /**
         * Selects the number of physical source lines retained in one section.
         *
         * @param value count in {@code [4, 1000]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [4, 1000]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder snippetLineLimit(@Range(from = 4, to = 1000) final int value) {
            this.snippetLineLimit = requireRange("snippetLineLimit", value, 4, 1000);
            return this;
        }

        /**
         * Selects the source-column unit used by location headers.
         *
         * @param value replacement column unit
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder headerColumnUnit(@NotNull final ColumnUnit value) {
            this.headerColumnUnit = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects presumed line-remap locations or always-physical locations.
         *
         * @param enabled {@code true} to apply registered line remaps
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder presumedLocations(final boolean enabled) {
            this.presumedLocations = enabled;
            return this;
        }

        /**
         * Selects separate source sections for retained expansion frames.
         *
         * @param enabled {@code true} to render expansion backtrace sections
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder macroBacktrace(final boolean enabled) {
            this.macroBacktrace = enabled;
            return this;
        }

        /**
         * Selects retained provenance frames; zero disables elision.
         *
         * @param value limit in {@code [0, 1000]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [0, 1000]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder backtraceLimit(@Range(from = 0, to = 1000) final int value) {
            this.backtraceLimit = requireRange("backtraceLimit", value, 0, 1000);
            return this;
        }

        /**
         * Selects retained trace frames; zero disables elision.
         *
         * @param value limit in {@code [0, 1000]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [0, 1000]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder traceLimit(@Range(from = 0, to = 1000) final int value) {
            this.traceLimit = requireRange("traceLimit", value, 0, 1000);
            return this;
        }

        /**
         * Selects whether model note and help children are rendered.
         *
         * @param enabled {@code true} to render model children
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder includeNotes(final boolean enabled) {
            this.includeNotes = enabled;
            return this;
        }

        /**
         * Selects repeated include-chain collapse within one list render.
         *
         * @param enabled {@code true} to omit an include block equal to the preceding diagnostic's block
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder collapseRepeatedIncludeChains(final boolean enabled) {
            this.collapseRepeatedIncludeChains = enabled;
            return this;
        }

        /**
         * Selects portable OSC 8 hyperlinks for documented code ids.
         *
         * @param enabled {@code true} to emit eligible links
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder hyperlinks(final boolean enabled) {
            this.hyperlinks = enabled;
            return this;
        }

        /**
         * Selects source-unit path presentation.
         *
         * @param value replacement path formatter
         * @return this builder
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder pathFormatter(@NotNull final PathFormatter value) {
            this.pathFormatter = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects an explain-command prefix or disables explanation hints.
         *
         * @param value non-empty command prefix, or {@code null} to disable hints
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is empty
         */
        @NotNull
        @Contract("_ -> this")
        public Builder explainCommand(@Nullable final String value) {
            if (value != null && value.isEmpty()) {
                throw new IllegalArgumentException("explainCommand must not be empty");
            }
            this.explainCommand = value;
            return this;
        }

        /**
         * Selects aggregate footer output.
         *
         * @param enabled {@code true} to enable list and streaming footers
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder footer(final boolean enabled) {
            this.footer = enabled;
            return this;
        }

        /**
         * Selects anonymized snippet and suggestion-diff line numbers.
         *
         * @param enabled {@code true} to render every gutter number as {@code LL}
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder anonymizeLineNumbers(final boolean enabled) {
            this.anonymizeLineNumbers = enabled;
            return this;
        }

        /**
         * Selects the display-width cap for one structured headline argument.
         *
         * @param value limit in {@code [16, 4096]}
         * @return this builder
         * @throws IllegalArgumentException if {@code value} is outside {@code [16, 4096]}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder argumentWidthLimit(@Range(from = 16, to = 4096) final int value) {
            this.argumentWidthLimit = requireRange("argumentWidthLimit", value, 16, 4096);
            return this;
        }

        /**
         * Selects an experimental localized-pattern provider and its locale as one option pair.
         *
         * @param value synchronous localized-pattern provider
         * @param selectedLocale locale supplied to the provider
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @ApiStatus.Experimental
        @NotNull
        @Contract("_, _ -> this")
        public Builder localizer(@NotNull final MessageLocalizer value,
                                 @NotNull final Locale selectedLocale) {
            this.localizer = Objects.requireNonNull(value, "value");
            this.locale = Objects.requireNonNull(selectedLocale, "selectedLocale");
            return this;
        }

        /**
         * Copies the current options into a new immutable renderer.
         *
         * @return a new renderer independent from later builder changes
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public HumanRenderer build() {
            return new HumanRenderer(this);
        }

        /**
         * Validates one inclusive numeric option range.
         *
         * @param name option name used in the failure message
         * @param value candidate value
         * @param minimum inclusive lower bound
         * @param maximum inclusive upper bound
         * @return the validated value
         * @throws IllegalArgumentException if {@code value} is outside the range
         */
        private static int requireRange(@NotNull final String name, final int value,
                                        final int minimum, final int maximum) {
            if (value < minimum || value > maximum) {
                throw new IllegalArgumentException(name + " must be in [" + minimum + ", " + maximum + "]: "
                        + value);
            }
            return value;
        }
    }

    /**
     * Streams headline pieces while preserving semantic styles and literal-only line continuation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HeaderStyler implements MessageStyler {

        /**
         * Destination writer.
         */
        @NotNull
        private final AnsiWriter writer;

        /**
         * Glyph semantics used by sanitization and elision.
         */
        @NotNull
        private final GlyphSet glyphs;

        /**
         * Display-column cap for one argument.
         */
        private final int argumentLimit;

        /**
         * Continuation indentation in ASCII spaces.
         */
        private final int indentation;

        /**
         * Delayed literal line breaks dropped when no later content appears.
         */
        private int pendingBreaks;

        /**
         * Creates one headline callback.
         *
         * @param writer destination writer
         * @param glyphs selected glyph repertoire
         * @param argumentLimit display-column cap per argument
         * @param indentation continuation indentation
         */
        private HeaderStyler(@NotNull final AnsiWriter writer, @NotNull final GlyphSet glyphs,
                             final int argumentLimit, final int indentation) {
            this.writer = writer;
            this.glyphs = glyphs;
            this.argumentLimit = argumentLimit;
            this.indentation = indentation;
        }

        /**
         * Splits literal CR/LF sequences into delayed continuation lines before sanitizing each piece.
         *
         * @param text literal message segment
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            Objects.requireNonNull(text, "text");
            int start = 0;
            for (int index = 0; index < text.length(); index++) {
                final char character = text.charAt(index);
                if (character != '\r' && character != '\n') {
                    continue;
                }
                this.appendLiteral(text.subSequence(start, index).toString());
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                this.pendingBreaks++;
                start = index + 1;
            }
            this.appendLiteral(text.subSequence(start, text.length()).toString());
        }

        /**
         * Sanitizes, bounds and styles one typed argument without treating its terminators as continuations.
         *
         * @param argument immutable structured argument
         * @throws NullPointerException if {@code argument} is {@code null}
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            Objects.requireNonNull(argument, "argument");
            final String sanitized = TextSanitizer.sanitizeMessage(argument.value(), this.glyphs);
            final String shown = TextSanitizer.middleElide(sanitized, this.argumentLimit, this.glyphs);
            if (shown.isEmpty()) {
                return;
            }
            this.flushBreaks();
            this.writer.styled(argumentRole(argument.kind()), shown);
        }

        /**
         * Appends one non-empty sanitized literal after pending continuation rows.
         *
         * @param value unsanitized literal fragment without a line terminator
         */
        private void appendLiteral(@NotNull final String value) {
            final String sanitized = TextSanitizer.sanitizeMessage(value, this.glyphs);
            if (sanitized.isEmpty()) {
                return;
            }
            this.flushBreaks();
            this.writer.styled(StyleRole.HEADER_MESSAGE, sanitized);
        }

        /**
         * Flushes delayed continuation rows before later non-empty content.
         */
        private void flushBreaks() {
            while (this.pendingBreaks > 0) {
                this.writer.newLine();
                this.writer.repeat(' ', this.indentation);
                this.pendingBreaks--;
            }
        }

        /**
         * Maps one argument kind to its semantic palette role.
         *
         * @param kind structured argument kind
         * @return corresponding style role
         */
        @NotNull
        private static StyleRole argumentRole(@NotNull final ArgKind kind) {
            return switch (kind) {
                case TEXT -> StyleRole.HEADER_MESSAGE;
                case CODE -> StyleRole.CODE;
                case SYMBOL -> StyleRole.SYMBOL;
                case TYPE -> StyleRole.TYPE;
                case KEYWORD -> StyleRole.KEYWORD;
                case PATH -> StyleRole.PATH;
                case NUMBER -> StyleRole.NUMBER;
            };
        }
    }

    /**
     * Collects prose headline segments so capitalization and termination can be decided after streaming.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ProseStyler implements MessageStyler {

        /**
         * Semantic role for every collected entry.
         */
        @NotNull
        private final List<StyleRole> roles = new ArrayList<>();

        /**
         * Sanitized text for every collected entry.
         */
        @NotNull
        private final List<String> texts = new ArrayList<>();

        /**
         * Whether each collected text entry came from a literal callback.
         */
        @NotNull
        private final List<Boolean> literals = new ArrayList<>();

        /**
         * Whether each collected entry represents a literal line terminator.
         */
        @NotNull
        private final List<Boolean> breaks = new ArrayList<>();

        /**
         * Glyph semantics used by sanitization and elision.
         */
        @NotNull
        private final GlyphSet glyphs;

        /**
         * Display-column cap for one argument.
         */
        private final int argumentLimit;

        /**
         * Creates one collecting prose callback.
         *
         * @param glyphs selected glyph repertoire
         * @param argumentLimit display-column cap per argument
         */
        private ProseStyler(@NotNull final GlyphSet glyphs, final int argumentLimit) {
            this.glyphs = glyphs;
            this.argumentLimit = argumentLimit;
        }

        /**
         * Splits literal terminators before sanitizing non-empty pieces.
         *
         * @param text literal message segment
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            Objects.requireNonNull(text, "text");
            int start = 0;
            for (int index = 0; index < text.length(); index++) {
                final char character = text.charAt(index);
                if (character != '\r' && character != '\n') {
                    continue;
                }
                this.appendLiteral(text.subSequence(start, index).toString());
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                this.addBreak();
                start = index + 1;
            }
            this.appendLiteral(text.subSequence(start, text.length()).toString());
        }

        /**
         * Sanitizes and bounds one structured argument without changing its initial character.
         *
         * @param argument immutable structured argument
         * @throws NullPointerException if {@code argument} is {@code null}
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            Objects.requireNonNull(argument, "argument");
            final String sanitized = TextSanitizer.sanitizeMessage(argument.value(), this.glyphs);
            final String shown = TextSanitizer.middleElide(sanitized, this.argumentLimit, this.glyphs);
            if (!shown.isEmpty()) {
                this.add(HeaderStyler.argumentRole(argument.kind()), shown, false, false);
            }
        }

        /**
         * Finalizes sentence casing, suppresses leading empty continuation rows and writes every retained entry.
         *
         * <p>Interior literal line breaks, including empty continuation rows, remain message content. Only the prose
         * block assembler inserts separator blank lines between independent blocks.
         *
         * @param writer destination block writer
         * @return {@code true} when at least one text segment was written
         */
        private boolean writeTo(@NotNull final AnsiWriter writer) {
            this.dropTrailingBreaks();
            this.stripLineTrailingSpaces();
            this.dropLeadingEmptyEntries();
            while (!this.texts.isEmpty()) {
                final int last = this.texts.size() - 1;
                final String stripped = trimTrailing(this.texts.get(last));
                if (!stripped.isEmpty()) {
                    this.texts.set(last, stripped);
                    break;
                }
                this.remove(last);
                this.dropTrailingBreaks();
            }
            int firstText = -1;
            for (int index = 0; index < this.texts.size(); index++) {
                if (!this.breaks.get(index)) {
                    firstText = index;
                    break;
                }
            }
            if (firstText < 0) {
                return false;
            }
            if (this.literals.get(firstText)) {
                this.texts.set(firstText, ProseText.capitalize(this.texts.get(firstText)));
            }
            int lastText = this.texts.size() - 1;
            while (this.breaks.get(lastText)) {
                lastText--;
            }
            if (!ProseText.terminated(this.texts.get(lastText))) {
                this.add(StyleRole.HEADER_MESSAGE, ".", false, false);
            }
            for (int index = 0; index < this.texts.size(); index++) {
                if (this.breaks.get(index)) {
                    writer.newLine();
                } else {
                    writer.styled(this.roles.get(index), this.texts.get(index));
                }
            }
            writer.newLine();
            return true;
        }

        /**
         * Sanitizes and records one non-empty literal fragment.
         *
         * @param value unsanitized fragment without a line terminator
         */
        private void appendLiteral(@NotNull final String value) {
            final String sanitized = TextSanitizer.sanitizeMessage(value, this.glyphs);
            if (!sanitized.isEmpty()) {
                this.add(StyleRole.HEADER_MESSAGE, sanitized, true, false);
            }
        }

        /**
         * Records one literal line terminator.
         */
        private void addBreak() {
            this.add(StyleRole.HEADER_MESSAGE, "", false, true);
        }

        /**
         * Records one aligned segment entry.
         *
         * @param role semantic style role
         * @param text sanitized text, possibly empty for a break
         * @param literal whether the entry came from literal text
         * @param lineBreak whether the entry is a line terminator
         */
        private void add(@NotNull final StyleRole role, @NotNull final String text,
                         final boolean literal, final boolean lineBreak) {
            this.roles.add(role);
            this.texts.add(text);
            this.literals.add(literal);
            this.breaks.add(lineBreak);
        }

        /**
         * Removes spaces immediately before every retained literal line terminator in one forward pass.
         */
        private void stripLineTrailingSpaces() {
            int previousText = -1;
            for (int index = 0; index < this.breaks.size(); index++) {
                if (this.breaks.get(index)) {
                    if (previousText >= 0) {
                        this.texts.set(previousText, trimTrailing(this.texts.get(previousText)));
                        previousText = -1;
                    }
                } else {
                    previousText = index;
                }
            }
        }

        /**
         * Drops leading continuation rows and line fragments emptied when their trailing spaces were removed.
         */
        private void dropLeadingEmptyEntries() {
            int first = 0;
            while (first < this.texts.size() && (this.breaks.get(first) || this.texts.get(first).isEmpty())) {
                first++;
            }
            if (first == 0) {
                return;
            }
            this.roles.subList(0, first).clear();
            this.texts.subList(0, first).clear();
            this.literals.subList(0, first).clear();
            this.breaks.subList(0, first).clear();
        }

        /**
         * Drops delayed literal terminators that have no following content.
         */
        private void dropTrailingBreaks() {
            while (!this.breaks.isEmpty() && this.breaks.getLast()) {
                this.remove(this.breaks.size() - 1);
            }
        }

        /**
         * Removes one aligned entry from every segment column.
         *
         * @param index entry index to remove
         */
        private void remove(final int index) {
            this.roles.remove(index);
            this.texts.remove(index);
            this.literals.remove(index);
            this.breaks.remove(index);
        }
    }

    /**
     * Reconstructs localized or English structured messages with plain-renderer quoting rules.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PlainMessageStyler implements MessageStyler {

        /**
         * Accumulated unsanitized one-message text.
         */
        @NotNull
        private final StringBuilder result = new StringBuilder();

        /**
         * Appends one literal segment verbatim.
         *
         * @param text literal message segment
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            this.result.append(Objects.requireNonNull(text, "text"));
        }

        /**
         * Appends one argument, quoting code-like kinds with backticks.
         *
         * @param argument immutable structured argument
         * @throws NullPointerException if {@code argument} is {@code null}
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            Objects.requireNonNull(argument, "argument");
            final boolean quoted = argument.kind() == ArgKind.CODE || argument.kind() == ArgKind.SYMBOL
                    || argument.kind() == ArgKind.TYPE || argument.kind() == ArgKind.KEYWORD;
            if (quoted) {
                this.result.append('`');
            }
            this.result.append(argument.value());
            if (quoted) {
                this.result.append('`');
            }
        }

        /**
         * Returns accumulated unsanitized text.
         *
         * @return immutable string copy
         */
        @NotNull
        private String text() {
            return this.result.toString();
        }
    }

    /**
     * Holds mutable state scoped to one successful diagnostic buffer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RenderContext {

        /**
         * Destination writer.
         */
        @NotNull
        private AnsiWriter writer;

        /**
         * Owning source map.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Current diagnostic severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Fixed gutter width for the diagnostic.
         */
        private final int gutterWidth;

        /**
         * Diagnostic-scoped localized-pattern adapter, or {@code null}.
         */
        @Nullable
        private final MessageLocalizer localizer;

        /**
         * Semantic palette copied for fresh prose blocks.
         */
        @NotNull
        private final Palette palette;

        /**
         * Resolved colour state copied for fresh prose blocks.
         */
        private final boolean colorEnabled;

        /**
         * Hyperlink state copied for fresh prose blocks.
         */
        private final boolean hyperlinks;

        /**
         * Current prose block buffer, or {@code null} outside a block.
         */
        @Nullable
        private StringBuilder blockBuffer;

        /**
         * Whether any source row has been written.
         */
        private boolean snippetPrinted;

        /**
         * Creates one per-diagnostic context.
         *
         * @param writer destination writer
         * @param sources owning source map
         * @param severity current diagnostic severity
         * @param gutterWidth fixed gutter width
         * @param localizer diagnostic-scoped localizer, or {@code null}
         * @param palette semantic palette
         * @param colorEnabled resolved colour state
         * @param hyperlinks whether OSC 8 links are enabled
         */
        private RenderContext(@NotNull final AnsiWriter writer, @NotNull final SourceMap sources,
                              @NotNull final Severity severity, final int gutterWidth,
                              @Nullable final MessageLocalizer localizer, @NotNull final Palette palette,
                              final boolean colorEnabled, final boolean hyperlinks) {
            this.writer = writer;
            this.sources = sources;
            this.severity = severity;
            this.gutterWidth = gutterWidth;
            this.localizer = localizer;
            this.palette = palette;
            this.colorEnabled = colorEnabled;
            this.hyperlinks = hyperlinks;
        }

        /**
         * Returns the destination writer.
         *
         * @return per-diagnostic ANSI writer
         */
        @NotNull
        private AnsiWriter writer() {
            return this.writer;
        }

        /**
         * Returns the owning source map.
         *
         * @return source map supplied to rendering
         */
        @NotNull
        private SourceMap sources() {
            return this.sources;
        }

        /**
         * Returns current diagnostic severity.
         *
         * @return immutable severity
         */
        @NotNull
        private Severity severity() {
            return this.severity;
        }

        /**
         * Returns the fixed gutter width.
         *
         * @return decimal field width
         */
        private int gutterWidth() {
            return this.gutterWidth;
        }

        /**
         * Returns the diagnostic-scoped localizer.
         *
         * @return bound adapter, or {@code null} when localization is disabled
         */
        @Nullable
        private MessageLocalizer localizer() {
            return this.localizer;
        }

        /**
         * Starts a fresh prose block with identical terminal settings.
         */
        private void beginBlock() {
            final StringBuilder buffer = new StringBuilder();
            this.blockBuffer = buffer;
            this.writer = new AnsiWriter(buffer, this.palette, this.colorEnabled, this.hyperlinks);
        }

        /**
         * Finishes the current prose block without restoring an earlier writer.
         *
         * @return complete block text, possibly empty
         * @throws IllegalStateException if no block is active
         */
        @NotNull
        private String endBlock() {
            if (this.blockBuffer == null) {
                throw new IllegalStateException("no prose block is active");
            }
            final String result = this.blockBuffer.toString();
            this.blockBuffer = null;
            return result;
        }

        /**
         * Marks that at least one snippet source row was written.
         */
        private void markSnippetPrinted() {
            this.snippetPrinted = true;
        }

        /**
         * Reports whether a snippet source row was written.
         *
         * @return current snippet-output flag
         */
        private boolean snippetPrinted() {
            return this.snippetPrinted;
        }
    }

    /**
     * Holds mutable state scoped to exactly one list render.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RenderState {

        /**
         * Previous diagnostic's complete include-block key.
         */
        @NotNull
        private String previousIncludeBlock = "";

        /**
         * Returns the previous include-block key.
         *
         * @return deterministic key, possibly empty
         */
        @NotNull
        private String previousIncludeBlock() {
            return this.previousIncludeBlock;
        }

        /**
         * Replaces the previous include-block key.
         *
         * @param value new deterministic key
         * @throws NullPointerException if {@code value} is {@code null}
         */
        private void previousIncludeBlock(@NotNull final String value) {
            this.previousIncludeBlock = Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Carries visible provenance output and repeated-include comparison state.
     *
     * @param includeLines visible include-chain lines in render order
     * @param includeKey stable include-chain comparison key
     * @param repeated whether the include-chain block is suppressed
     * @param expansion whether expansion provenance emits a child
     * @param generated whether synthetic provenance emits a child
     * @param truncated whether truncation provenance emits a child
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProvenanceChildren(@NotNull List<String> includeLines, @NotNull String includeKey,
                                      boolean repeated, boolean expansion, boolean generated, boolean truncated) {

        /**
         * Shared empty child summary.
         */
        @NotNull
        private static final ProvenanceChildren NONE = new ProvenanceChildren(List.of(), "", false,
                false, false, false);

        /**
         * Reports whether any provenance material will be emitted.
         *
         * @return {@code true} when this diagnostic has a visible provenance child
         */
        private boolean visible() {
            return this.expansion || (!this.repeated && !this.includeLines.isEmpty())
                    || this.generated || this.truncated;
        }
    }

    /**
     * Carries all immutable preparation results for one diagnostic.
     *
     * @param sections source sections in output order
     * @param droppedMessages label messages whose display source is absent
     * @param gutterWidth fixed line-number field width
     * @param anchorLocationSpan original anchor span, or {@code null}
     * @param anchorResolved resolved anchor, or {@code null}
     * @param inlineSuggestionIndex suggestion already embedded in the anchor, or {@code -1}
     * @param expansionFoldIndex section index before which an expansion fold row is written, or {@code -1}
     * @param expansionsSkipped number of expansion frames represented by the fold row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PreparedDiagnostic(@NotNull List<Section> sections,
                                      @NotNull List<String> droppedMessages,
                                      int gutterWidth,
                                      @Nullable Span anchorLocationSpan,
                                      @Nullable ResolvedSpan anchorResolved,
                                      int inlineSuggestionIndex,
                                      int expansionFoldIndex,
                                      int expansionsSkipped) {
    }

    /**
     * Identifies an omitted middle run in expansion-section output.
     *
     * @param sectionIndex section index before which the fold row is written
     * @param skipped number of omitted expansion frames
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpansionFold(int sectionIndex, int skipped) {

        /**
         * Shared marker for an expansion chain without elision.
         */
        @NotNull
        private static final ExpansionFold NONE = new ExpansionFold(-1, 0);
    }

    /**
     * Describes one source-unit snippet section.
     *
     * @param unit live display unit
     * @param labels labels shown in the section
     * @param locationSpan span used by the section arrow
     * @param endpointsOnly whether a lane-overflow section prints only endpoint lines
     * @param alwaysSecondary whether the section always uses the secondary location arrow
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Section(@NotNull SourceUnit unit, @NotNull List<LabelInfo> labels,
                           @NotNull Span locationSpan, boolean endpointsOnly, boolean alwaysSecondary) {
    }

    /**
     * Carries one resolved and validated display label.
     *
     * @param label original or renderer-synthesized label
     * @param resolved complete provenance result
     * @param display valid display span
     * @param unit live display unit
     * @param startLine zero-based physical start line
     * @param endLine zero-based physical end line
     * @param index stable original tie-break index
     * @param message safe one-line label text, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LabelInfo(@NotNull Label label, @NotNull ResolvedSpan resolved,
                             @NotNull Span display, @NotNull SourceUnit unit,
                             int startLine, int endLine, int index, @Nullable String message) {

        /**
         * Reports whether the display span crosses a physical line boundary.
         *
         * @return {@code true} when start and end lines differ
         */
        private boolean multiLine() {
            return this.startLine != this.endLine;
        }
    }

    /**
     * Carries selected physical lines and their folded-overflow count.
     *
     * @param lines sorted zero-based physical lines
     * @param dropped number of selected lines omitted by the configured cap
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SelectedLines(@NotNull List<Integer> lines, int dropped) {
    }

    /**
     * Carries one half-open prepared display-column range.
     *
     * @param start inclusive display column
     * @param end exclusive display column
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Columns(int start, int end) {
    }

    /**
     * Carries an optional printable location and its valid display span.
     *
     * @param text printable location text, or {@code null}
     * @param display valid display span, or {@code null}
     * @param path printable path or degraded location text, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Location(@Nullable String text, @Nullable Span display, @Nullable String path) {

        /**
         * Shared value for a location that cannot be displayed.
         */
        @NotNull
        private static final Location NONE = new Location(null, null, null);
    }

    /**
     * Carries one eligible compact suggestion replacement.
     *
     * @param text complete anchor-label help suffix
     * @param suggestionIndex original diagnostic suggestion index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InlineHelp(@NotNull String text, int suggestionIndex) {
    }

    /**
     * Carries one suggestion unit's old and edited line lists.
     *
     * @param firstLine zero-based first physical line
     * @param oldLines original source lines
     * @param newLines edited source lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DiffBlock(int firstLine, @NotNull List<String> oldLines,
                             @NotNull List<String> newLines) {
    }
}
