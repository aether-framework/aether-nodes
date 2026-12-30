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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.ide.internal.CodeActionRunner;
import de.splatgames.aether.nodes.ide.internal.CompletionRunner;
import de.splatgames.aether.nodes.ide.internal.DiagnosticLocator;
import de.splatgames.aether.nodes.ide.internal.FailureText;
import de.splatgames.aether.nodes.ide.internal.FeatureOperations;
import de.splatgames.aether.nodes.ide.internal.FeatureRunner;
import de.splatgames.aether.nodes.ide.internal.FileTexts;
import de.splatgames.aether.nodes.ide.internal.FormatRunner;
import de.splatgames.aether.nodes.ide.internal.InlayHintRunner;
import de.splatgames.aether.nodes.ide.internal.NavigationRunner;
import de.splatgames.aether.nodes.ide.internal.RenameRunner;
import de.splatgames.aether.nodes.ide.internal.SignatureRunner;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.navigation.References;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.pipeline.query.QueryFailedException;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Represents one immutable revision of an {@link AnalysisHost}.
 *
 * <p>A handle is cheap and holds no open incremental-engine snapshot. Every computing method opens a snapshot for only
 * that call, verifies the captured engine generation and revision, performs all source-span mapping while the writer is
 * excluded, and closes the snapshot in a {@code finally} block. An apply invalidates computing methods on older handles
 * with {@link QueryCancelledException} reason {@link CancelReason#NEW_REVISION}; values already returned remain valid.
 *
 * <h2>Cancellation</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisCancellation :
 * try (AnalysisHost host = host()) {
 *     final VfsPath path = VfsPath.of("mem:///old.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
 *     final Analysis old = host.snapshot();
 *     final FileId file = old.fileId(path);
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
 *     try {
 *         old.parse(file, Cancellation.NONE);
 *         return "not cancelled";
 *     } catch (final QueryCancelledException cancelled) {
 *         return switch (cancelled.reason()) {
 *             case NEW_REVISION -> "content modified";
 *             case REQUESTED -> "requested";
 *             case CLOSED -> "closed";
 *         };
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Language features</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=selectionRangesChain :
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///selection.blocks", TEXT);
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///selection.blocks"));
 *     final SelectionChain chain = analysis.selectionRanges(
 *             file, new int[]{10}, Cancellation.NONE).getFirst();
 *     return chain.ranges().stream()
 *             .map(range -> range.start() + ".." + range.end())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 * Hover, completion, signature help, definition, references and formatting run their registered providers per request
 * when {@link LanguageFeatures#supports(LanguageFeatures.Feature)} reports the corresponding feature. Their provider
 * type pages contain complete compiled examples.
 *
 * <h2>Requests of your own</h2>
 * {@link #inFile(FileId, Cancellation, Function)} runs any other question about a file with the context of a request
 * provider:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisInFile :
 * try (AnalysisHost host = host()) {
 *     final VfsPath path = VfsPath.of("mem:///names.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "alpha + beta", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return analysis.inFile(file, Cancellation.NONE, context -> {
 *         final SyntaxToken last = context.syntax().tree().root().tokenAtOffset(context.text().length()).left();
 *         return last == null ? null : last.text() + " in " + context.path().fileName();
 *     });
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Provider calls</h2>
 * Non-computing accessors can be used through {@link FeatureContext#analysis()} during a provider call. They return an
 * untracked snapshot, so their values must not affect emitted diagnostics; use direct {@link FeatureContext} accessors
 * for tracked provider reads. Computing methods called on the provider's thread are rejected before opening a nested
 * snapshot because a waiting writer could otherwise deadlock with the provider. Other threads are not checked, so a
 * provider must not wait for another thread that calls the host.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Computing methods can run concurrently and the engine memoizes shared work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisHost#snapshot()
 */
public final class Analysis {

    /**
     * Host whose lifetime and current generation govern computations.
     */
    @NotNull
    private final AnalysisHost host;

    /**
     * Immutable captured host state.
     */
    @NotNull
    private final AnalysisHost.HostState state;

    /**
     * Captures one host state without opening an engine snapshot.
     *
     * @param host the owning analysis host
     * @param state the immutable state observed by {@link AnalysisHost#snapshot()}
     * @throws NullPointerException if an argument is {@code null}
     */
    Analysis(@NotNull final AnalysisHost host, @NotNull final AnalysisHost.HostState state) {
        this.host = Objects.requireNonNull(host, "host");
        this.state = Objects.requireNonNull(state, "state");
    }

    /**
     * Returns the host revision captured by the handle.
     *
     * @return a positive monotonically increasing host revision
     */
    public long revision() {
        return this.state.hostRevision();
    }

    /**
     * Returns the host's immutable language capabilities.
     *
     * @return the exact features supplied to the host builder
     */
    @NotNull
    public LanguageFeatures features() {
        return this.state.environment().features();
    }

    /**
     * Returns the limits of the host this analysis belongs to.
     *
     * <p>The limits are fixed when the host is built and stay the same for its whole life, in every revision. This
     * accessor computes nothing and may be called during a provider call.
     *
     * @return the exact limits supplied to {@link AnalysisHost.Builder#limits(IdeLimits)}, or the defaults
     * @since 0.2.0
     */
    @NotNull
    public IdeLimits limits() {
        return this.state.environment().limits();
    }

    /**
     * Finds the host-lifetime id already assigned to a path without assigning one.
     *
     * @param path the canonical path to find
     * @return the assigned id, or {@code null} when this host has never seen the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public FileId fileId(@NotNull final VfsPath path) {
        return this.state.environment().registry().find(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the canonical path assigned to a host-local id.
     *
     * @param file the host-local file id
     * @return the stable canonical path
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the id was never assigned by this host
     */
    @NotNull
    public VfsPath path(@NotNull final FileId file) {
        Objects.requireNonNull(file, "file");
        final VfsPath path = this.state.environment().registry().path(file);
        if (path == null) {
            throw new IllegalArgumentException("unknown file " + file);
        }
        return path;
    }

    /**
     * Returns files with editor overlays in canonical path order.
     *
     * @return the immutable open-file snapshot for this revision
     */
    @NotNull
    @Unmodifiable
    public List<FileId> openFiles() {
        return this.state.openFiles();
    }

    /**
     * Returns workspace settings captured by this handle.
     *
     * @return the immutable settings snapshot
     */
    @NotNull
    public IdeSettings settings() {
        return this.state.settings();
    }

    /**
     * Returns the workspace folders captured by this handle.
     *
     * @return the immutable folders as {@link WorkspaceChange.Builder#folders(List)} stores them; empty when none are
     *         known
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public List<VfsPath> folders() {
        return this.state.folders();
    }

    /**
     * Reads effective overlay or disk text without request cancellation.
     *
     * @param file the registered host-local file
     * @return current immutable text, or {@code null} when neither overlay nor disk content exists
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason NEW_REVISION when superseded, or CLOSED when the host is closed
     * @throws QueryException if the file loader fails
     */
    @Blocking
    @Nullable
    public SourceText text(@NotNull final FileId file) {
        return this.text(file, Cancellation.NONE);
    }

    /**
     * Reads effective overlay or disk text with cooperative request cancellation.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return current immutable text, or {@code null} when neither overlay nor disk content exists
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the file loader fails
     */
    @Blocking
    @Nullable
    public SourceText text(@NotNull final FileId file, @NotNull final Cancellation cancellation) {
        this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, IdeQueries.PARSE);
                return current == null ? null : current.text();
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, IdeQueries.PARSE, exception);
        }
    }

    /**
     * Parses one file in this revision.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return the memoized parsed file, or {@code null} when text is absent or exceeds the document limit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the file loader or syntax provider fails
     */
    @Blocking
    @Nullable
    public ParsedFile parse(@NotNull final FileId file, @NotNull final Cancellation cancellation) {
        this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, IdeQueries.PARSE);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return null;
                }
                return snapshot.get(IdeQueries.PARSE, file);
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, IdeQueries.PARSE, exception);
        }
    }

    /**
     * Computes normalized syntactic and semantic highlight tokens.
     *
     * <p>Tokens and trivia in the ranges of a registered
     * {@link de.splatgames.aether.nodes.ide.highlight.HighlightFilter} get no syntactic colour. Semantic tokens are not
     * filtered.
     *
     * <p>A {@code null} range requests the whole file. A non-null range filters by intersection without clipping a
     * token that crosses its boundary. Results are non-empty, sorted by start and non-overlapping. An empty range,
     * absent text,
     * an over-limit document or a language without either highlighting layer returns an empty list without parsing or
     * invoking a provider.
     *
     * @param file the registered host-local file
     * @param range the requested half-open UTF-16 range, or {@code null} for the whole file
     * @param cancellation request cancellation for this call
     * @return immutable normalized highlight tokens
     * @throws NullPointerException if {@code file} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown or the range ends beyond current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider, classifier, highlight filter or semantic provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<HighlightToken> highlights(@NotNull final FileId file,
                                           @Nullable final TextRange range,
                                           @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.HIGHLIGHTS);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return List.of();
                }
                if (range != null && range.end() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "highlight range ends beyond text length: " + range.end()
                                    + " > " + current.text().length());
                }
                if (range != null && range.isEmpty()
                        || this.features().tokenClassifier() == null && this.features().highlightProvider() == null) {
                    return List.of();
                }
                return FeatureRunner.highlights(
                        snapshot, this.state.environment(), file, path, current.text(), range);
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.HIGHLIGHTS, exception);
        }
    }

    /**
     * Computes normalized foldable ranges.
     *
     * <p>Ranges are sorted by start ascending and end descending with a stable sort; exact duplicate values are
     * removed. Absent text, an over-limit document or a language without a folding provider returns an empty list
     * without parsing.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return immutable validated folding ranges
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or folding provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FoldingRange> folding(@NotNull final FileId file,
                                      @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.FOLDING);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()
                        || this.features().foldingProvider() == null) {
                    return List.of();
                }
                return FeatureRunner.folding(snapshot, this.state.environment(), file, path, current.text());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.FOLDING, exception);
        }
    }

    /**
     * Computes the texts that an editor shows between the characters of a file.
     *
     * <p>The answer for a part of the file is the answer for the whole file cut to that part, as long as it has at most
     * {@link IdeLimits#maxInlayHints()} hints; of more the first ones are kept. Hints are sorted by offset. Several
     * hints at one offset have the order of the provider, and equal ones count
     * once. A hint inside a CR LF line break or a surrogate pair moves in front of it.
     *
     * @param file the registered host-local file
     * @param range the part to compute, or {@code null} for the whole file; hints exactly at its start and end belong
     *              to it, so an empty range asks for the hints at one offset
     * @param cancellation request cancellation for this call
     * @return immutable hints within the part; none when the file has no text, its text exceeds the document limit or
     *         no provider is registered
     * @throws NullPointerException if {@code file} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown or the range ends beyond current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the provider throws, returns {@code null}, a {@code null} element or a hint
     *         behind the end of the text; the failed frame reads {@code ide.inlayHint of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.hints.InlayHintProvider#hints
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<InlayHint> inlayHints(@NotNull final FileId file, @Nullable final TextRange range,
                                      @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        final List<InlayHint> hints = this.onCurrentText(
                file, FeatureOperations.INLAY_HINTS, cancellation, (snapshot, text) -> {
                    if (range != null && range.end() > text.length()) {
                        throw new IllegalArgumentException("inlay hint range ends beyond text length: "
                                + range.end() + " > " + text.length());
                    }
                    return InlayHintRunner.hints(snapshot, this.state.environment(), file, path, text,
                            range == null ? TextRange.of(0, text.length()) : range);
                });
        return hints == null ? List.of() : hints;
    }

    /**
     * Computes the tooltip of one inlay hint from the data it carries.
     *
     * <p>Call this only while the file has exactly the text that the hint was made for. The data can hold an offset,
     * and nothing in it says which text the offset belongs to. Other files may have changed since.
     *
     * @param file the file the hint was offered in
     * @param data the {@linkplain InlayHint#data() data} of the hint
     * @param cancellation request cancellation for this call
     * @return the tooltip; {@code null} when the provider has none, the file has no text, its text exceeds the document
     *         limit or no provider is registered
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or {@code data} is longer than 4,096 UTF-16 units
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the provider throws; the failed frame reads
     *         {@code ide.inlayHintResolve of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.hints.InlayHintProvider#resolve
     */
    @Blocking
    @Nullable
    public Markup resolveInlayHint(@NotNull final FileId file, @NotNull final String data,
                                   @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(cancellation, "cancellation");
        if (data.length() > InlayHint.MAX_DATA_LENGTH) {
            throw new IllegalArgumentException("the data of an inlay hint has " + data.length()
                    + " units, more than " + InlayHint.MAX_DATA_LENGTH);
        }
        return this.onCurrentText(file, FeatureOperations.INLAY_HINT_RESOLVE, cancellation, (snapshot, text) ->
                InlayHintRunner.resolve(snapshot, this.state.environment(), file, path, text, data));
    }

    /**
     * Computes hierarchical document symbols.
     *
     * <p>The provider's top-level and nested document order is preserved. Every range is validated against current
     * text. Absent text, an over-limit document or a language without a symbol provider returns an empty list without
     * parsing.
     * Returned symbol trees remain valid after later workspace changes.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return an immutable top-level symbol list in provider order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or symbol provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<DocumentSymbol> symbols(@NotNull final FileId file,
                                        @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.SYMBOLS);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()
                        || this.features().symbolProvider() == null) {
                    return List.of();
                }
                return FeatureRunner.symbols(snapshot, this.state.environment(), file, path, current.text());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.SYMBOLS, exception);
        }
    }

    /**
     * Derives default nested selection ranges from the syntax tree.
     *
     * <p>One chain is returned for each copied input offset in input order; duplicate offsets produce duplicate chains.
     * Containment includes a range's end for caret behavior. A comment touching a caret yields to a token that contains
     * the caret, while a comment with no such token remains selectable. Selection ranges are available for every
     * language. Absent text or an over-limit document returns an empty list.
     *
     * @param file the registered host-local file
     * @param offsets UTF-16 caret offsets in {@code 0..text.length()}, copied before computation
     * @param cancellation request cancellation for this call
     * @return immutable selection chains in input order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown or an offset is outside current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader or syntax provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<SelectionChain> selectionRanges(@NotNull final FileId file,
                                                @NotNull final int @NotNull [] offsets,
                                                @NotNull final Cancellation cancellation) {
        this.path(file);
        final int[] copiedOffsets = Objects.requireNonNull(offsets, "offsets").clone();
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, IdeQueries.PARSE);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return List.of();
                }
                return FeatureRunner.selectionRanges(
                        snapshot, this.state.environment(), file, current.text(), copiedOffsets);
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, IdeQueries.PARSE, exception);
        }
    }

    /**
     * Computes document links for current text.
     *
     * <p>Links are stably sorted by range start and end. Absent text, an over-limit document or a language without a
     * link provider returns an empty list without parsing. Returned values remain valid after later workspace changes.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return immutable validated links in range order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or link provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<DocumentLink> links(@NotNull final FileId file,
                                    @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.LINKS);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()
                        || this.features().linkProvider() == null) {
                    return List.of();
                }
                return FeatureRunner.links(snapshot, this.state.environment(), file, path, current.text());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.LINKS, exception);
        }
    }

    /**
     * Computes hover information at one current-file position.
     *
     * <p>The caret offset may equal the current text length. The returned hover range need not contain the caret, but
     * it must fit the current text. Absent or over-limit text, a missing provider or a provider returning {@code null}
     * produces {@code null} without retaining a snapshot. A result remains valid after later workspace changes.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param cancellation request cancellation for this call
     * @return validated hover information, or {@code null} when none is available
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or hover provider fails
     */
    @Blocking
    @Nullable
    public Hover hover(@NotNull final FilePosition position,
                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.HOVER);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return null;
                }
                if (position.offset() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "hover offset " + position.offset() + " is outside text length "
                                    + current.text().length());
                }
                if (this.features().hoverProvider() == null) {
                    return null;
                }
                return NavigationRunner.hover(
                        snapshot, this.state.environment(), file, path, current.text(), position.offset());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.HOVER, exception);
        }
    }

    /**
     * Computes definition targets at one current-file position.
     *
     * <p>The caret offset may equal the current text length. Provider order expresses relevance and is preserved; exact
     * duplicates are removed after the first occurrence. Every target file and range is validated against text from the
     * same revision. Absent or over-limit text and a missing provider produce an empty result without parsing. Returned
     * targets remain valid after later workspace changes.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param cancellation request cancellation for this call
     * @return immutable validated targets in provider order without exact duplicates
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if a loader, syntax provider or definition provider fails; target-file loader failures
     *         encountered while validating a provider result carry the definition request frame
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<NavigationTarget> definition(@NotNull final FilePosition position,
                                             @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.DEFINITION);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return List.of();
                }
                if (position.offset() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "definition offset " + position.offset() + " is outside text length "
                                    + current.text().length());
                }
                if (this.features().definitionProvider() == null) {
                    return List.of();
                }
                return NavigationRunner.definition(
                        snapshot, this.state.environment(), file, path, current.text(), position.offset());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.DEFINITION, exception);
        }
    }

    /**
     * Computes references at one current-file position.
     *
     * <p>The caret offset may equal the current text length. The declaration flag is passed unchanged to the provider.
     * Results are validated against same-revision text, sorted by canonical path, start and end, and deduplicated
     * exactly. Absent or over-limit text and a missing provider produce an empty result without parsing. Returned
     * ranges remain valid after later workspace changes.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param includeDeclaration whether the provider includes the declaration among references
     * @param cancellation request cancellation for this call
     * @return immutable validated references in canonical path and range order
     * @throws NullPointerException if {@code position} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if a loader, syntax provider or references provider fails; target-file loader failures
     *         encountered while validating a provider result carry the references request frame
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FileRange> references(@NotNull final FilePosition position,
                                      final boolean includeDeclaration,
                                      @NotNull final Cancellation cancellation) {
        return this.findReferences(position, includeDeclaration, cancellation).places();
    }

    /**
     * Computes references at one current-file position, with what the language says about them.
     *
     * <p>The places are those of {@link #references}, under the same rules. The notice of the provider is passed on
     * unchanged, also without any place. Absent or over-limit text and a missing provider produce no notice.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param includeDeclaration whether the provider includes the declaration among references
     * @param cancellation request cancellation for this call
     * @return validated references in canonical path and range order, possibly with a notice for the user
     * @throws NullPointerException if {@code position} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if a loader, syntax provider or references provider fails
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @ApiStatus.Experimental
    public References findReferences(@NotNull final FilePosition position,
                                     final boolean includeDeclaration,
                                     @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.REFERENCES);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return References.of(List.of());
                }
                if (position.offset() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "references offset " + position.offset() + " is outside text length "
                                    + current.text().length());
                }
                if (this.features().referencesProvider() == null) {
                    return References.of(List.of());
                }
                return NavigationRunner.references(snapshot, this.state.environment(), file, path, current.text(),
                        position.offset(), includeDeclaration);
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.REFERENCES, exception);
        }
    }

    /**
     * Computes the occurrences of the symbol at one current-file position, for an editor to highlight.
     *
     * <p>The caret offset may equal the current text length. A registered
     * {@link de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider} answers the request. Without one, the
     * references provider is asked with the declaration included and runs in full, so a language whose references are
     * expensive should register its own highlight provider. References in other registered files are dropped and the
     * host loads none of them; a reference into an unregistered file fails the request. Every remaining range becomes a
     * {@link de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind#TEXT} highlight. Every range is validated
     * against the requested file's text from the same revision. The result is sorted by start and end and holds one
     * highlight per range: of several highlights for one range, the most specific kind in the order {@code TEXT},
     * {@code READ}, {@code WRITE} is kept. Absent or over-limit text and a language with neither provider produce an
     * empty result without parsing. Failures of either provider carry the document-highlight request frame. Returned
     * ranges remain valid after later workspace changes.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=documentHighlightsFromReferences :
     * final ReferencesProvider references = (context, offset, includeDeclaration) -> {
     *     final SyntaxToken selected = wordAt(context, offset);
     *     if (selected == null) {
     *         return List.of();
     *     }
     *     final List<FileRange> found = words(context).stream()
     *             .filter(token -> token.kind().equals(kind(WordKind.WORD)))
     *             .filter(token -> token.text().equals(selected.text()))
     *             .map(token -> new FileRange(context.file(), token.range()))
     *             .toList();
     *     return includeDeclaration ? found : found.subList(1, found.size());
     * };
     * final LanguageFeatures features = LanguageFeatures.builder("words")
     *         .syntax(SYNTAX)
     *         .references(references)
     *         .build();
     * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
     *     final Analysis analysis = open(host, "mem:///derived.words", "a bcd a");
     *     final FileId file = analysis.fileId(VfsPath.of("mem:///derived.words"));
     *     return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
     *             .map(highlight -> highlight.kind() + "@"
     *                     + highlight.range().start() + ".." + highlight.range().end())
     *             .toList();
     * }
     * }
     * <!-- @formatter:on -->
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param cancellation request cancellation for this call
     * @return immutable validated highlights in the requested file, sorted by start and end
     * @throws NullPointerException if {@code position} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, the syntax provider, or the highlight or references provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<DocumentHighlight> documentHighlights(@NotNull final FilePosition position,
                                                      @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current =
                        this.readCurrent(snapshot, file, FeatureOperations.DOCUMENT_HIGHLIGHTS);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return List.of();
                }
                if (position.offset() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "document highlight offset " + position.offset() + " is outside text length "
                                    + current.text().length());
                }
                if (!this.features().supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)) {
                    return List.of();
                }
                return NavigationRunner.documentHighlights(
                        snapshot, this.state.environment(), file, path, current.text(), position.offset());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.DOCUMENT_HIGHLIGHTS, exception);
        }
    }

    /**
     * Computes the proposals for one caret position.
     *
     * <p>The caret offset may equal the current text length. The provider decides the order; the host never changes it.
     * The range of the list and the range of every own edit is validated: it lies on the line of the caret and contains
     * or touches the caret. Absent or over-limit text and a missing provider produce an empty complete list. A returned
     * list remains valid after later workspace changes, but its ranges belong to the text of this revision.
     *
     * <h4>Bound</h4>
     * A list of at most {@link IdeLimits#maxCompletionItems()} items is returned as it is. From a longer one the host
     * compares the filter text of each item with the text between the range start and the caret, without regard to
     * case. It keeps the items that equal it, then those that start with it, then those that contain its characters in
     * order, up to the bound, and marks the list {@linkplain CompletionList#isIncomplete() incomplete}. Typing on
     * therefore brings other items into reach, and an item is in the list at the latest when its whole filter text was
     * typed, unless more items than the bound share that text.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param trigger what made the client ask
     * @param cancellation request cancellation for this call
     * @return the validated list, never longer than the bound
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or completion provider fails, or if the list breaks its
     *         contract
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.completion.CompletionProvider
     */
    @Blocking
    @NotNull
    public CompletionList completion(@NotNull final FilePosition position,
                                     @NotNull final CompletionTrigger trigger,
                                     @NotNull final Cancellation cancellation) {
        return this.checkedCompletion(position, trigger, cancellation, null);
    }

    /**
     * Computes the proposals for one caret position and leaves out items with broken additional edits.
     *
     * <p>This is {@link #completion(FilePosition, CompletionTrigger, Cancellation)} for the language server, which
     * shows the list to a user: one item whose
     * {@linkplain de.splatgames.aether.nodes.ide.completion.CompletionItem#additionalEdits()
     * additional edits} lie outside the text or collide with the replaced range does not cost the whole list. The
     * other method fails in this case, which suits the test of a provider. Every other broken rule fails both.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param trigger what made the client ask
     * @param cancellation request cancellation for this call
     * @param leftOut receives one description for each item that was left out, in the order of the items; called on the
     *                calling thread after the computation, and not at all when the call fails
     * @return the validated list without the reported items, never longer than the bound
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or completion provider fails, or if the list breaks another
     *         part of its contract
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @ApiStatus.Internal
    public CompletionList completion(@NotNull final FilePosition position,
                                     @NotNull final CompletionTrigger trigger,
                                     @NotNull final Cancellation cancellation,
                                     @NotNull final Consumer<? super String> leftOut) {
        Objects.requireNonNull(leftOut, "leftOut");
        final List<String> descriptions = new ArrayList<>();
        final CompletionList result = this.checkedCompletion(position, trigger, cancellation, descriptions);
        descriptions.forEach(leftOut);
        return result;
    }

    /**
     * Computes the proposals for one caret position.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param trigger what made the client ask
     * @param cancellation request cancellation for this call
     * @param leftOut collects descriptions of items that are left out, or {@code null} to fail instead
     * @return the validated list
     * @throws NullPointerException if an argument other than {@code leftOut} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if a computation fails or the list breaks its contract
     * @since 0.2.0
     */
    @NotNull
    private CompletionList checkedCompletion(@NotNull final FilePosition position,
                                             @NotNull final CompletionTrigger trigger,
                                             @NotNull final Cancellation cancellation,
                                             @Nullable final List<String> leftOut) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(cancellation, "cancellation");
        final CompletionList result = this.onCurrentText(
                file, FeatureOperations.COMPLETION, cancellation, (snapshot, text) -> {
                    checkOffset("completion", position.offset(), text);
                    final CompletionProvider provider = this.features().completionProvider();
                    return provider == null ? null : CompletionRunner.complete(snapshot, this.state.environment(),
                            file, path, text, provider, position.offset(), trigger, leftOut);
                });
        return result == null ? CompletionList.empty(position.offset()) : result;
    }

    /**
     * Loads the details of one completion item.
     *
     * <p>The call uses the text of this revision, which may be newer than the one the item came from. The data is
     * passed to {@link de.splatgames.aether.nodes.ide.completion.CompletionProvider#resolve} as it is.
     *
     * @param file the registered host-local file for which the item was offered
     * @param data the {@linkplain de.splatgames.aether.nodes.ide.completion.CompletionItem#data() data} of the item
     * @param cancellation request cancellation for this call
     * @return the details, or {@code null} when the provider has none, the file has no text, its text exceeds the
     *         document limit or no provider is registered
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or completion provider fails
     * @since 0.2.0
     */
    @Blocking
    @Nullable
    public CompletionDetails resolveCompletion(@NotNull final FileId file,
                                               @NotNull final String data,
                                               @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(cancellation, "cancellation");
        final CompletionProvider provider = this.features().completionProvider();
        return this.onCurrentText(file, FeatureOperations.COMPLETION_RESOLVE, cancellation, (snapshot, text) ->
                provider == null ? null : CompletionRunner.resolve(
                        snapshot, this.state.environment(), file, path, text, provider, data));
    }

    /**
     * Describes the call around one caret position.
     *
     * <p>The caret offset may equal the current text length. Absent or over-limit text and a missing provider produce
     * {@code null}, as a caret outside every call does. A returned value remains valid after later workspace changes.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param trigger what made the client ask and what it shows
     * @param cancellation request cancellation for this call
     * @return the signatures of the innermost call, or {@code null} outside a call
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or signature help provider fails
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider
     */
    @Blocking
    @Nullable
    public SignatureHelp signatureHelp(@NotNull final FilePosition position,
                                       @NotNull final SignatureHelpTrigger trigger,
                                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(trigger, "trigger");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.onCurrentText(file, FeatureOperations.SIGNATURE_HELP, cancellation, (snapshot, text) -> {
            checkOffset("signature help", position.offset(), text);
            final SignatureHelpProvider provider = this.features().signatureHelpProvider();
            return provider == null ? null : SignatureRunner.help(snapshot, this.state.environment(),
                    file, path, text, provider, position.offset(), trigger);
        });
    }

    /**
     * Formats a complete file or the lines touched by a range.
     *
     * <p>A {@code null} range requests whole-document formatting. A non-null range invokes range formatting and keeps
     * only line-aligned diff hunks touching its selected old-text lines; a hunk crossing the boundary remains whole.
     * Replacements are sorted, non-overlapping current-text ranges and can be applied from last to first. Identical
     * text, a formatter returning {@code null}, absent or over-limit input, and a missing provider produce an empty
     * result. Diff work is capped by the formatting module and may collapse a large change into one unmatched-middle
     * edit. Returned replacements remain valid after later workspace changes.
     *
     * @param file the registered host-local file
     * @param range the half-open UTF-16 range to format, or {@code null} for the whole file
     * @param options client formatting preferences passed unchanged to the provider
     * @param cancellation request cancellation for this call
     * @return immutable minimal replacements in ascending current-text order
     * @throws NullPointerException if {@code file}, {@code options} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the range ends beyond current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader, syntax provider or formatting provider fails
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<TextReplacement> format(@NotNull final FileId file,
                                        @Nullable final TextRange range,
                                        @NotNull final FormattingOptions options,
                                        @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation");
        try {
            return this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, FeatureOperations.FORMAT);
                if (current == null
                        || current.text().length() > this.state.environment().limits().maxDocumentLength()) {
                    return List.of();
                }
                if (range != null && range.end() > current.text().length()) {
                    throw new IllegalArgumentException(
                            "format range ends beyond text length: " + range.end()
                                    + " > " + current.text().length());
                }
                if (this.features().formattingProvider() == null) {
                    return List.of();
                }
                return FormatRunner.format(
                        snapshot, this.state.environment(), file, path, current.text(), range, options);
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, FeatureOperations.FORMAT, exception);
        }
    }

    /**
     * Collects the changes to offer at one place: the fixes of its diagnostics, the actions of the language, and
     * fix-all.
     *
     * <p>The fixes come from the {@link de.splatgames.aether.nodes.diagnostic.suggest.Suggestion suggestions} of the
     * diagnostics that touch the range. Both ranges count with their ends: a caret directly behind a marked word gets
     * its fixes. A suggestion is left out when it cannot be applied exactly as it was meant: when it has
     * placeholders, when one of its edits lies inside the body of a macro, when a source unit holds an older text
     * than its file, or when an edit starts or ends between {@code \r} and {@code \n} or inside a surrogate pair,
     * where an editor has no position. A {@link de.splatgames.aether.nodes.ide.assist.QuickFixPolicy} can hide and
     * rename fixes and mark them as preferred; without one all are offered and none is preferred.
     *
     * <p>Fix-all is one action of the kind
     * {@link de.splatgames.aether.nodes.ide.assist.CodeActionKind#SOURCE_FIX_ALL}. It is in the answer only when the
     * request names that kind or {@code source}, never in an answer without a filter. It joins the fixes of the whole
     * file that the policy marked for it. A fix that also changes another file, or that conflicts with one before it,
     * is left out as a whole, and each diagnostic adds at most one fix.
     *
     * <p>Order: the fixes by start and end of their diagnostics, then the actions of the provider in its order, then
     * fix-all. At most {@link IdeLimits#maxCodeActions()} fixes and as many actions of the provider are returned.
     * The same fix from several diagnostics appears once. When the check of a file fails, its fixes are missing and
     * the call still succeeds. Absent or over-limit text gives an empty result.
     *
     * <p>Every edit fits the texts of this revision. Apply it only to these texts. An edit can name any file the
     * analysis knows, also one that the user has not opened or that has no place on the disk; whoever applies the edit
     * decides which files may change.
     *
     * @param request the place, the wanted kinds and the files whose checks count
     * @param cancellation request cancellation for this call
     * @return immutable actions in display order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file or a checked file is unknown or the range ends beyond the text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the policy or the provider fails, or if an edit of the provider names an
     *         unknown file or does not fit its text; the failed frame reads {@code ide.codeAction of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<CodeAction> codeActions(@NotNull final CodeActionRequest request,
                                        @NotNull final Cancellation cancellation) {
        return this.codeActions(request, cancellation, null);
    }

    /**
     * Computes the actions like {@link #codeActions(CodeActionRequest, Cancellation)} and names the files behind the
     * lazy ones.
     *
     * <p>This is for a server that computes the edits of lazy actions at once. It has to know which files may not have
     * changed on disk before it sends them. The files that only the diagnostics checks read are not named.
     *
     * @param request the place, the wanted kinds and the files whose checks count
     * @param cancellation request cancellation for this call
     * @param read receives the asked file and every file that the provider read, also one without a text, when an
     *             action has no edit yet; {@code null} when nobody asks. All calls end before the result returns
     * @return immutable actions in display order
     * @throws NullPointerException if {@code request} or {@code cancellation} is {@code null}
     * @throws IllegalArgumentException if the file or a checked file is unknown or the range ends beyond the text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException as for {@link #codeActions(CodeActionRequest, Cancellation)}
     * @since 0.2.0
     */
    @Blocking
    @NotNull
    @Unmodifiable
    @ApiStatus.Internal
    public List<CodeAction> codeActions(@NotNull final CodeActionRequest request,
                                        @NotNull final Cancellation cancellation,
                                        @Nullable final Consumer<? super FileId> read) {
        Objects.requireNonNull(request, "request");
        final FileId file = request.file();
        final VfsPath path = this.path(file);
        for (final FileId checked : request.checkedFiles()) {
            this.path(checked);
        }
        Objects.requireNonNull(cancellation, "cancellation");
        final List<CodeAction> actions = this.onCurrentText(
                file, FeatureOperations.CODE_ACTIONS, cancellation, (snapshot, text) -> {
                    if (request.range().end() > text.length()) {
                        throw new IllegalArgumentException("code action range ends beyond text length: "
                                + request.range().end() + " > " + text.length());
                    }
                    return CodeActionRunner.codeActions(
                            snapshot, this.state.environment(), request, path, text, read);
                });
        return actions == null ? List.of() : actions;
    }

    /**
     * Computes the edit of an action that {@link #codeActions} offered without one.
     *
     * <p>Call this on the analysis that offered the action, or on another one of the same revision. In a later
     * revision the text can differ, and nothing in the data says so.
     *
     * @param file the file the action was offered in
     * @param data the {@linkplain CodeAction#data() data} of the action
     * @param cancellation request cancellation for this call
     * @return a non-empty edit that fits the texts of this revision; {@code null} when the provider has nothing to
     *         change, the file has no text, its text exceeds the document limit or no provider is registered
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or {@code data} is longer than 4,096 UTF-16 units
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the provider throws or returns an edit that does not fit; the failed frame reads
     *         {@code ide.codeActionResolve of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     */
    @Blocking
    @Nullable
    public WorkspaceEdit resolveCodeAction(@NotNull final FileId file, @NotNull final String data,
                                           @NotNull final Cancellation cancellation) {
        return this.resolveCodeAction(file, data, cancellation, null);
    }

    /**
     * Computes the edit of an action like {@link #resolveCodeAction(FileId, String, Cancellation)} and names the files
     * behind it.
     *
     * @param file the file the action was offered in
     * @param data the {@linkplain CodeAction#data() data} of the action
     * @param cancellation request cancellation for this call
     * @param read receives {@code file} and every file that the provider read, also one without a text, and also when
     *             the provider has nothing to change or fails: the text of one of them can be the reason. {@code null}
     *             when nobody asks. All calls end before the result or the failure is there
     * @return a non-empty edit, or {@code null} when there is nothing to change
     * @throws NullPointerException if an argument other than {@code read} is {@code null}
     * @throws IllegalArgumentException if the file is unknown or {@code data} is longer than 4,096 UTF-16 units
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException as for {@link #resolveCodeAction(FileId, String, Cancellation)}
     * @since 0.2.0
     */
    @Blocking
    @Nullable
    @ApiStatus.Internal
    public WorkspaceEdit resolveCodeAction(@NotNull final FileId file, @NotNull final String data,
                                           @NotNull final Cancellation cancellation,
                                           @Nullable final Consumer<? super FileId> read) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(data, "data");
        Objects.requireNonNull(cancellation, "cancellation");
        if (data.length() > CodeAction.MAX_DATA_LENGTH) {
            throw new IllegalArgumentException("the data of a code action has " + data.length()
                    + " units, more than " + CodeAction.MAX_DATA_LENGTH);
        }
        return this.onCurrentText(file, FeatureOperations.CODE_ACTION_RESOLVE, cancellation, (snapshot, text) ->
                CodeActionRunner.resolve(snapshot, this.state.environment(), file, path, text, data, read));
    }

    /**
     * Checks the name at one position before the user types a new one.
     *
     * <p>The caret offset may equal the current text length. Nothing is searched, so the call is cheap enough for a
     * key press. The range of a target is validated: it lies on one line and contains or touches the caret.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param cancellation request cancellation for this call
     * @return a target that always has a {@linkplain RenameTarget#placeholder() placeholder}, or a refusal;
     *         {@code null} when nothing at the position has a name, the file has no text, its text exceeds the
     *         document limit or no provider is registered
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the provider throws, or returns a target or a place that does not fit; the failed
     *         frame reads {@code ide.prepareRename of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.rename.RenameProvider#prepare
     */
    @Blocking
    @Nullable
    public RenamePreparation prepareRename(@NotNull final FilePosition position,
                                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        return this.onCurrentText(file, FeatureOperations.PREPARE_RENAME, cancellation, (snapshot, text) -> {
            checkOffset("rename", position.offset(), text);
            return RenameRunner.prepare(snapshot, this.state.environment(), file, path, text, position.offset());
        });
    }

    /**
     * Computes every change that gives the name at one position a new name, or says why that is not possible.
     *
     * <p>The answer is complete or a refusal, never a part of the changes. The check of {@link #prepareRename} runs
     * again first, in the same snapshot, so a caller may leave it out. The host refuses on its own when
     * <ul>
     * <li>there is nothing to rename: no name, no text, a text above the document limit or no provider;</li>
     * <li>the new name is empty, is longer than 1,024 UTF-16 units or has a control character;</li>
     * <li>the rename needs more than {@link IdeLimits#maxRenameEdits()} replacements.</li>
     * </ul>
     * A new name that equals the old one gives an empty edit without asking the provider. Every other edit changes
     * something and fits the texts of this revision. Apply it only to these texts. An edit can name any file the
     * analysis knows, also one that the user has not opened or that has no place on the disk; whoever applies the edit
     * decides whether these files may change, and applies all of it or nothing.
     *
     * @param position the host-local file and UTF-16 caret offset
     * @param newName the name that the user typed, as it is
     * @param cancellation request cancellation for this call
     * @return every change in every file, or a refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the file is unknown or the offset exceeds current text
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the provider throws, returns {@code null} or an empty edit, or returns an edit or
     *         a place that does not fit its file; the failed frame reads {@code ide.rename of <path>}
     * @throws QueryException if the loader or the syntax provider fails
     * @since 0.2.0
     * @see de.splatgames.aether.nodes.ide.rename.RenameProvider#rename
     */
    @Blocking
    @NotNull
    public RenameResult rename(@NotNull final FilePosition position, @NotNull final String newName,
                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(position, "position");
        final FileId file = position.file();
        final VfsPath path = this.path(file);
        Objects.requireNonNull(newName, "newName");
        Objects.requireNonNull(cancellation, "cancellation");
        final RenameResult result = this.onCurrentText(
                file, FeatureOperations.RENAME, cancellation, (snapshot, text) -> {
                    checkOffset("rename", position.offset(), text);
                    return RenameRunner.rename(
                            snapshot, this.state.environment(), file, path, text, position.offset(), newName);
                });
        return result == null ? RenameRunner.NOTHING : result;
    }

    /**
     * Runs one action with the feature context of a file.
     *
     * <p>The action receives the context that a hover or definition provider would receive: text, syntax tree, source
     * unit, resolver, settings and memoized queries of one revision. Use this for a request the framework does not
     * define, such as the handler of a language server's own method, or for a command-line tool that asks one question
     * about a file.
     *
     * <p>The file is parsed, or its memoized parse reused, before the action runs. The action runs once, on the calling
     * thread. Without text, or when the text is longer than {@link IdeLimits#maxDocumentLength()}, the action is not
     * called. An action that has to tell this case from its own {@code null} returns a non-null value of its own.
     *
     * <h4>Rules for the action</h4>
     * The action follows the rules for a request provider. It must not keep the context: every method of a kept context
     * throws {@link IllegalStateException} after the action has ended, whether it returned or threw. It polls
     * {@link FeatureContext#cancellation()} during proportional work, because a workspace change waits for it.
     *
     * <p>It must not call a computing method of an analysis of this host, this one included. On the action's own thread
     * the attempt throws {@link IllegalStateException}. Calls from other threads are not recognized as nested, so an
     * action must not wait for another thread that calls this host: together with a waiting workspace change, all of
     * them would block forever.
     *
     * @param <T> the action's result type
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @param action the action to run; its result may be {@code null}
     * @return the action's result, or {@code null} when the action returned {@code null}, the file has no text or its
     *         text exceeds the document limit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called on the thread of a provider, an action or a file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryFailedException if the action throws a runtime exception that is not a query exception; the failed
     *         frame reads {@code ide.request of <path>} and the cause is the action's exception. A cancellation
     *         exception that no cancelled token explains is such a failure too
     * @throws QueryException if the loader, the syntax provider or a query read by the action fails
     * @since 0.2.0
     */
    @Blocking
    @Nullable
    public <T> T inFile(@NotNull final FileId file, @NotNull final Cancellation cancellation,
                        @NotNull final Function<? super FeatureContext, ? extends T> action) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(action, "action");
        return this.<T>onCurrentText(file, FeatureOperations.REQUEST, cancellation, (snapshot, text) ->
                FeatureRunner.request(snapshot, this.state.environment(), file, path, text, action));
    }

    /**
     * Returns all diagnostics accumulated while checking one file.
     *
     * <p>Results are sorted by target path, start, end and accumulation order. A failed loader, syntax provider or
     * query dependency is converted to one {@code AN0950} at {@code [0, 0)} of the requested file. Missing files return
     * an empty list.
     *
     * @param file the registered host-local file
     * @param cancellation request cancellation for this call
     * @return an immutable deterministic file-diagnostic list
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     */
    @Blocking
    @NotNull
    @Unmodifiable
    public List<FileDiagnostic> diagnostics(@NotNull final FileId file,
                                            @NotNull final Cancellation cancellation) {
        final VfsPath path = this.path(file);
        Objects.requireNonNull(cancellation, "cancellation");
        final List<FileDiagnostic> result;
        try {
            result = this.withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current;
                try {
                    current = this.readCurrent(snapshot, file, IdeQueries.CHECK_FILE);
                    if (current == null) {
                        return List.of();
                    }
                    final List<Diagnostic> accumulated = snapshot.accumulated(
                            IdeQueries.CHECK_FILE, file, Accumulator.DIAGNOSTICS);
                    return DiagnosticLocator.map(
                            accumulated, file, this.state.environment(), snapshot.cancellation());
                } catch (final QueryException exception) {
                    return this.providerFailure(file, path, exception);
                }
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            return this.providerFailure(file, path, exception);
        }
        return Objects.requireNonNull(result, "diagnostics result");
    }

    /**
     * Runs the work of one request on the current text of a file, in a snapshot opened for this call.
     *
     * @param <T> the result type
     * @param file the registered host-local file
     * @param operation the public operation whose frame describes a failure
     * @param cancellation request cancellation for this call
     * @param work the work to run while the snapshot is open; may return {@code null}
     * @return the result of the work, or {@code null} without running it when the file has no text or its text exceeds
     *         the document limit
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if the loader or the work fails
     * @since 0.2.0
     */
    @Nullable
    private <T> T onCurrentText(@NotNull final FileId file, @NotNull final QueryDef<FileId, ?> operation,
                                @NotNull final Cancellation cancellation,
                                @NotNull final BiFunction<? super Snapshot, ? super SourceText, ? extends T> work) {
        try {
            return this.<T>withSnapshot(cancellation, (final Snapshot snapshot) -> {
                final FileTexts.CurrentText current = this.readCurrent(snapshot, file, operation);
                if (current == null || current.text().length() > this.limits().maxDocumentLength()) {
                    return null;
                }
                return work.apply(snapshot, current.text());
            });
        } catch (final QueryCancelledException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            throw this.unexpectedCancellation(file, operation, exception);
        }
    }

    /**
     * Requires a caret offset to lie within the current text.
     *
     * @param feature name of the request, for the message
     * @param offset the requested caret offset
     * @param text the current source text
     * @throws IllegalArgumentException if the offset exceeds the text length
     * @since 0.2.0
     */
    private static void checkOffset(@NotNull final String feature, final int offset, @NotNull final SourceText text) {
        if (offset > text.length()) {
            throw new IllegalArgumentException(
                    feature + " offset " + offset + " is outside text length " + text.length());
        }
    }

    /**
     * Reads effective text and turns an unframed lazy-loader failure into a query failure.
     *
     * <p>Root input reads run outside a query provider, so the incremental engine correctly propagates a loader's
     * exception unchanged. The analysis API adds the operation frame promised by its query-oriented failure contract
     * without retrying the loader inside the same call.
     *
     * @param snapshot the open per-call snapshot
     * @param file the registered file being read
     * @param operation the public operation whose frame describes a loader failure
     * @return the effective text and load diagnostics, or {@code null} when the loader reports absence
     * @throws QueryException if the loader fails
     * @throws CancelledException if loading observes cancellation
     */
    @Nullable
    private FileTexts.CurrentText readCurrent(@NotNull final Snapshot snapshot, @NotNull final FileId file,
                                              @NotNull final QueryDef<FileId, ?> operation) {
        try {
            return FileTexts.read(snapshot, this.state.environment(), file);
        } catch (final QueryException | CancelledException exception) {
            throw exception;
        } catch (final RuntimeException exception) {
            throw QueryFailedException.of(
                    List.of(new QueryFrame(operation, file, operation.describe(file))), exception);
        }
    }

    /**
     * Creates one diagnostic-boundary provider failure.
     *
     * @param file the requested host-local file
     * @param path the requested canonical path
     * @param failure the provider or loader failure
     * @return the immutable singleton failure diagnostic list
     */
    @NotNull
    @Unmodifiable
    private List<FileDiagnostic> providerFailure(@NotNull final FileId file, @NotNull final VfsPath path,
                                                 @NotNull final Throwable failure) {
        final Diagnostic diagnostic = Diagnostic.builder(
                IdeCodes.PROVIDER_FAILED,
                IdeCodes.PROVIDER_FAILED.template().bind(
                        Arg.text("feature", "diagnostics"),
                        Arg.path("path", path.value()),
                        Arg.text("exception", FailureText.of(failure))))
                .build();
        return List.of(new FileDiagnostic(file, TextRange.of(0, 0), diagnostic, List.of()));
    }

    /**
     * Wraps a cancellation that no caller-visible cancellation state explains.
     *
     * @param file the requested host-local file
     * @param operation the public operation whose frame describes the failure
     * @param cancellation the unexpected cancellation failure
     * @return a query failure with the operation frame and cancellation cause
     */
    @NotNull
    private QueryFailedException unexpectedCancellation(@NotNull final FileId file,
                                                         @NotNull final QueryDef<FileId, ?> operation,
                                                         @NotNull final CancelledException cancellation) {
        return QueryFailedException.of(
                List.of(new QueryFrame(operation, file, operation.describe(file))), cancellation);
    }

    /**
     * Evaluates an experimental language query in this revision.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the query definition to evaluate
     * @param key the non-null query key
     * @param cancellation request cancellation for this call
     * @return the query's non-null result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if called from a provider or file loader of this host
     * @throws QueryCancelledException with reason REQUESTED, NEW_REVISION or CLOSED
     * @throws QueryException if query evaluation fails
     */
    @ApiStatus.Experimental
    @Blocking
    @NotNull
    public <K, V> V query(@NotNull final QueryDef<K, V> query, @NotNull final K key,
                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(cancellation, "cancellation");
        final V result = this.withSnapshot(cancellation, (final Snapshot snapshot) -> snapshot.get(query, key));
        return Objects.requireNonNull(result, "query result");
    }

    /**
     * Runs one computation under the per-call snapshot protocol.
     *
     * @param <T> the potentially nullable result type
     * @param cancellation request cancellation
     * @param computation work that must finish before the snapshot closes
     * @return the computation result
     * @throws IllegalStateException if called from host user code or the engine rejects snapshot creation unexpectedly
     * @throws QueryCancelledException when the handle is superseded, the host is closed or cancellation is requested
     */
    @Nullable
    private <T> T withSnapshot(@NotNull final Cancellation cancellation,
                               @NotNull final Function<Snapshot, T> computation) {
        this.host.rejectUserCallback();
        if (this.host.isClosed()) {
            throw QueryCancelledException.of(CancelReason.CLOSED);
        }
        if (this.state.environment().generation() != this.host.currentGeneration()) {
            throw QueryCancelledException.of(CancelReason.NEW_REVISION);
        }

        final Snapshot snapshot;
        try {
            snapshot = this.state.engine().snapshot(cancellation);
        } catch (final IllegalStateException exception) {
            if (this.host.isClosed()) {
                throw QueryCancelledException.of(CancelReason.CLOSED);
            }
            if (this.state.environment().generation() != this.host.currentGeneration()) {
                throw QueryCancelledException.of(CancelReason.NEW_REVISION);
            }
            throw exception;
        }
        try {
            if (snapshot.revision() != this.state.engineRevision()) {
                throw QueryCancelledException.of(CancelReason.NEW_REVISION);
            }
            return computation.apply(snapshot);
        } catch (final QueryCancelledException exception) {
            if (exception.reason() == CancelReason.CLOSED && !this.host.isClosed()) {
                throw QueryCancelledException.of(CancelReason.NEW_REVISION);
            }
            throw exception;
        } catch (final CancelledException exception) {
            if (this.host.isClosed()) {
                throw QueryCancelledException.of(CancelReason.CLOSED);
            }
            if (this.state.environment().generation() != this.host.currentGeneration()) {
                throw QueryCancelledException.of(CancelReason.NEW_REVISION);
            }
            if (cancellation.isCancelled()) {
                throw QueryCancelledException.of(CancelReason.REQUESTED);
            }
            throw exception;
        } finally {
            snapshot.close();
        }
    }

    /**
     * Returns a bounded revision summary.
     *
     * @return the captured host revision
     */
    @NotNull
    @Override
    public String toString() {
        return "Analysis[revision=" + this.state.hostRevision() + "]";
    }
}
