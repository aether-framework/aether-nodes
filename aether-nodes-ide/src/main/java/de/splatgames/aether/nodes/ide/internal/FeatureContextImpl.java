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
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.IdeQueries;
import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Binds the public feature context to one active query or snapshot-backed provider call.
 *
 * <p>Every method first checks the provider-call lifetime. Settings, folder, text and nested query reads are tracked
 * through a running query or read untracked through one request snapshot. File, path, text, syntax and unit are the
 * fixed values used to enter the provider. The analysis handle is an untracked state snapshot for metadata-only
 * provider use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FeatureContextImpl implements FeatureContext {

    /**
     * Tracked query or untracked snapshot read mode.
     */
    @NotNull
    private final FeatureReads reads;

    /**
     * Owning host generation.
     */
    @NotNull
    private final HostEnvironment environment;

    /**
     * Current host-local file.
     */
    @NotNull
    private final FileId file;

    /**
     * Current canonical path.
     */
    @NotNull
    private final VfsPath path;

    /**
     * Current immutable text.
     */
    @NotNull
    private final SourceText text;

    /**
     * Current memoized parse.
     */
    @NotNull
    private final ParsedFile syntax;

    /**
     * Root unit shared with the syntax provider.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Tracked VFS resolver with the same lifetime.
     */
    @NotNull
    private final VfsResourceResolver resolver;

    /**
     * Whether the provider call is still active.
     */
    private volatile boolean active = true;

    /**
     * Creates a context for one active diagnostics or request provider call.
     *
     * @param reads the tracked-query or untracked-snapshot read mode
     * @param environment the owning host generation
     * @param file the current host-local file
     * @param path the current canonical path
     * @param text the current effective text
     * @param syntax the current memoized parse
     * @param unit the current root unit
     * @throws NullPointerException if an argument is {@code null}
     */
    FeatureContextImpl(@NotNull final FeatureReads reads, @NotNull final HostEnvironment environment,
                       @NotNull final FileId file, @NotNull final VfsPath path,
                       @NotNull final SourceText text, @NotNull final ParsedFile syntax,
                       @NotNull final SourceUnit unit) {
        this.reads = Objects.requireNonNull(reads, "reads");
        this.environment = Objects.requireNonNull(environment, "environment");
        this.file = Objects.requireNonNull(file, "file");
        this.path = Objects.requireNonNull(path, "path");
        this.text = Objects.requireNonNull(text, "text");
        this.syntax = Objects.requireNonNull(syntax, "syntax");
        this.unit = Objects.requireNonNull(unit, "unit");
        this.resolver = new VfsResourceResolver(reads, environment);
    }

    /**
     * Supplies an untracked current host handle for metadata-only provider access.
     *
     * @return a fresh untracked analysis handle
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public Analysis analysis() {
        this.ensureActive();
        return this.environment.currentAnalysis();
    }

    /**
     * Returns the limits of the owning host without creating an analysis handle.
     *
     * @return the configured host limits
     * @throws IllegalStateException if the provider call has ended
     * @since 0.2.0
     */
    @NotNull
    @Override
    public IdeLimits limits() {
        this.ensureActive();
        return this.environment.limits();
    }

    /**
     * Returns the checked host-local file.
     *
     * @return the current file id
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public FileId file() {
        this.ensureActive();
        return this.file;
    }

    /**
     * Returns the checked canonical path.
     *
     * @return the current VFS path
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public VfsPath path() {
        this.ensureActive();
        return this.path;
    }

    /**
     * Returns the effective current text.
     *
     * @return the tracked source text
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public SourceText text() {
        this.ensureActive();
        return this.text;
    }

    /**
     * Returns the tracked memoized parse.
     *
     * @return the current parsed file
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public ParsedFile syntax() {
        this.ensureActive();
        return this.syntax;
    }

    /**
     * Returns the root unit shared with the syntax provider.
     *
     * @return the current root unit
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public SourceUnit unit() {
        this.ensureActive();
        return this.unit;
    }

    /**
     * Maps a span through the current host source lineage.
     *
     * @param span the active-lineage span to map
     * @return the root or included file range, or {@code null} when unavailable
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @Nullable
    @Override
    public FileRange locate(@NotNull final Span span) {
        this.ensureActive();
        return SpanLocator.locate(Objects.requireNonNull(span, "span"), this.environment);
    }

    /**
     * Returns query or snapshot cancellation.
     *
     * @return the active request-and-revision cancellation token
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.ensureActive();
        return this.reads.cancellation();
    }

    /**
     * Returns the tracked VFS resolver.
     *
     * @return the resolver sharing this context lifetime
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public ResourceResolver resolver() {
        this.ensureActive();
        return this.resolver;
    }

    /**
     * Reads current settings through the active query or snapshot.
     *
     * @return the immutable workspace settings
     * @throws IllegalStateException if the provider call has ended
     */
    @NotNull
    @Override
    public IdeSettings settings() {
        this.ensureActive();
        return this.reads.settings();
    }

    /**
     * Reads text and tree of another file through the active query or snapshot.
     *
     * @param file the registered file
     * @return the parsed file, or {@code null} without a text that is served to the language
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if the file is unknown
     * @throws IllegalStateException if the provider call has ended
     * @since 0.2.0
     */
    @Nullable
    @Override
    public ParsedFile syntax(@NotNull final FileId file) {
        this.ensureActive();
        Objects.requireNonNull(file, "file");
        if (this.environment.registry().path(file) == null) {
            throw new IllegalArgumentException("unknown file " + file);
        }
        final FileTexts.CurrentText current = this.reads.text(this.environment, file);
        return current == null || current.text().length() > this.environment.limits().maxDocumentLength()
                ? null : this.reads.get(IdeQueries.PARSE, file);
    }

    /**
     * Reads the workspace folders through the active query or snapshot.
     *
     * @return the immutable workspace folders
     * @throws IllegalStateException if the provider call has ended
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<VfsPath> folders() {
        this.ensureActive();
        return this.reads.folders();
    }

    /**
     * Reads a nested query through the active query or snapshot.
     *
     * @param <K> the query key type
     * @param <V> the query result type
     * @param query the query definition
     * @param key the non-null query key
     * @return the non-null nested result
     * @throws NullPointerException if {@code query} or {@code key} is {@code null}
     * @throws IllegalStateException if the provider call has ended
     */
    @ApiStatus.Experimental
    @NotNull
    @Override
    public <K, V> V query(@NotNull final QueryDef<K, V> query, @NotNull final K key) {
        this.ensureActive();
        return this.reads.get(Objects.requireNonNull(query, "query"), Objects.requireNonNull(key, "key"));
    }

    /**
     * Invalidates the context and resolver after the provider returns.
     */
    void close() {
        this.active = false;
        this.resolver.close();
    }

    /**
     * Rejects every use after the provider call.
     *
     * @throws IllegalStateException if the provider call has ended
     */
    private void ensureActive() {
        if (!this.active) {
            throw new IllegalStateException("the feature context is no longer active");
        }
    }
}
