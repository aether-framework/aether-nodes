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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.lsp.LspCodes;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.document.LspContentChange;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidChangeParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidCloseParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspDidOpenParams;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks open editor overlays and translates ordered synchronization notifications into IDE workspace changes.
 *
 * <p>Writes are confined to the endpoint dispatcher. Request threads may concurrently read retained client URI
 * spellings and open-document snapshots through concurrent maps. Every content change is interpreted against the
 * intermediate text produced by preceding changes in the same notification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DocumentStore {

    /**
     * Open overlays by canonical path.
     */
    @NotNull
    private final ConcurrentHashMap<VfsPath, OpenDocument> open = new ConcurrentHashMap<>();

    /**
     * Last client URI spelling from didOpen, retained after close.
     */
    @NotNull
    private final ConcurrentHashMap<VfsPath, String> clientUris = new ConcurrentHashMap<>();

    /**
     * Diagnostic reporting callback.
     */
    @NotNull
    private final Reporter reporter;

    /**
     * States of the open documents; every open, change and close replaces the whole immutable map.
     *
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    private volatile Map<VfsPath, OpenDocument> snapshot = Map.of();

    /**
     * Creates an empty store.
     *
     * @param reporter callback receiving synchronization diagnostics
     * @throws NullPointerException if {@code reporter} is {@code null}
     */
    public DocumentStore(@NotNull final Reporter reporter) {
        this.reporter = Objects.requireNonNull(reporter, "reporter");
    }

    /**
     * Opens or replaces one editor overlay.
     *
     * @param params decoded open parameters
     * @return overlay workspace change, or {@code null} for an invalid URI
     * @throws NullPointerException if {@code params} is {@code null}
     */
    @Nullable
    public WorkspaceChange open(@NotNull final LspDidOpenParams params) {
        Objects.requireNonNull(params, "params");
        final String uri = params.textDocument().uri();
        final VfsPath path = this.path(uri);
        if (path == null) {
            return null;
        }
        final SourceText text = SourceText.of(path.value(), params.textDocument().text());
        final OpenDocument document = new OpenDocument(
                uri, params.textDocument().languageId(), params.textDocument().version(), text);
        this.open.put(path, document);
        this.recordState(path, document);
        this.clientUris.put(path, uri);
        return WorkspaceChange.builder().setOverlay(path, text.asString(), List.of()).build();
    }

    /**
     * Applies every incremental or whole-document change in notification order.
     *
     * @param params decoded change parameters
     * @return overlay workspace change, or {@code null} when ignored or containing no content changes
     * @throws NullPointerException if {@code params} is {@code null}
     */
    @Nullable
    public WorkspaceChange change(@NotNull final LspDidChangeParams params) {
        final ChangeResult result = this.changeResult(params);
        return result == null ? null : result.change();
    }

    /**
     * Applies changes and retains the sequential replacement metadata for package tests.
     *
     * <p>Each content change is interpreted against the preceding intermediate text, so the work is proportional to the
     * sum of those intermediate text lengths rather than just the notification's byte length. The transport accepts one
     * bounded frame. The atomic notification cannot be cancelled without leaving the editor and overlay out of sync.
     *
     * @param params decoded change parameters
     * @return translated workspace change and its sequential replacements, or {@code null} when ignored or empty
     * @throws NullPointerException if {@code params} is {@code null}
     */
    @Nullable
    ChangeResult changeResult(@NotNull final LspDidChangeParams params) {
        Objects.requireNonNull(params, "params");
        final String uri = params.textDocument().uri();
        final VfsPath path = this.path(uri);
        if (path == null) {
            return null;
        }
        final OpenDocument previous = this.open.get(path);
        if (previous == null) {
            this.reporter.report(LspCodes.DOCUMENT_NOT_OPEN, Arg.path("uri", ClientChannel.bounded(uri)));
            return null;
        }
        SourceText current = previous.text();
        final List<TextReplacement> replacements = new ArrayList<>(params.contentChanges().size());
        boolean clamped = false;
        for (final LspContentChange change : params.contentChanges()) {
            final TextRange range;
            if (change.range() == null) {
                range = TextRange.of(0, current.length());
            } else {
                final PositionConverter converter = PositionConverter.of(current);
                final int start = converter.toOffset(change.range().start());
                final int end = converter.toOffset(change.range().end());
                clamped |= converter.isPastEnd(change.range().start())
                        || converter.isPastEnd(change.range().end())
                        || end < start;
                range = TextRange.of(start, Math.max(start, end));
            }
            final String oldText = current.asString();
            final int capacity = oldText.length() - range.length() + change.text().length();
            final StringBuilder changed = new StringBuilder(Math.max(0, capacity));
            changed.append(oldText, 0, range.start());
            changed.append(change.text());
            changed.append(oldText, range.end(), oldText.length());
            current = SourceText.of(path.value(), changed.toString());
            replacements.add(new TextReplacement(range, change.text()));
        }
        if (clamped) {
            this.reporter.report(LspCodes.RANGE_CLAMPED, Arg.path("uri", ClientChannel.bounded(uri)));
        }
        final int version = params.textDocument().version();
        if (version <= previous.version()) {
            this.reporter.report(LspCodes.VERSION_NOT_NEWER,
                    Arg.number("version", version),
                    Arg.path("uri", ClientChannel.bounded(uri)),
                    Arg.number("current", previous.version()));
        }
        final OpenDocument document = new OpenDocument(previous.uri(), previous.languageId(), version, current);
        this.open.put(path, document);
        this.recordState(path, document);
        if (replacements.isEmpty()) {
            return null;
        }
        final WorkspaceChange change = WorkspaceChange.builder()
                .setOverlay(path, current.asString(), replacements)
                .build();
        return new ChangeResult(change, replacements);
    }

    /**
     * Closes one editor overlay and invalidates any memoized disk content.
     *
     * @param params decoded close parameters
     * @return remove-overlay and disk-change operations, or {@code null} when ignored
     * @throws NullPointerException if {@code params} is {@code null}
     */
    @Nullable
    public WorkspaceChange close(@NotNull final LspDidCloseParams params) {
        Objects.requireNonNull(params, "params");
        final String uri = params.textDocument().uri();
        final VfsPath path = this.path(uri);
        if (path == null) {
            return null;
        }
        if (this.open.remove(path) == null) {
            this.reporter.report(LspCodes.DOCUMENT_NOT_OPEN, Arg.path("uri", ClientChannel.bounded(uri)));
            return null;
        }
        this.recordState(path, null);
        return WorkspaceChange.builder().removeOverlay(path).diskChanged(path).build();
    }

    /**
     * Returns the last URI spelling used to open a canonical path.
     *
     * @param path canonical path
     * @return client URI spelling, or {@code null} when the path was never opened
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public String uriOf(@NotNull final VfsPath path) {
        return this.clientUris.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the current open-document snapshot.
     *
     * @param path canonical path
     * @return open document, or {@code null} when closed or unknown
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public OpenDocument find(@NotNull final VfsPath path) {
        return this.open.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the states of all open documents as one consistent, immutable map.
     *
     * <p>A request keeps the map of the moment it was accepted. Reading {@link #find(VfsPath)} later, on the thread of
     * the request, could pair an answer for the old text with the version of a newer one. Every open and change creates
     * a new state, so a state that is still the same object has seen neither since.
     *
     * @return states by canonical path; the map never changes
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public Map<VfsPath, OpenDocument> openDocuments() {
        return this.snapshot;
    }

    /**
     * Returns a deterministically sorted snapshot of currently open paths.
     *
     * <p>Concurrent opens and closes may appear before or after the snapshot boundary. The returned list is detached
     * from the store and sorted by {@link VfsPath#value()}.
     *
     * @return an unmodifiable path snapshot in ascending canonical spelling order
     */
    @NotNull
    @Unmodifiable
    public List<VfsPath> openPaths() {
        final ArrayList<VfsPath> paths = new ArrayList<>(this.open.keySet());
        paths.sort(java.util.Comparator.comparing(VfsPath::value));
        return List.copyOf(paths);
    }

    /**
     * Returns the number of open overlays.
     *
     * @return current open-document count
     */
    public int openCount() {
        return this.open.size();
    }

    /**
     * Replaces the state map after one document changed; only the dispatcher calls this.
     *
     * @param path canonical path
     * @param document new state, or {@code null} for a closed document
     * @since 0.2.0
     */
    private void recordState(@NotNull final VfsPath path, @Nullable final OpenDocument document) {
        final Map<VfsPath, OpenDocument> next = new HashMap<>(this.snapshot);
        if (document == null) {
            next.remove(path);
        } else {
            next.put(path, document);
        }
        this.snapshot = Map.copyOf(next);
    }

    /**
     * Canonicalizes a client URI and reports invalid input instead of throwing.
     *
     * @param uri client URI
     * @return canonical path, or {@code null} when invalid
     */
    @Nullable
    private VfsPath path(@NotNull final String uri) {
        try {
            return DocumentUris.toPath(uri);
        } catch (final IllegalArgumentException failure) {
            this.reporter.report(LspCodes.INVALID_URI, Arg.path("uri", ClientChannel.bounded(uri)));
            return null;
        }
    }

    /**
     * Exposes the sequential replacements used to construct one overlay workspace change.
     *
     * <p>The package-private result exists so synchronization tests can verify the metadata consumed by incremental
     * relexing without exposing IDE-internal workspace operations through the public LSP API.
     *
     * @param change complete overlay workspace change
     * @param replacements replacements in the order interpreted by the client notification
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ChangeResult(@NotNull WorkspaceChange change,
                        @NotNull List<@NotNull TextReplacement> replacements) {

        /**
         * Copies immutable result components.
         *
         * @throws NullPointerException if {@code change}, {@code replacements}, or a replacement is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        ChangeResult {
            Objects.requireNonNull(change, "change");
            replacements = List.copyOf(Objects.requireNonNull(replacements, "replacements"));
        }
    }

    /**
     * Captures one open overlay.
     *
     * @param uri exact client URI from the most recent open
     * @param languageId exact language identifier
     * @param version most recently applied version
     * @param text complete current source text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenDocument(@NotNull String uri, @NotNull String languageId, int version, @NotNull SourceText text) {

        /**
         * Rejects missing immutable components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OpenDocument {
            Objects.requireNonNull(uri, "uri");
            Objects.requireNonNull(languageId, "languageId");
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * Receives one synchronization diagnostic with already selected message arguments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Reporter {

        /**
         * Reports one synchronization diagnostic.
         *
         * @param code diagnostic code
         * @param args exact message arguments
         */
        void report(@NotNull final LspCodes code, @NotNull final Arg @NotNull ... args);
    }
}
