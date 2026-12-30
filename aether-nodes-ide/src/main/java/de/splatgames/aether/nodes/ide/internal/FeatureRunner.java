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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.HighlightToken;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentLinkProvider;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingProvider;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.ide.structure.SymbolProvider;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryException;
import de.splatgames.aether.nodes.query.CancelReason;
import de.splatgames.aether.nodes.query.QueryCancelledException;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Runs shared request-provider work under one already-open analysis snapshot.
 *
 * <p>Provider callbacks are marked as host user code, contexts and sinks are closed in {@code finally} blocks and
 * ordinary provider or result-contract failures receive a stable feature-operation frame. Snapshot cancellation polled
 * outside a query root is translated from its core signal to the snapshot's latched query reason.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FeatureRunner {

    /**
     * Cancellation polling mask for every 1,024 validated values.
     */
    static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static request runner.
     */
    private FeatureRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs semantic emission, filtered syntactic classification and overlap normalization.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param range the requested range, or {@code null} for the whole file
     * @return immutable sorted non-overlapping highlight tokens
     * @throws NullPointerException if a required argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if a classifier, filter, provider or
     *         feature result violates its contract
     * @throws QueryException if syntax parsing fails
     */
    @NotNull
    @Unmodifiable
    public static List<HighlightToken> highlights(@NotNull final Snapshot snapshot,
                                                  @NotNull final HostEnvironment environment,
                                                  @NotNull final FileId file,
                                                  @NotNull final VfsPath path,
                                                  @NotNull final SourceText text,
                                                  @Nullable final TextRange range) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final LanguageFeatures features = environment.features();
        final TokenClassifier classifier = features.tokenClassifier();
        final HighlightProvider provider = features.highlightProvider();
        if (range != null && range.isEmpty() || classifier == null && provider == null) {
            return List.of();
        }
        return runProvider(snapshot, file, path, FeatureOperations.HIGHLIGHTS, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = context(snapshot, environment, file, path, text, parsed);
            final ArrayList<HighlightNormalizer.Painted> paints = new ArrayList<>();
            try {
                final List<HighlightNormalizer.Painted> semantic = semanticPaints(
                        environment, context, range, snapshot.cancellation());
                if (classifier != null) {
                    final TextRange syntacticRange = expandedSyntacticRange(range, semantic, snapshot.cancellation());
                    final UncolouredRanges uncoloured = uncolouredRanges(
                            environment, context, syntacticRange, snapshot.cancellation());
                    environment.runUserCode(() -> SyntacticHighlighter.collect(
                            parsed.tree().root(), syntacticRange, classifier, features.highlightLegend(),
                            uncoloured, snapshot.cancellation(), paints));
                }
                paints.addAll(semantic);
            } finally {
                context.close();
            }
            return HighlightNormalizer.normalize(paints, range, snapshot.cancellation());
        });
    }

    /**
     * Collects the emissions of the configured semantic provider.
     *
     * @param environment the owning host generation
     * @param context the active request context
     * @param range the client request range, or {@code null} for the whole file
     * @param cancellation request-and-revision cancellation
     * @return accepted semantic operations, empty without a provider
     * @since 0.2.0
     */
    @NotNull
    private static List<HighlightNormalizer.Painted> semanticPaints(@NotNull final HostEnvironment environment,
                                                                    @NotNull final FeatureContextImpl context,
                                                                    @Nullable final TextRange range,
                                                                    @NotNull final Cancellation cancellation) {
        final HighlightProvider provider = environment.features().highlightProvider();
        if (provider == null) {
            return List.of();
        }
        final HighlightCollector collector = new HighlightCollector(
                context.text().length(), environment.features().highlightLegend(), cancellation);
        try {
            environment.runUserCode(() -> provider.highlight(context, range, collector));
        } finally {
            collector.close();
        }
        return collector.tokens();
    }

    /**
     * Asks the configured highlight filter once for the ranges without syntactic colours.
     *
     * @param environment the owning host generation
     * @param context the active request context
     * @param syntacticRange the range that is classified, or {@code null} for the whole file
     * @param cancellation request-and-revision cancellation
     * @return validated ranges for one syntactic walk, empty without a filter
     * @throws NullPointerException if the filter returns {@code null} or a {@code null} element
     * @throws IllegalArgumentException if a returned range ends beyond the text
     * @since 0.2.0
     */
    @NotNull
    private static UncolouredRanges uncolouredRanges(@NotNull final HostEnvironment environment,
                                                     @NotNull final FeatureContextImpl context,
                                                     @Nullable final TextRange syntacticRange,
                                                     @NotNull final Cancellation cancellation) {
        final HighlightFilter filter = environment.features().highlightFilter();
        if (filter == null) {
            return UncolouredRanges.none();
        }
        final TextRange needed = SyntacticHighlighter.wholeTokens(context.syntax().tree().root(), syntacticRange);
        final List<TextRange> provided = Objects.requireNonNull(
                environment.callUserCode(() -> filter.uncoloured(context, needed)), "highlight filter result");
        return UncolouredRanges.of(provided, context.text().length(), cancellation);
    }

    /**
     * Runs and normalizes the configured folding provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @return immutable ranges sorted by start ascending and end descending with exact duplicates removed
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider or its result violates
     *         the feature contract
     * @throws QueryException if syntax parsing fails
     */
    @NotNull
    @Unmodifiable
    public static List<FoldingRange> folding(@NotNull final Snapshot snapshot,
                                             @NotNull final HostEnvironment environment,
                                             @NotNull final FileId file,
                                             @NotNull final VfsPath path,
                                             @NotNull final SourceText text) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final FoldingProvider provider = environment.features().foldingProvider();
        if (provider == null) {
            return List.of();
        }
        return runProvider(snapshot, file, path, FeatureOperations.FOLDING, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = context(snapshot, environment, file, path, text, parsed);
            final List<FoldingRange> provided;
            try {
                provided = Objects.requireNonNull(
                        environment.callUserCode(() -> provider.folding(context)), "folding provider result");
            } finally {
                context.close();
            }
            final ArrayList<FoldingRange> sorted = new ArrayList<>(List.copyOf(provided));
            for (int index = 0; index < sorted.size(); index++) {
                if ((index & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final FoldingRange folding = sorted.get(index);
                if (folding.end() > text.length()) {
                    throw new IllegalArgumentException(
                            "folding range ends beyond text length: " + folding.end() + " > " + text.length());
                }
            }
            sorted.sort(FeatureRunner::compareFolding);
            final ArrayList<FoldingRange> unique = new ArrayList<>(sorted.size());
            final Set<FoldingRange> seen = new HashSet<>();
            for (int index = 0; index < sorted.size(); index++) {
                if ((index & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final FoldingRange current = sorted.get(index);
                if (seen.add(current)) {
                    unique.add(current);
                }
            }
            return List.copyOf(unique);
        });
    }

    /**
     * Runs and validates the configured document-symbol provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @return an immutable copy of top-level symbols in provider order
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider or its result violates
     *         the feature contract
     * @throws QueryException if syntax parsing fails
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentSymbol> symbols(@NotNull final Snapshot snapshot,
                                               @NotNull final HostEnvironment environment,
                                               @NotNull final FileId file,
                                               @NotNull final VfsPath path,
                                               @NotNull final SourceText text) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final SymbolProvider provider = environment.features().symbolProvider();
        if (provider == null) {
            return List.of();
        }
        return runProvider(snapshot, file, path, FeatureOperations.SYMBOLS, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = context(snapshot, environment, file, path, text, parsed);
            final List<DocumentSymbol> topLevel;
            try {
                topLevel = List.copyOf(Objects.requireNonNull(
                        environment.callUserCode(() -> provider.symbols(context)), "symbol provider result"));
            } finally {
                context.close();
            }
            final ArrayDeque<DocumentSymbol> pending = new ArrayDeque<>();
            int steps = 0;
            for (int index = topLevel.size() - 1; index >= 0; index--) {
                if ((steps++ & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                pending.push(topLevel.get(index));
            }
            while (!pending.isEmpty()) {
                if ((steps++ & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final DocumentSymbol symbol = pending.pop();
                if (symbol.range().end() > text.length()) {
                    throw new IllegalArgumentException(
                            "symbol range ends beyond text length: " + symbol.range().end() + " > " + text.length());
                }
                for (int index = symbol.children().size() - 1; index >= 0; index--) {
                    if ((steps++ & POLL_MASK) == 0) {
                        snapshot.cancellation().checkCancelled();
                    }
                    pending.push(symbol.children().get(index));
                }
            }
            return topLevel;
        });
    }

    /**
     * Derives one default selection chain per validated input offset.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param text the current source text
     * @param offsets copied request offsets in input order
     * @return immutable chains in the same order, including duplicates
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if an offset is outside {@code 0..text.length()}
     */
    @NotNull
    @Unmodifiable
    public static List<SelectionChain> selectionRanges(@NotNull final Snapshot snapshot,
                                                       @NotNull final HostEnvironment environment,
                                                       @NotNull final FileId file,
                                                       @NotNull final SourceText text,
                                                       @NotNull final int @NotNull [] offsets) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(offsets, "offsets");
        return runSelection(snapshot, () -> {
            for (int index = 0; index < offsets.length; index++) {
                if ((index & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final int offset = offsets[index];
                if (offset < 0 || offset > text.length()) {
                    throw new IllegalArgumentException(
                            "selection offset " + offset + " is outside text length " + text.length());
                }
            }
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final ArrayList<SelectionChain> result = new ArrayList<>(offsets.length);
            for (int index = 0; index < offsets.length; index++) {
                if ((index & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                result.add(DefaultSelectionRanges.chain(
                        parsed.tree().root(), offsets[index], snapshot.cancellation()));
            }
            return List.copyOf(result);
        });
    }

    /**
     * Runs, validates and stably sorts the configured document-link provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @return immutable links sorted by range start and end
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the provider or its result violates
     *         the feature contract
     * @throws QueryException if syntax parsing fails
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentLink> links(@NotNull final Snapshot snapshot,
                                           @NotNull final HostEnvironment environment,
                                           @NotNull final FileId file,
                                           @NotNull final VfsPath path,
                                           @NotNull final SourceText text) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final DocumentLinkProvider provider = environment.features().linkProvider();
        if (provider == null) {
            return List.of();
        }
        return runProvider(snapshot, file, path, FeatureOperations.LINKS, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = context(snapshot, environment, file, path, text, parsed);
            final List<DocumentLink> provided;
            try {
                provided = Objects.requireNonNull(
                        environment.callUserCode(() -> provider.links(context)), "document-link provider result");
            } finally {
                context.close();
            }
            final ArrayList<DocumentLink> sorted = new ArrayList<>(List.copyOf(provided));
            for (int index = 0; index < sorted.size(); index++) {
                if ((index & POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final DocumentLink link = sorted.get(index);
                if (link.range().end() > text.length()) {
                    throw new IllegalArgumentException(
                            "document-link range ends beyond text length: " + link.range().end()
                                    + " > " + text.length());
                }
            }
            sorted.sort(FeatureRunner::compareLinks);
            return List.copyOf(sorted);
        });
    }

    /**
     * Runs one caller-supplied action with the feature context of a file.
     *
     * @param <T> the action's result type
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param action the action to run as user code of the host
     * @return the action's result, or {@code null} when the action returned {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if the action throws a runtime exception
     *         that is not a query exception
     * @throws QueryException if syntax parsing or a query read by the action fails
     * @since 0.2.0
     */
    @Nullable
    public static <T> T request(@NotNull final Snapshot snapshot,
                                @NotNull final HostEnvironment environment,
                                @NotNull final FileId file,
                                @NotNull final VfsPath path,
                                @NotNull final SourceText text,
                                @NotNull final Function<? super FeatureContext, ? extends T> action) {
        Objects.requireNonNull(action, "action");
        return call(snapshot, environment, file, path, text, FeatureOperations.REQUEST, action, result -> result);
    }

    /**
     * Calls user code once with a feature context and turns its answer into the result of the operation.
     *
     * <p>The context is dead before the answer is looked at, so that validation cannot depend on it. A failure of
     * either step carries the frame of the operation.
     *
     * @param <T> the type the user code returns
     * @param <R> the result type of the operation
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param operation the failure-frame operation
     * @param callback the user code to run
     * @param completion validates and converts the answer, which may be {@code null}; may return {@code null}
     * @return the converted answer
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if a step throws a runtime exception that
     *         is not a query exception
     * @throws QueryException if syntax parsing or a query read by the user code fails
     * @since 0.2.0
     */
    @Nullable
    static <T, R> R call(@NotNull final Snapshot snapshot,
                         @NotNull final HostEnvironment environment,
                         @NotNull final FileId file,
                         @NotNull final VfsPath path,
                         @NotNull final SourceText text,
                         @NotNull final QueryDef<FileId, ?> operation,
                         @NotNull final Function<? super FeatureContext, ? extends T> callback,
                         @NotNull final Function<? super T, ? extends R> completion) {
        Objects.requireNonNull(snapshot, "snapshot");
        return call(snapshot, new FeatureReads.OfSnapshot(snapshot), environment, file, path, text, operation,
                callback, completion);
    }

    /**
     * Calls user code like {@link #call(Snapshot, HostEnvironment, FileId, VfsPath, SourceText, QueryDef, Function,
     * Function)}, with a context that reads in a given way.
     *
     * @param <T> the type the user code returns
     * @param <R> the result type of the operation
     * @param snapshot the open per-call snapshot
     * @param reads the reads of the context, all through {@code snapshot}
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param operation the failure-frame operation
     * @param callback the user code to run
     * @param completion validates and converts the answer, which may be {@code null}; may return {@code null}
     * @return the converted answer
     * @throws NullPointerException if an argument is {@code null}
     * @throws QueryCancelledException if the request or its revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryFailedException if a step throws a runtime exception that
     *         is not a query exception
     * @throws QueryException if syntax parsing or a query read by the user code fails
     * @since 0.2.0
     */
    @Nullable
    static <T, R> R call(@NotNull final Snapshot snapshot,
                         @NotNull final FeatureReads reads,
                         @NotNull final HostEnvironment environment,
                         @NotNull final FileId file,
                         @NotNull final VfsPath path,
                         @NotNull final SourceText text,
                         @NotNull final QueryDef<FileId, ?> operation,
                         @NotNull final Function<? super FeatureContext, ? extends T> callback,
                         @NotNull final Function<? super T, ? extends R> completion) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final Optional<R> result = runProvider(snapshot, file, path, operation, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = context(reads, environment, file, path, text, parsed);
            final T answer;
            try {
                answer = environment.callUserCode(() -> callback.apply(context));
            } finally {
                context.close();
            }
            return Optional.ofNullable(completion.apply(answer));
        });
        return result.orElse(null);
    }

    /**
     * Creates a request context whose root unit matches the parsed source lineage.
     *
     * @param snapshot the open request snapshot
     * @param environment the host generation
     * @param file the requested file
     * @param path the canonical path
     * @param text the current text
     * @param parsed the current parse
     * @return a new active context
     */
    @NotNull
    static FeatureContextImpl context(@NotNull final Snapshot snapshot,
                                              @NotNull final HostEnvironment environment,
                                              @NotNull final FileId file,
                                              @NotNull final VfsPath path,
                                              @NotNull final SourceText text,
                                              @NotNull final ParsedFile parsed) {
        return context(new FeatureReads.OfSnapshot(snapshot), environment, file, path, text, parsed);
    }

    /**
     * Creates a request context that reads in a given way.
     *
     * @param reads the reads of the open request snapshot
     * @param environment the host generation
     * @param file the requested file
     * @param path the canonical path
     * @param text the current text
     * @param parsed the current parse
     * @return a new active context
     * @since 0.2.0
     */
    @NotNull
    static FeatureContextImpl context(@NotNull final FeatureReads reads,
                                      @NotNull final HostEnvironment environment,
                                      @NotNull final FileId file,
                                      @NotNull final VfsPath path,
                                      @NotNull final SourceText text,
                                      @NotNull final ParsedFile parsed) {
        final SourceUnit unit = environment.sources().addRoot(text, path.resource());
        return new FeatureContextImpl(reads, environment, file, path, text, parsed, unit);
    }

    /**
     * Extends a range request across intersecting semantic operations before syntactic classification.
     *
     * <p>Normalization considers both layers before filtering. Classifying the original smaller range would omit a
     * syntactic operation that must overpaint an intersecting semantic operation outside that range.
     *
     * @param range the client request range, or {@code null} for the whole file
     * @param semantic accepted semantic operations
     * @param cancellation request-and-revision cancellation
     * @return the original range when no semantic operation extends it, its covering extension, or {@code null}
     * @throws NullPointerException if {@code semantic} or {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is observed
     */
    @Nullable
    private static TextRange expandedSyntacticRange(@Nullable final TextRange range,
                                                    @NotNull final List<HighlightNormalizer.Painted> semantic,
                                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(semantic, "semantic");
        Objects.requireNonNull(cancellation, "cancellation");
        if (range == null) {
            return null;
        }
        int start = range.start();
        int end = range.end();
        for (int index = 0; index < semantic.size(); index++) {
            if ((index & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final HighlightNormalizer.Painted painted = semantic.get(index);
            if (painted.start() < range.end() && painted.end() > range.start()) {
                start = Math.min(start, painted.start());
                end = Math.max(end, painted.end());
            }
        }
        return start == range.start() && end == range.end() ? range : TextRange.of(start, end);
    }

    /**
     * Runs provider and framework work under feature-failure and cancellation mapping.
     *
     * @param <T> the non-null result type
     * @param snapshot the open request snapshot
     * @param file the requested file
     * @param path the requested path
     * @param operation the failure-frame operation
     * @param action the complete provider, validation and normalization action
     * @return the non-null action result
     */
    @NotNull
    static <T> T runProvider(@NotNull final Snapshot snapshot,
                                     @NotNull final FileId file,
                                     @NotNull final VfsPath path,
                                     @NotNull final QueryDef<FileId, ?> operation,
                                     @NotNull final Supplier<T> action) {
        try {
            return Objects.requireNonNull(action.get(), "feature result");
        } catch (final QueryException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            final CancelReason reason = snapshot.cancelReason();
            if (reason != null) {
                throw QueryCancelledException.of(reason);
            }
            throw FeatureOperations.failure(operation, file, path, exception);
        } catch (final RuntimeException exception) {
            throw FeatureOperations.failure(operation, file, path, exception);
        }
    }

    /**
     * Runs provider-free selection work while preserving invalid-offset failures.
     *
     * @param <T> the non-null result type
     * @param snapshot the open request snapshot
     * @param action the complete parse and selection action
     * @return the non-null action result
     */
    @NotNull
    private static <T> T runSelection(@NotNull final Snapshot snapshot, @NotNull final Supplier<T> action) {
        try {
            return Objects.requireNonNull(action.get(), "selection result");
        } catch (final QueryException exception) {
            throw exception;
        } catch (final CancelledException exception) {
            final CancelReason reason = snapshot.cancelReason();
            if (reason != null) {
                throw QueryCancelledException.of(reason);
            }
            throw exception;
        }
    }

    /**
     * Orders folding ranges by start ascending and end descending.
     *
     * @param left the first range
     * @param right the second range
     * @return the comparator result
     */
    private static int compareFolding(@NotNull final FoldingRange left, @NotNull final FoldingRange right) {
        final int start = Integer.compare(left.start(), right.start());
        return start != 0 ? start : Integer.compare(right.end(), left.end());
    }

    /**
     * Orders links by range start and end while leaving equal ranges stable.
     *
     * @param left the first link
     * @param right the second link
     * @return the comparator result
     */
    private static int compareLinks(@NotNull final DocumentLink left, @NotNull final DocumentLink right) {
        final int start = Integer.compare(left.range().start(), right.range().start());
        return start != 0 ? start : Integer.compare(left.range().end(), right.range().end());
    }
}
