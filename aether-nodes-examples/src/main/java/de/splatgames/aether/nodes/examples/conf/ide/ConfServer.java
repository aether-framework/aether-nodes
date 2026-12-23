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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.examples.conf.ConfCheck;
import de.splatgames.aether.nodes.examples.conf.ConfFormatter;
import de.splatgames.aether.nodes.examples.conf.ConfKind;
import de.splatgames.aether.nodes.examples.conf.ConfLanguage;
import de.splatgames.aether.nodes.examples.conf.ConfViews;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.LspLauncher;
import de.splatgames.aether.nodes.preprocess.IncludeEdge;
import de.splatgames.aether.nodes.preprocess.IncludeEdgeKind;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.source.ExpansionFrame;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Runs the Language Server Protocol service for the configuration example.
 *
 * <p>The server offers push diagnostics, semantic highlighting, document symbols, folding, selection ranges, document
 * links, hover, go-to-definition, whole-document or range formatting, completion, quick fixes, rename of macros and
 * inlay hints. Structure features inspect the physical syntax tree so directive lines and comments remain visible.
 * Diagnostics and value-oriented features preprocess the file and inspect the expanded language input, so includes and
 * macro substitutions retain their meaning and provenance.
 *
 * <h2>Running the server</h2>
 * The shaded examples artifact starts the server with
 * {@code java -jar aether-nodes-examples-conf-server.jar --stdio}. Editor templates invoke the same
 * {@link #main(String[])} entry point. Standard output belongs exclusively to Content-Length-framed JSON-RPC
 * traffic; diagnostics and launcher errors use standard error.
 *
 * <h2>Provider model</h2>
 * Hover and document-link requests run the preprocessor for the requesting snapshot. Go-to-definition then inspects the
 * expansion frames recorded in the host lineage through {@link ExpansionNavigator}. The operations share no mutable
 * state and honor the request's cancellation and framework budgets.
 *
 * <h2>Thread safety</h2>
 * The class is stateless. Each factory call returns a fresh immutable feature set or mutable server builder, and all
 * registered providers are safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LanguageServer
 * @see LanguageFeatures
 */
public final class ConfServer {

    /**
     * Stable language identifier used by documents and language-owned diagnostics.
     */
    private static final String LANGUAGE_ID = "conf";

    /**
     * Name advertised in the initialize response.
     */
    private static final String SERVER_NAME = "conf-ls";

    /**
     * Version advertised in the initialize response.
     */
    private static final String SERVER_VERSION = "0.1.0";

    /**
     * Prevents construction of the stateless server entry point.
     */
    private ConfServer() {
    }

    // @formatter:off
    // @start region="confServerFeatures"
    /**
     * Creates the complete IDE feature set for the configuration language.
     *
     * <p>The syntax provider parses the physical file with a private diagnostic collector because that tree serves
     * structure and formatting. The language check parses the preprocessed expansion and owns published diagnostics; a
     * macro in a physical name position is therefore not reported as an error when expansion makes it valid.
     *
     * @return a new immutable feature set with stateless providers
     */
    @NotNull
    public static LanguageFeatures features() {
        return LanguageFeatures.builder(LANGUAGE_ID)
                .fileExtensions("conf")
                .syntax((text, sources, unit, diagnostics, cancellation) -> new ParsedFile(
                        text, ConfLanguage.LANGUAGE.parse(unit, Diagnostics.create(), cancellation)))
                .diagnostics(ConfServer::diagnostics)
                .highlighting(TokenClassifier.builder()
                        .map(ConfKind.KINDS.kind(ConfKind.COMMENT), HighlightKind.COMMENT)
                        .map(ConfKind.KINDS.kind(ConfKind.KEY), HighlightKind.PROPERTY)
                        .map(ConfKind.KINDS.kind(ConfKind.VALUE_TEXT), HighlightKind.STRING)
                        .map(ConfKind.KINDS.kind(ConfKind.DIRECTIVE), HighlightKind.MACRO)
                        .build())
                .symbols(ConfServer::symbols)
                .folding(ConfServer::folding)
                .links(ConfServer::links)
                .hover(ConfServer::hover)
                .definition(ConfServer::definition)
                .formatting(ConfServer::format)
                .completion(ConfCompletion::complete, Set.of('{', '['))
                .quickFixes(ConfFixes::nameReplacement)
                .codeActions(ConfFixes::addMissingKeys, Set.of(CodeActionKind.QUICK_FIX))
                .rename(new ConfRename())
                .inlayHints(ConfInlayHints::values)
                .build();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerBuilder"
    /**
     * Starts a server builder with the configuration language and advertised identity.
     *
     * <p>Request deadlines, diagnostics debounce, include-error mirroring and all other settings retain the framework
     * defaults. A fresh builder is returned because each built server can run only once.
     *
     * @return a new server builder
     */
    @NotNull
    public static LanguageServer.Builder server() {
        return LanguageServer.builder(features()).serverInfo(SERVER_NAME, SERVER_VERSION);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerMain"
    /**
     * Launches one configuration language-server process.
     *
     * <p>With no arguments or with {@code --stdio}, the server uses standard input and protocol-only standard output.
     * {@code --socket=PORT} connects to an editor listening on the optional {@code --host=HOST};
     * {@code --clientProcessId=PID} watches an owning client. The process exits with status {@code 0} after orderly
     * shutdown and exit, {@code 1} after another session termination, or {@code 2} for invalid arguments.
     *
     * @param args launcher arguments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        System.exit(LspLauncher.launch(args, server().build()));
    }
    // @end
    // @formatter:on

    /**
     * Groups one physical section header with entries up to the next header.
     *
     * @param header the section header, including a malformed unnamed header
     * @param entries mutable entries accumulated only during one provider call
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Section(@NotNull ConfViews.Header header, @NotNull List<ConfViews.Entry> entries) {
    }

    /**
     * Groups physical file items into sections in source order.
     *
     * <p>Entries before the first header and directive items are omitted. Cancellation is polled once per physical
     * item. Each returned section and entry list belongs exclusively to the current provider call.
     *
     * @param context the active request context
     * @return immutable outer list of physical sections
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<Section> sections(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final List<Section> result = new ArrayList<>();
        final List<ConfViews.Item> items = ConfViews.ConfFile.TYPE.require(context.syntax().tree().root()).items();
        for (final ConfViews.Item item : items) {
            context.cancellation().checkCancelled();
            switch (item) {
                case ConfViews.Header header -> result.add(new Section(header, new ArrayList<>()));
                case ConfViews.Entry entry -> {
                    if (!result.isEmpty()) {
                        result.getLast().entries().add(entry);
                    }
                }
                case ConfViews.Directive _ -> {
                    // Directives remain visible in the tree but do not belong to a physical section.
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Finds the physical section that contains a place.
     *
     * @param context the active request context
     * @param offset the UTF-16 offset to look up
     * @return the last section whose header starts in front of the offset, or {@code null} above the first header
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Section sectionAt(@NotNull final FeatureContext context, final int offset) {
        Section result = null;
        for (final Section section : sections(context)) {
            final TextRange header = rangeOf(section.header().syntax());
            if (header != null && header.start() < offset) {
                result = section;
            }
        }
        return result;
    }

    /**
     * Returns the semantic token extent of one parser-built node.
     *
     * <p>Leading and trailing trivia are excluded. Token-less recovery nodes have no usable range.
     *
     * @param node the syntax node to inspect
     * @return the first-to-last token range, or {@code null} for a token-less node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    @Nullable
    private static TextRange rangeOf(@NotNull final SyntaxNode node) {
        Objects.requireNonNull(node, "node");
        final SyntaxToken first = node.firstToken();
        final SyntaxToken last = node.lastToken();
        return first == null || last == null ? null : TextRange.of(first.range().start(), last.range().end());
    }

    /**
     * Creates the finite step, depth and size budget for one provider run.
     *
     * <p>The framework defaults intentionally have no wall-clock timeout. Request and revision cancellation provide the
     * time-sensitive bound without making memoized diagnostics depend on machine load.
     *
     * @param context the active request context
     * @return a new budget linked to request cancellation
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    static Budget budget(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        return Budget.create(BudgetLimits.defaults(), context.cancellation());
    }

    /**
     * Preprocesses one file and records expansion units in the active source lineage.
     *
     * <p>Problems use a throwaway collector because diagnostics publication is owned by the diagnostics provider.
     *
     * @param context the active request context
     * @param root the source unit of the file, commonly the one of the context
     * @return the bounded preprocessing result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static TextPreprocessResult expand(@NotNull final FeatureContext context, @NotNull final SourceUnit root) {
        Objects.requireNonNull(context, "context");
        return ConfCheck.PREPROCESSOR.run(PreprocessRequest.of(root, Diagnostics.create())
                .withResolver(context.resolver())
                .withBudget(budget(context))
                .withCancellation(context.cancellation()));
    }

    /**
     * Parses the requested file after preprocessing.
     *
     * <p>The items of inactive branches are missing and those of included files are present. Use
     * {@link FeatureContext#locate} to find where an item is written.
     *
     * @param context the active request context
     * @return the headers, entries and directives in the order in which they take effect
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<ConfViews.Item> activeItems(@NotNull final FeatureContext context) {
        final SyntaxTree tree = ConfLanguage.LANGUAGE.parse(
                expand(context, context.unit()).output(), Diagnostics.create(), context.cancellation());
        return ConfViews.ConfFile.TYPE.require(tree.root()).items();
    }

    // @formatter:off
    // @start region="confServerDiagnostics"
    /**
     * Checks the current expansion and appends its mapped diagnostics.
     *
     * <p>The host-backed resolver reads unsaved buffers before disk resources and records include dependencies. The
     * host maps diagnostics from expanded and included units back to physical file ranges.
     *
     * @param context the active tracked feature context
     * @param diagnostics the open query-owned collector
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void diagnostics(@NotNull final FeatureContext context,
                                    @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(diagnostics, "diagnostics");
        ConfCheck.check(context.unit(), context.resolver(), budget(context), diagnostics, context.cancellation());
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerSymbols"
    /**
     * Builds hierarchical section and key symbols from the physical syntax tree.
     *
     * <p>Headers without a physical name token, including malformed headers and macro-expanded names, and entries
     * without keys are omitted. Named sections and keyed entries retain source order; an entry value becomes optional
     * display detail.
     *
     * @param context the active request context
     * @return immutable top-level section symbols in source order
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<DocumentSymbol> symbols(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final List<DocumentSymbol> result = new ArrayList<>();
        for (final Section section : sections(context)) {
            context.cancellation().checkCancelled();
            final SyntaxToken name = section.header().name();
            final TextRange headerRange = rangeOf(section.header().syntax());
            if (name == null || headerRange == null) {
                continue;
            }
            int end = headerRange.end();
            final List<DocumentSymbol> children = new ArrayList<>();
            for (final ConfViews.Entry entry : section.entries()) {
                context.cancellation().checkCancelled();
                final TextRange entryRange = rangeOf(entry.syntax());
                if (entryRange == null) {
                    continue;
                }
                end = entryRange.end();
                final SyntaxToken key = entry.key();
                if (key == null) {
                    continue;
                }
                final SyntaxToken value = entry.value();
                children.add(DocumentSymbol.builder(
                                key.text(), SymbolKind.KEY, entryRange, key.range())
                        .detail(value == null ? null : value.text())
                        .build());
            }
            result.add(DocumentSymbol.builder(
                            name.text(), SymbolKind.NAMESPACE,
                            TextRange.of(headerRange.start(), end), name.range())
                    .children(children)
                    .build());
        }
        return List.copyOf(result);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerFolding"
    /**
     * Builds one region fold per physical section that contains an entry.
     *
     * <p>The fold starts after the header's final token, leaving the header visible, and ends after the section's final
     * entry token. Named and unnamed headers are treated alike.
     *
     * @param context the active request context
     * @return immutable region folds in source order
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<FoldingRange> folding(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final List<FoldingRange> result = new ArrayList<>();
        for (final Section section : sections(context)) {
            context.cancellation().checkCancelled();
            if (section.entries().isEmpty()) {
                continue;
            }
            final TextRange headerRange = rangeOf(section.header().syntax());
            final TextRange lastEntryRange = rangeOf(section.entries().getLast().syntax());
            if (headerRange != null && lastEntryRange != null) {
                result.add(new FoldingRange(
                        headerRange.end(), lastEntryRange.end(), FoldingKind.REGION, null));
            }
        }
        return List.copyOf(result);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerLinks"
    /**
     * Builds links from successfully resolved include directives in the current physical file.
     *
     * <p>Failed and inactive includes produce no link. Include edges originating in a nested included file are omitted
     * from the requesting document.
     *
     * @param context the active request context
     * @return immutable include links in preprocessing order
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<DocumentLink> links(@NotNull final FeatureContext context) {
        Objects.requireNonNull(context, "context");
        final TextPreprocessResult expanded = expand(context, context.unit());
        final List<DocumentLink> result = new ArrayList<>();
        for (final IncludeEdge edge : expanded.report().includes()) {
            context.cancellation().checkCancelled();
            if (!edge.kind().equals(IncludeEdgeKind.FAILED)
                    && edge.target() != null && edge.directive().unit().equals(context.unit().id())) {
                result.add(new DocumentLink(
                        TextRange.of(edge.directive().start(), edge.directive().end()),
                        VfsPath.of(edge.target()), null, "open " + edge.request()));
            }
        }
        return List.copyOf(result);
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confServerHover"
    /**
     * Describes the active resolved value and override chain for a physical entry key.
     *
     * <p>The containing section is determined physically. An include that changes the expansion's section does not
     * alter that choice, and a key inside an inactive conditional branch describes the active definition of the same
     * path.
     *
     * @param context the active request context
     * @param offset the inclusive current-text UTF-16 caret offset
     * @return plain-text provenance for the key, or {@code null} without a physical section name, including a
     *         macro-expanded name
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static Hover hover(@NotNull final FeatureContext context, final int offset) {
        Objects.requireNonNull(context, "context");
        final SyntaxToken token = context.syntax().tree().root().tokenAtOffset(offset).preferRight();
        if (token == null || !token.kind().equals(ConfKind.KINDS.kind(ConfKind.KEY))) {
            return null;
        }
        final SyntaxNode parent = token.parent();
        if (parent == null || !parent.kind().equals(ConfKind.KINDS.kind(ConfKind.ENTRY))) {
            return null;
        }
        String sectionName = null;
        for (final Section section : sections(context)) {
            final SyntaxToken name = section.header().name();
            if (name == null) {
                continue;
            }
            for (final ConfViews.Entry entry : section.entries()) {
                context.cancellation().checkCancelled();
                if (entry.syntax().equals(parent)) {
                    sectionName = name.text();
                    break;
                }
            }
            if (sectionName != null) {
                break;
            }
        }
        if (sectionName == null) {
            return null;
        }
        final ResolvedConfig config = ConfCheck.check(
                context.unit(), context.resolver(), budget(context), Diagnostics.create(), context.cancellation());
        final ResolvedEntry resolved = config.find(ConfigPath.of(sectionName, token.text()));
        if (resolved == null) {
            return null;
        }
        final List<String> lines = resolved.provenance().describe(context.unit().map());
        if (lines.isEmpty()) {
            return null;
        }
        return new Hover(token.range(), Markup.plaintext(String.join("\n", lines)));
    }
    // @end
    // @formatter:on

    /**
     * Collects physical source units used by one preprocessing run.
     *
     * <p>Every macro frame names physical call and definition sites. The root and entered or cached include units
     * identify the current source revisions even when a frame produces no output segment.
     *
     * @param result the completed preprocessing result
     * @param root the root source unit of the request
     * @param cancellation cancellation for the active request
     * @return immutable ids of physical units read by the current run
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static Set<SourceId> currentDefinitionSources(@NotNull final TextPreprocessResult result,
            @NotNull final SourceUnit root,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(cancellation, "cancellation");
        final Set<SourceId> units = new HashSet<>();
        units.add(root.id());
        for (final IncludeEdge edge : result.report().includes()) {
            cancellation.checkCancelled();
            if (edge.unit() != null) {
                units.add(edge.unit());
            }
        }
        return Set.copyOf(units);
    }

    // @formatter:off
    // @start region="confServerDefinition"
    /**
     * Navigates from a macro substitution to the directive that defines it.
     *
     * <p>The preprocessor records expansion frames before they are queried. Only definition sites in the current root
     * or included source revisions are considered. A frame remains navigable even when its expansion contributes no
     * final output, such as an empty substitution, a fully rescanned alias, or a directive argument. At a shared
     * call-site boundary, the substitution beginning at the caret wins; otherwise the first located definition site
     * wins. The complete defining directive is both the target and focus range. Unknown and predefined macros have no
     * target.
     *
     * @param context the active request context
     * @param offset the inclusive current-text UTF-16 caret offset
     * @return an immutable singleton target list, or an empty list when no definition is located
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    private static List<NavigationTarget> definition(@NotNull final FeatureContext context, final int offset) {
        Objects.requireNonNull(context, "context");
        final SourceUnit root = context.unit();
        final TextPreprocessResult expanded = expand(context, context.unit());
        final Set<SourceId> currentSources = currentDefinitionSources(expanded, root, context.cancellation());
        final List<FileRange> fallback = new ArrayList<>(1);
        for (final ExpansionFrame frame : ExpansionNavigator.of(root.map())
                .expansionsAt(root.span(offset, offset))) {
            context.cancellation().checkCancelled();
            if (frame.definitionSite() == null || !currentSources.contains(frame.definitionSite().unit())) {
                continue;
            }
            final FileRange located = context.locate(frame.definitionSite());
            if (located == null) {
                continue;
            }
            if (frame.callSite().start() == offset) {
                return List.of(NavigationTarget.of(located.file(), located.range()));
            }
            if (fallback.isEmpty()) {
                fallback.add(located);
            }
        }
        return fallback.isEmpty() ? List.of()
                : List.of(NavigationTarget.of(fallback.getFirst().file(), fallback.getFirst().range()));
    }
    // @end
    // @formatter:on

    /**
     * Formats the physical syntax tree with the configuration language's verified formatter.
     *
     * <p>Client tab and spacing options are ignored because the line-oriented language has no indentation convention.
     * Failed verification reports formatting as unavailable rather than returning unsafe text.
     *
     * @param context the active request context
     * @param options client formatting preferences, accepted but not interpreted
     * @return complete verified formatted text, or {@code null} when verification fails
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static String format(@NotNull final FeatureContext context, @NotNull final FormattingOptions options) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(options, "options");
        final FormatResult result = ConfFormatter.FORMATTER.format(context.syntax().tree(), context.cancellation());
        return result.succeeded() ? result.text() : null;
    }
}
