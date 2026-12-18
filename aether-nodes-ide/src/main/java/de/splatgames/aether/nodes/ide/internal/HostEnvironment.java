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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileLoader;
import de.splatgames.aether.nodes.ide.IdeLimits;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.LoadedFile;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Owns all generation-local state reached by static IDE query and input definitions.
 *
 * <p>An instance has identity equality and belongs to exactly one incremental engine generation. The file registry and
 * callback marker are host-wide and survive lineage resets; source units, edit hints, token cache and verification
 * count start fresh with every generation.
 *
 * <h2>Thread safety</h2>
 * Immutable references are safely published with the engine. Performance caches are concurrent. The callback marker is
 * thread-local and records only misuse boundaries, never query dependencies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class HostEnvironment {

    /**
     * Registered language capabilities.
     */
    @NotNull
    private final LanguageFeatures features;

    /**
     * Finite host limits.
     */
    @NotNull
    private final IdeLimits limits;

    /**
     * Lazy disk loader.
     */
    @NotNull
    private final FileLoader loader;

    /**
     * Host-lifetime file registry.
     */
    @NotNull
    private final FileRegistry registry;

    /**
     * Generation-local source lineage.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Host lifetime cancellation.
     */
    @NotNull
    private final Cancellation lifetime;

    /**
     * Zero-based engine generation.
     */
    private final int generation;

    /**
     * Valid incremental edit hints keyed by open file.
     */
    @NotNull
    private final ConcurrentHashMap<FileId, OverlayEdit> edits = new ConcurrentHashMap<>();

    /**
     * Latest overlay tokenizations used only as relex candidates.
     */
    @NotNull
    private final ConcurrentHashMap<FileId, TokenState> tokenCache = new ConcurrentHashMap<>();

    /**
     * Count of successful incremental results considered for verification.
     */
    @NotNull
    private final AtomicLong relexCount = new AtomicLong();

    /**
     * Supplies an untracked analysis handle for the host state current during a feature call.
     */
    @NotNull
    private final Supplier<Analysis> currentAnalysis;

    /**
     * Host-wide depth of framework calls into user providers on each thread.
     */
    @NotNull
    private final ThreadLocal<Integer> callbackDepth;

    /**
     * Creates one generation environment.
     *
     * @param features the registered language capabilities
     * @param limits the finite host limits
     * @param loader the lazy disk loader
     * @param registry the host-lifetime file registry
     * @param sources the fresh generation lineage
     * @param lifetime the host lifetime cancellation token
     * @param generation the non-negative generation number
     * @param currentAnalysis supplier of a current host analysis handle
     * @param callbackDepth host-wide callback depth marker
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code generation} is negative
     */
    public HostEnvironment(@NotNull final LanguageFeatures features, @NotNull final IdeLimits limits,
                           @NotNull final FileLoader loader, @NotNull final FileRegistry registry,
                           @NotNull final SourceMap sources, @NotNull final Cancellation lifetime,
                           final int generation, @NotNull final Supplier<Analysis> currentAnalysis,
                           @NotNull final ThreadLocal<Integer> callbackDepth) {
        this.features = Objects.requireNonNull(features, "features");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.loader = Objects.requireNonNull(loader, "loader");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        if (generation < 0) {
            throw new IllegalArgumentException("generation must be non-negative: " + generation);
        }
        this.generation = generation;
        this.currentAnalysis = Objects.requireNonNull(currentAnalysis, "currentAnalysis");
        this.callbackDepth = Objects.requireNonNull(callbackDepth, "callbackDepth");
    }

    /**
     * Returns registered language capabilities.
     *
     * @return the immutable host configuration
     */
    @NotNull
    public LanguageFeatures features() {
        return this.features;
    }

    /**
     * Returns finite host limits.
     *
     * @return the immutable limit configuration
     */
    @NotNull
    public IdeLimits limits() {
        return this.limits;
    }

    /**
     * Returns the host-lifetime file registry.
     *
     * @return the shared registry
     */
    @NotNull
    public FileRegistry registry() {
        return this.registry;
    }

    /**
     * Returns the generation-local source lineage.
     *
     * @return the mutable append-and-sweep source map
     */
    @NotNull
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the host lifetime cancellation token.
     *
     * @return cancellation triggered by host close
     */
    @NotNull
    public Cancellation lifetime() {
        return this.lifetime;
    }

    /**
     * Returns the zero-based engine generation.
     *
     * @return the generation number
     */
    public int generation() {
        return this.generation;
    }

    /**
     * Returns validated incremental edit hints.
     *
     * @return the concurrent generation-local edit map
     */
    @NotNull
    public ConcurrentHashMap<FileId, OverlayEdit> edits() {
        return this.edits;
    }

    /**
     * Returns prior overlay tokenizations.
     *
     * @return the concurrent generation-local performance cache
     */
    @NotNull
    public ConcurrentHashMap<FileId, TokenState> tokenCache() {
        return this.tokenCache;
    }

    /**
     * Returns the verification cadence counter.
     *
     * @return the generation-local atomic counter
     */
    @NotNull
    public AtomicLong relexCount() {
        return this.relexCount;
    }

    /**
     * Supplies an untracked analysis handle for current host state.
     *
     * @return a fresh untracked current analysis handle
     */
    @NotNull
    public Analysis currentAnalysis() {
        return this.currentAnalysis.get();
    }

    /**
     * Reports whether the current thread is executing user code for this host.
     *
     * @return {@code true} while a provider, loader or lexer call is active
     */
    public boolean inUserCode() {
        return this.callbackDepth.get() > 0;
    }

    /**
     * Runs a void user callback with balanced thread-marker depth.
     *
     * @param callback the callback to invoke
     * @throws NullPointerException if {@code callback} is {@code null}
     */
    void runUserCode(@NotNull final Runnable callback) {
        Objects.requireNonNull(callback, "callback");
        this.enterUserCode();
        try {
            callback.run();
        } finally {
            this.leaveUserCode();
        }
    }

    /**
     * Runs a value-returning user callback with balanced thread-marker depth.
     *
     * @param <T> the callback result type
     * @param callback the callback to invoke
     * @return the callback result, which may be {@code null} when the user contract is validated by the caller
     * @throws NullPointerException if {@code callback} is {@code null}
     */
    @Nullable
    <T> T callUserCode(@NotNull final Supplier<T> callback) {
        Objects.requireNonNull(callback, "callback");
        this.enterUserCode();
        try {
            return callback.get();
        } finally {
            this.leaveUserCode();
        }
    }

    /**
     * Increments the current thread's callback nesting depth.
     */
    private void enterUserCode() {
        this.callbackDepth.set(this.callbackDepth.get() + 1);
    }

    /**
     * Removes or decrements the current thread's callback nesting depth.
     */
    private void leaveUserCode() {
        final int depth = this.callbackDepth.get() - 1;
        if (depth == 0) {
            this.callbackDepth.remove();
        } else {
            this.callbackDepth.set(depth);
        }
    }

    /**
     * Loads and path-renames one disk text through the user callback boundary.
     *
     * @param file the registered file to load
     * @return the renamed loaded file, or {@code null} when the loader reports absence
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} is unknown to the registry
     */
    @Nullable
    public LoadedFile loadDisk(@NotNull final FileId file) {
        Objects.requireNonNull(file, "file");
        final VfsPath path = this.registry.path(file);
        if (path == null) {
            throw new IllegalArgumentException("unknown file " + file);
        }
        this.enterUserCode();
        final LoadedFile loaded;
        try {
            loaded = this.loader.load(path, this.lifetime);
        } finally {
            this.leaveUserCode();
        }
        if (loaded == null || loaded.text().name().equals(path.value())) {
            return loaded;
        }
        final SourceText renamed = SourceText.of(
                path.value(), loaded.text().asString(), loaded.text().bomLength());
        return new LoadedFile(renamed, loaded.loadDiagnostics());
    }

    /**
     * Returns a bounded generation summary.
     *
     * @return generation number and current cache sizes
     */
    @NotNull
    @Override
    public String toString() {
        return "HostEnvironment[generation=" + this.generation + ", edits=" + this.edits.size()
                + ", tokenCache=" + this.tokenCache.size() + "]";
    }
}
