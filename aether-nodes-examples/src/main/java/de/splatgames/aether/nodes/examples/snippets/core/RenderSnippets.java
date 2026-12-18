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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.diagnostic.render.Elision;
import de.splatgames.aether.nodes.diagnostic.render.HumanLayout;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.Palette;
import de.splatgames.aether.nodes.diagnostic.render.PathFormatter;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.diagnostic.render.ResolvedSpan;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.diagnostic.render.StyleRole;
import de.splatgames.aether.nodes.diagnostic.render.TextWidth;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.file.Path;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete diagnostic-rendering examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RenderSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private RenderSnippets() {
    }

    /**
     * Renders one source-anchored error in the standard compact form.
     *
     * @return {@code config.mc:1:8: error: invalid port} followed by LF
     */
    @NotNull
    public static String shortRender() {
        // @formatter:off
        // @start region="shortRender"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
        return ShortRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders one source-annotated error with the deterministic human profile.
     *
     * @return complete annotated error and one-error footer
     */
    @NotNull
    public static String humanRender() {
        // @formatter:off
        // @start region="humanRender"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");
        return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders one source-annotated error within documentation-page width.
     *
     * <p>Shows the same human rendering as {@link #humanRender()} with the diagnostic arguments on separate lines.
     *
     * @return complete annotated error and one-error footer
     */
    @NotNull
    public static String humanRenderError() {
        // @formatter:off
        // @start region="humanRenderError"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(
                unit.span(4, 5), "expected an expression, found `*`");
        return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders one source-anchored error with the prose human layout.
     *
     * @return complete prose error and one-error footer
     */
    @NotNull
    public static String proseRender() {
        // @formatter:off
        // @start region="proseRender"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(4, 5), "expected an expression, found `*`");
        return HumanRenderer.forTesting().toBuilder().layout(HumanLayout.PROSE).build()
                .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders one prose error within documentation-page width.
     *
     * <p>Shows the same prose rendering as {@link #proseRender()} with the diagnostic arguments on separate lines.
     *
     * @return complete prose error and one-error footer
     */
    @NotNull
    public static String proseRenderError() {
        // @formatter:off
        // @start region="proseRenderError"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.error(
                unit.span(4, 5), "expected an expression, found `*`");
        return HumanRenderer.forTesting().toBuilder().layout(HumanLayout.PROSE).build()
                .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders a labelled source error with a help child.
     *
     * @return complete annotated error, help child and footer
     */
    @NotNull
    public static String humanRenderLabelled() {
        // @formatter:off
        // @start region="humanRenderLabelled"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an expression"))
                .primary(unit.span(4, 5), "expected an expression")
                .help("insert a value before the operator")
                .build();
        return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders a labelled source error within documentation-page width.
     *
     * <p>Shows the same labelled rendering as {@link #humanRenderLabelled()} with the builder arguments on separate
     * lines.
     *
     * @return complete annotated error, help child and footer
     */
    @NotNull
    public static String humanRenderHelp() {
        // @formatter:off
        // @start region="humanRenderHelp"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("input.calc", "1 + * 2\n"));
        final Diagnostic diagnostic = Diagnostic.builder(
                        Severity.ERROR, Message.text("expected an expression"))
                .primary(unit.span(4, 5), "expected an expression")
                .help("insert a value before the operator")
                .build();
        return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders a source-anchored error with its machine-applicable replacement.
     *
     * @return complete annotated error, suggested edit and one-error footer
     */
    @NotNull
    public static String renderSuggestion() {
        // @formatter:off
        // @start region="renderSuggestion"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
        final Suggestion suggestion = Suggestion.of(Message.text("replace with an integer"),
                Applicability.MACHINE_APPLICABLE, List.of(TextEdit.replace(unit.span(7, 9), "80")));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port")
                .withSuggestions(List.of(suggestion));
        return HumanRenderer.forTesting().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Applies a custom error colour without styling other semantic roles.
     *
     * @return annotated output whose error labels use magenta SGR
     */
    @NotNull
    public static String humanPalette() {
        final SourceMap sources = SourceMap.create();
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("invalid input")).build();
        // @formatter:off
        // @start region="humanPalette"
        final Palette palette = role -> role == StyleRole.ERROR ? "1;35" : "";
        return HumanRenderer.builder().color(ColorMode.ALWAYS).palette(palette).build()
                .renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Renders one source-anchored error in the stable semantic form.
     *
     * @return {@code config.mc:1:8-1:10: error - "invalid port"} followed by LF
     */
    @NotNull
    public static String rawRender() {
        // @formatter:off
        // @start region="rawRender"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
        return RawRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
        // @end
        // @formatter:on
    }

    /**
     * Resolves copied macro argument text back to the editable invocation.
     *
     * @return {@code #0:2..7 EXPANDED}
     */
    @NotNull
    public static String resolveProvenance() {
        // @formatter:off
        // @start region="resolveProvenance"
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("macro.mc", "F(value)"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 7), SegmentRole.ARGUMENT)
                .finish();
        final ResolvedSpan resolved = Provenance.resolve(expanded.span(), sources);
        return resolved.display() + " " + resolved.frames().getFirst().kind();
        // @end
        // @formatter:on
    }

    /**
     * Measures mixed ASCII and East Asian text in terminal display columns.
     *
     * @return {@code 10}
     */
    @NotNull
    public static String measureWidth() {
        // @formatter:off
        // @start region="measureWidth"
        final String text = "key = 中文";
        final int columns = TextWidth.displayWidth(text, 0, text.length(), 4);
        return Integer.toString(columns);
        // @end
        // @formatter:on
    }

    /**
     * Retains the beginning and end of a ten-frame sequence.
     *
     * @return {@code [1, 2, 3] | 4 | [8, 9, 10]}
     */
    @NotNull
    public static String elideFrames() {
        // @formatter:off
        // @start region="elideFrames"
        final Elision<Integer> shown = Elision.of(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), 6);
        return shown.head() + " | " + shown.skipped() + " | " + shown.tail();
        // @end
        // @formatter:on
    }

    /**
     * Formats a file resource relative to a stable project root.
     *
     * @return {@code src/app.cfg}
     */
    @NotNull
    public static String relativePaths() {
        // @formatter:off
        // @start region="relativePaths"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("app.cfg", ""),
                ResourceId.file(Path.of("/project/src/app.cfg")));
        final PathFormatter formatter = PathFormatter.relativeTo(Path.of("/project"));
        return formatter.format(unit);
        // @end
        // @formatter:on
    }
}
