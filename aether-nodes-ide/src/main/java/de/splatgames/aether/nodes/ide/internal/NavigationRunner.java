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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.navigation.DefinitionProvider;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.query.Snapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Runs hover, definition, reference and document-highlight providers under one already-open analysis snapshot.
 *
 * <p>Provider callbacks use bounded-lifetime contexts. Every returned range is validated against text from the same
 * snapshot before the result escapes, and provider contract violations receive the corresponding feature frame.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NavigationRunner {

    /**
     * Prevents construction of the static request runner.
     */
    private NavigationRunner() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs and validates the configured hover provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @return validated hover information, or {@code null} when no provider or hover applies
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @Nullable
    public static Hover hover(@NotNull final Snapshot snapshot,
                              @NotNull final HostEnvironment environment,
                              @NotNull final FileId file,
                              @NotNull final VfsPath path,
                              @NotNull final SourceText text,
                              final int offset) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final HoverProvider provider = environment.features().hoverProvider();
        if (provider == null) {
            return null;
        }
        final Optional<Hover> result = FeatureRunner.runProvider(
                snapshot, file, path, FeatureOperations.HOVER, () -> {
                    final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
                    final FeatureContextImpl context = FeatureRunner.context(
                            snapshot, environment, file, path, text, parsed);
                    final Hover provided;
                    try {
                        provided = environment.callUserCode(() -> provider.hover(context, offset));
                    } finally {
                        context.close();
                    }
                    if (provided != null && provided.range().end() > text.length()) {
                        throw new IllegalArgumentException(
                                "hover range ends beyond text length: " + provided.range().end()
                                        + " > " + text.length());
                    }
                    return Optional.ofNullable(provided);
                });
        return result.orElse(null);
    }

    /**
     * Runs, validates and deduplicates the configured definition provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @return immutable definition targets in provider order with first duplicates retained
     * @throws NullPointerException if a reference argument or provider result element is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing, loading or the provider fails
     */
    @NotNull
    @Unmodifiable
    public static List<NavigationTarget> definition(@NotNull final Snapshot snapshot,
                                                    @NotNull final HostEnvironment environment,
                                                    @NotNull final FileId file,
                                                    @NotNull final VfsPath path,
                                                    @NotNull final SourceText text,
                                                    final int offset) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final DefinitionProvider provider = environment.features().definitionProvider();
        if (provider == null) {
            return List.of();
        }
        return FeatureRunner.runProvider(snapshot, file, path, FeatureOperations.DEFINITION, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = FeatureRunner.context(snapshot, environment, file, path, text, parsed);
            final List<NavigationTarget> provided;
            try {
                provided = List.copyOf(Objects.requireNonNull(
                        environment.callUserCode(() -> provider.definition(context, offset)),
                        "definition provider result"));
            } finally {
                context.close();
            }
            final TargetCheck check = new TargetCheck(snapshot, environment, file, path, text);
            final Set<NavigationTarget> seen = new HashSet<>();
            final ArrayList<NavigationTarget> result = new ArrayList<>(provided.size());
            for (int index = 0; index < provided.size(); index++) {
                if ((index & FeatureRunner.POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final NavigationTarget target = provided.get(index);
                check.range(target.file(), target.fullRange());
                if (seen.add(target)) {
                    result.add(target);
                }
            }
            return List.copyOf(result);
        });
    }

    /**
     * Runs, validates, sorts and deduplicates the configured references provider.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @param includeDeclaration whether the provider includes the declaration
     * @return immutable references sorted by path, start and end without exact duplicates
     * @throws NullPointerException if a reference argument or provider result element is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing, loading or the provider fails
     */
    @NotNull
    @Unmodifiable
    public static List<FileRange> references(@NotNull final Snapshot snapshot,
                                             @NotNull final HostEnvironment environment,
                                             @NotNull final FileId file,
                                             @NotNull final VfsPath path,
                                             @NotNull final SourceText text,
                                             final int offset,
                                             final boolean includeDeclaration) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final ReferencesProvider provider = environment.features().referencesProvider();
        if (provider == null) {
            return List.of();
        }
        return FeatureRunner.runProvider(snapshot, file, path, FeatureOperations.REFERENCES, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = FeatureRunner.context(snapshot, environment, file, path, text, parsed);
            final ArrayList<FileRange> sorted;
            try {
                final List<FileRange> provided = List.copyOf(Objects.requireNonNull(
                        environment.callUserCode(() ->
                                provider.references(context, offset, includeDeclaration)),
                        "references provider result"));
                sorted = new ArrayList<>(provided);
            } finally {
                context.close();
            }
            final TargetCheck check = new TargetCheck(snapshot, environment, file, path, text);
            for (int index = 0; index < sorted.size(); index++) {
                if ((index & FeatureRunner.POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final FileRange reference = sorted.get(index);
                check.range(reference.file(), reference.range());
            }
            sorted.sort(Comparator
                    .comparing((final FileRange range) -> check.path(range.file()).value())
                    .thenComparingInt(range -> range.range().start())
                    .thenComparingInt(range -> range.range().end()));
            final ArrayList<FileRange> result = new ArrayList<>(sorted.size());
            FileRange previous = null;
            for (int index = 0; index < sorted.size(); index++) {
                if ((index & FeatureRunner.POLL_MASK) == 0) {
                    snapshot.cancellation().checkCancelled();
                }
                final FileRange current = sorted.get(index);
                if (!current.equals(previous)) {
                    result.add(current);
                    previous = current;
                }
            }
            return List.copyOf(result);
        });
    }

    /**
     * Runs the registered document-highlight provider, or derives highlights from the references provider, and
     * normalizes the result.
     *
     * <p>A registered highlight provider wins. Without one, the references provider is asked with the declaration
     * included and runs in full; ranges in other registered files are dropped and no file is loaded by the host, and
     * each remaining range becomes a
     * {@link de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind#TEXT} highlight. A range in an
     * unregistered file fails the request. Both paths report
     * failures under the document-highlight frame, because the client asked for highlights and not for references.
     *
     * @param snapshot the open per-call snapshot
     * @param environment the owning host generation
     * @param file the requested file
     * @param path the requested canonical path
     * @param text the current source text
     * @param offset the validated current-text offset
     * @return immutable highlights sorted by start and end, one per range
     * @throws NullPointerException if a reference argument or provider result element is {@code null}
     * @throws de.splatgames.aether.nodes.query.QueryCancelledException if the request or revision is cancelled
     * @throws de.splatgames.aether.nodes.pipeline.query.QueryException if parsing or the provider fails
     */
    @NotNull
    @Unmodifiable
    public static List<DocumentHighlight> documentHighlights(@NotNull final Snapshot snapshot,
                                                             @NotNull final HostEnvironment environment,
                                                             @NotNull final FileId file,
                                                             @NotNull final VfsPath path,
                                                             @NotNull final SourceText text,
                                                             final int offset) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        final DocumentHighlightProvider provider = environment.features().documentHighlightProvider();
        final ReferencesProvider references = environment.features().referencesProvider();
        if (provider == null && references == null) {
            return List.of();
        }
        return FeatureRunner.runProvider(snapshot, file, path, FeatureOperations.DOCUMENT_HIGHLIGHTS, () -> {
            final ParsedFile parsed = snapshot.get(IdeQueries.PARSE, file);
            final FeatureContextImpl context = FeatureRunner.context(snapshot, environment, file, path, text, parsed);
            final List<DocumentHighlight> provided;
            try {
                if (provider != null) {
                    provided = List.copyOf(Objects.requireNonNull(
                            environment.callUserCode(() -> provider.documentHighlights(context, offset)),
                            "document highlight provider result"));
                } else {
                    final ReferencesProvider derived = Objects.requireNonNull(references, "references");
                    provided = sameFile(snapshot, environment, file, List.copyOf(Objects.requireNonNull(
                            environment.callUserCode(() -> derived.references(context, offset, true)),
                            "references provider result")));
                }
            } finally {
                context.close();
            }
            return normalizeHighlights(snapshot, text, provided);
        });
    }

    /**
     * Keeps the references in the requested file as textual highlights. References into other registered files are
     * dropped without loading them; a reference into an unregistered file is a provider error.
     *
     * @param snapshot the open request snapshot, polled for cancellation
     * @param environment the owning host generation holding the file registry
     * @param file the requested file
     * @param references the references provider's result with the declaration included
     * @return mutable textual highlights in reference order
     * @throws IllegalArgumentException if a reference names a file that is not registered
     */
    @NotNull
    private static List<DocumentHighlight> sameFile(@NotNull final Snapshot snapshot,
                                                    @NotNull final HostEnvironment environment,
                                                    @NotNull final FileId file,
                                                    @NotNull final List<FileRange> references) {
        final ArrayList<DocumentHighlight> result = new ArrayList<>(references.size());
        for (int index = 0; index < references.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            final FileRange reference = references.get(index);
            if (reference.file().equals(file)) {
                result.add(DocumentHighlight.text(reference.range()));
            } else if (environment.registry().path(reference.file()) == null) {
                throw new IllegalArgumentException(
                        "document highlight reference names unknown file " + reference.file());
            }
        }
        return result;
    }

    /**
     * Validates, sorts and merges highlights so that each range appears once with its most specific kind.
     *
     * @param snapshot the open request snapshot, polled for cancellation
     * @param text the current source text every range must fit
     * @param provided the highlights in provider order
     * @return immutable highlights sorted by start and end
     * @throws IllegalArgumentException if a range ends beyond the text
     */
    @NotNull
    @Unmodifiable
    private static List<DocumentHighlight> normalizeHighlights(@NotNull final Snapshot snapshot,
                                                               @NotNull final SourceText text,
                                                               @NotNull final List<DocumentHighlight> provided) {
        final ArrayList<DocumentHighlight> sorted = new ArrayList<>(provided);
        for (int index = 0; index < sorted.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            final TextRange range = sorted.get(index).range();
            if (range.end() > text.length()) {
                throw new IllegalArgumentException(
                        "document highlight [" + range.start() + ", " + range.end()
                                + ") ends beyond text length " + text.length());
            }
        }
        sorted.sort(Comparator
                .comparingInt((final DocumentHighlight highlight) -> highlight.range().start())
                .thenComparingInt(highlight -> highlight.range().end())
                .thenComparing(DocumentHighlight::kind, Comparator.reverseOrder()));
        final ArrayList<DocumentHighlight> result = new ArrayList<>(sorted.size());
        TextRange previous = null;
        for (int index = 0; index < sorted.size(); index++) {
            if ((index & FeatureRunner.POLL_MASK) == 0) {
                snapshot.cancellation().checkCancelled();
            }
            final DocumentHighlight current = sorted.get(index);
            if (!current.range().equals(previous)) {
                result.add(current);
                previous = current.range();
            }
        }
        return List.copyOf(result);
    }

    /**
     * Caches same-snapshot target paths and text lengths while one result is validated.
     *
     * <p>A target-file loader failure escapes to the enclosing request runner, which reports it under the requesting
     * feature and file rather than inventing a separate target-file request frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TargetCheck {

        /**
         * Open request snapshot used to load other target files.
         */
        @NotNull
        private final Snapshot snapshot;

        /**
         * Host generation owning the registry and file inputs.
         */
        @NotNull
        private final HostEnvironment environment;

        /**
         * Cached canonical paths by validated target file.
         */
        @NotNull
        private final Map<FileId, VfsPath> paths = new HashMap<>();

        /**
         * Cached current text lengths by validated target file.
         */
        @NotNull
        private final Map<FileId, Integer> lengths = new HashMap<>();

        /**
         * Seeds caches with the requested file already read by the public operation.
         *
         * @param snapshot the open request snapshot
         * @param environment the owning host generation
         * @param file the requested file
         * @param path its canonical path
         * @param text its current text
         */
        private TargetCheck(@NotNull final Snapshot snapshot,
                            @NotNull final HostEnvironment environment,
                            @NotNull final FileId file,
                            @NotNull final VfsPath path,
                            @NotNull final SourceText text) {
            this.snapshot = snapshot;
            this.environment = environment;
            this.paths.put(file, path);
            this.lengths.put(file, text.length());
        }

        /**
         * Validates that a target range fits current text in a known file.
         *
         * @param file the target file
         * @param range the target range
         * @throws IllegalArgumentException if the file is unknown, has no text or the range exceeds its text
         */
        private void range(@NotNull final FileId file, @NotNull final TextRange range) {
            final VfsPath path = this.path(file);
            final int length = this.length(file, path);
            if (range.end() > length) {
                throw new IllegalArgumentException(
                        "navigation target [" + range.start() + ", " + range.end()
                                + ") ends beyond text length " + length + " of "
                                + FeatureOperations.bounded(path.value()));
            }
        }

        /**
         * Returns and caches a registered target path.
         *
         * @param file the target file
         * @return its canonical path
         * @throws IllegalArgumentException if the file is unknown
         */
        @NotNull
        private VfsPath path(@NotNull final FileId file) {
            final VfsPath cached = this.paths.get(file);
            if (cached != null) {
                return cached;
            }
            final VfsPath path = this.environment.registry().path(file);
            if (path == null) {
                throw new IllegalArgumentException("navigation target names unknown file " + file);
            }
            this.paths.put(file, path);
            return path;
        }

        /**
         * Returns and caches the target file's same-snapshot text length.
         *
         * @param file the target file
         * @param path its validated canonical path
         * @return the current text length
         * @throws IllegalArgumentException if the target has no text
         */
        private int length(@NotNull final FileId file, @NotNull final VfsPath path) {
            final Integer cached = this.lengths.get(file);
            if (cached != null) {
                return cached;
            }
            final FileTexts.CurrentText current = FileTexts.read(this.snapshot, this.environment, file);
            if (current == null) {
                throw new IllegalArgumentException(
                        "navigation target file " + FeatureOperations.bounded(path.value()) + " has no text");
            }
            final int length = current.text().length();
            this.lengths.put(file, length);
            return length;
        }
    }
}
