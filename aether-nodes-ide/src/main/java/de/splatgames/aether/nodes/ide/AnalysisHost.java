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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.internal.DiskKey;
import de.splatgames.aether.nodes.ide.internal.FileRegistry;
import de.splatgames.aether.nodes.ide.internal.HostEnvironment;
import de.splatgames.aether.nodes.ide.internal.HostInputs;
import de.splatgames.aether.nodes.ide.internal.OverlayEdit;
import de.splatgames.aether.nodes.ide.relex.TextDelta;
import de.splatgames.aether.nodes.query.Durability;
import de.splatgames.aether.nodes.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a protocol-independent incremental analysis workspace and virtual file system.
 *
 * <p>A host serves one {@link LanguageFeatures} registration. {@link #apply(WorkspaceChange)} is the single writer:
 * writes cancel older analysis computations, wait for their per-call snapshots, atomically update tracked inputs and
 * sweep obsolete source units. {@link #snapshot()} returns a cheap immutable handle but opens no engine snapshot
 * until a computing method runs.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=ideHostQuickStart :
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .fileExtensions("tiny")
 *         .syntax((text, sources, unit, diagnostics, cancellation) ->
 *                 new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation)))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final VfsPath path = VfsPath.of("mem:///a.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a + + b", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return analysis.diagnostics(file, Cancellation.NONE).stream()
 *             .map(item -> item.diagnostic().code().id() + "@" + item.range())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Revisions and source lineage</h2>
 * Revisions start at one and advance once for every apply that changes tracked engine state. When allocated source ids
 * exceed {@link IdeLimits#lineageResetThreshold()}, the same apply starts a fresh engine and lineage and advances once
 * more. File ids, overlays, settings and folders survive a reset. Returned data remains immutable; an older handle's
 * next computation fails with a new-revision cancellation.
 *
 * <h2>Thread safety and lifecycle</h2>
 * All methods are thread-safe. Applies are serialized on a private monitor; callers normally use one dispatcher thread.
 * Provider and loader threads cannot apply or start nested analysis computations. Closing is idempotent, cancels
 * lifetime loading, closes the current engine and then its virtual-thread executor. Snapshot creation and apply fail
 * after close; revision, features and bounded string rendering remain available.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Analysis
 */
public final class AnalysisHost implements AutoCloseable {

    /**
     * Registered immutable language capabilities.
     */
    @NotNull
    private final LanguageFeatures features;

    /**
     * Configured lazy file loader.
     */
    @NotNull
    private final FileLoader loader;

    /**
     * Configured finite host limits.
     */
    @NotNull
    private final IdeLimits limits;

    /**
     * Host-owned executor used by incremental query fan-out.
     */
    @NotNull
    private final ExecutorService executor;

    /**
     * Host-lifetime dense path registry.
     */
    @NotNull
    private final FileRegistry registry;

    /**
     * Host lifetime cancellation source passed to file loading.
     */
    @NotNull
    private final CancellationSource lifetime;

    /**
     * Callback depth shared by all engine generations.
     */
    @NotNull
    private final ThreadLocal<Integer> callbackDepth;

    /**
     * Serializes all applies and the engine-closing portion of close.
     */
    @NotNull
    private final Object applyLock = new Object();

    /**
     * Records close before cancelling engine work.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Complete immutable state published in one volatile write.
     */
    @NotNull
    private volatile HostState state;

    /**
     * Test action scheduled after old-generation state publication and before a lineage reset.
     */
    @Nullable
    private volatile Runnable beforeLineageReset;

    /**
     * Builds and seeds a new host.
     *
     * @param features the registered language capabilities
     * @param loader the lazy disk loader
     * @param limits the finite host limits
     */
    private AnalysisHost(@NotNull final LanguageFeatures features, @NotNull final FileLoader loader,
                         @NotNull final IdeLimits limits) {
        this.features = features;
        this.loader = loader;
        this.limits = limits;
        this.executor = Executors.newVirtualThreadPerTaskExecutor();
        this.registry = new FileRegistry();
        this.lifetime = CancellationSource.create();
        this.callbackDepth = ThreadLocal.withInitial(() -> 0);
        try {
            this.state = this.createState(0, 1L, Map.of(), List.of(), IdeSettings.empty(), List.of());
        } catch (final RuntimeException | Error failure) {
            this.lifetime.cancel();
            this.executor.close();
            throw failure;
        }
    }

    /**
     * Starts a host builder for one language.
     *
     * @param features the immutable language capabilities served by the host
     * @return a new builder with no disk loader and default limits
     * @throws NullPointerException if {@code features} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final LanguageFeatures features) {
        return new Builder(Objects.requireNonNull(features, "features"));
    }

    /**
     * Captures the current host state without opening an engine snapshot.
     *
     * @return a new cheap immutable analysis handle
     * @throws IllegalStateException if the host is closed
     */
    @NotNull
    public Analysis snapshot() {
        if (this.closed.get()) {
            throw new IllegalStateException("the analysis host is closed");
        }
        final HostState observed = this.state;
        return new Analysis(this, observed);
    }

    /**
     * Applies an ordered workspace change atomically.
     *
     * <p>Incorrect replacement metadata never rejects the new text; it disables incremental relexing for that file.
     * Work is linear in the operation count plus changed text prefix and suffix checks. Applying waits for computations
     * on the preceding revision to release their per-call snapshots.
     *
     * @param change the immutable ordered change
     * @throws NullPointerException if {@code change} is {@code null}
     * @throws IllegalStateException if the host is closed or the current thread runs a provider or loader of this host
     */
    @Blocking
    public void apply(@NotNull final WorkspaceChange change) {
        Objects.requireNonNull(change, "change");
        this.rejectUserCallback();
        if (this.closed.get()) {
            throw new IllegalStateException("the analysis host is closed");
        }
        if (change.isEmpty()) {
            return;
        }
        synchronized (this.applyLock) {
            this.rejectUserCallback();
            if (this.closed.get()) {
                throw new IllegalStateException("the analysis host is closed");
            }
            this.applyLocked(change);
        }
    }

    /**
     * Returns the latest host revision.
     *
     * @return a positive monotonically increasing revision, readable after close
     */
    public long revision() {
        return this.state.hostRevision();
    }

    /**
     * Returns immutable language capabilities.
     *
     * @return the exact feature registration supplied at construction
     */
    @NotNull
    public LanguageFeatures features() {
        return this.features;
    }

    /**
     * Closes the host idempotently.
     *
     * <p>The closed state is published before cancellation. The call waits for open snapshots and query work to finish;
     * providers that ignore cancellation can therefore delay it. Earlier analysis handles retain non-computing state,
     * but their computations fail with closed cancellation.
     *
     * @throws IllegalStateException if the current thread runs a provider or loader of this host
     */
    @Blocking
    @Override
    public void close() {
        this.rejectUserCallback();
        if (!this.closed.compareAndSet(false, true)) {
            return;
        }
        this.lifetime.cancel();
        synchronized (this.applyLock) {
            this.state.engine().close();
        }
        this.lifetime.close();
        this.executor.close();
    }

    /**
     * Returns a bounded host-state summary.
     *
     * @return abbreviated language id, revision, open-file count and closed state
     */
    @NotNull
    @Override
    public String toString() {
        final HostState observed = this.state;
        return "AnalysisHost[" + this.features.renderedLanguageId() + ", revision=" + observed.hostRevision()
                + ", openFiles=" + observed.openFiles().size() + ", closed=" + this.closed.get() + "]";
    }

    /**
     * Reports host closure to analysis handles.
     *
     * @return {@code true} after close begins
     */
    boolean isClosed() {
        return this.closed.get();
    }

    /**
     * Returns the currently published engine generation.
     *
     * @return the non-negative generation number
     */
    int currentGeneration() {
        return this.state.environment().generation();
    }

    /**
     * Sets the deterministic reset-window action used by package tests.
     *
     * @param action the action to run after old-generation state publication, or {@code null} to clear it
     */
    void beforeLineageReset(@Nullable final Runnable action) {
        this.beforeLineageReset = action;
    }

    /**
     * Returns the current engine's open-snapshot count for protocol tests.
     *
     * @return the number of currently open snapshots
     */
    int openSnapshots() {
        return this.state.engine().openSnapshots();
    }

    /**
     * Returns the current source lineage for lifecycle tests.
     *
     * @return the generation-local source map
     */
    @NotNull
    SourceMap sources() {
        return this.state.environment().sources();
    }

    /**
     * Returns the current generation for lifecycle tests.
     *
     * @return the zero-based generation
     */
    int generation() {
        return this.state.environment().generation();
    }

    /**
     * Applies a non-empty change while holding the writer monitor.
     *
     * @param change the ordered change to apply
     */
    private void applyLocked(@NotNull final WorkspaceChange change) {
        final HostState before = this.state;
        final Map<FileId, SourceText> working = new HashMap<>(before.overlays());
        final Map<FileId, PendingEdits> pending = new HashMap<>();
        final Set<FileId> diskChanged = new HashSet<>();
        IdeSettings settings = before.settings();
        List<VfsPath> folders = before.folders();

        for (final WorkspaceChange.Operation operation : change.operations()) {
            if (operation instanceof WorkspaceChange.SetOverlay set) {
                final FileId file = this.registry.assign(set.path());
                final SourceText previous = working.get(file);
                final PendingEdits edits = pending.computeIfAbsent(file,
                        (final FileId ignored) -> new PendingEdits());
                if (previous == null || set.applied().isEmpty() || !edits.known()) {
                    edits.markUnknown();
                } else {
                    edits.addAll(set.applied());
                }
                working.put(file, SourceText.of(set.path().value(), set.text()));
            } else if (operation instanceof WorkspaceChange.RemoveOverlay remove) {
                final FileId file = this.registry.assign(remove.path());
                working.remove(file);
                pending.computeIfAbsent(file, (final FileId ignored) -> new PendingEdits()).markUnknown();
            } else if (operation instanceof WorkspaceChange.DiskChanged disk) {
                diskChanged.add(this.registry.assign(disk.path()));
            } else if (operation instanceof WorkspaceChange.SettingsChange settingsChange) {
                settings = settingsChange.settings();
            } else if (operation instanceof WorkspaceChange.FoldersChange foldersChange) {
                folders = foldersChange.folders();
            }
        }

        final Set<FileId> allOverlayFiles = new HashSet<>(before.overlays().keySet());
        allOverlayFiles.addAll(working.keySet());
        final Set<FileId> changedOverlays = new HashSet<>();
        for (final FileId file : allOverlayFiles) {
            final SourceText oldText = before.overlays().get(file);
            final SourceText newText = working.get(file);
            if (oldText != null && oldText.equals(newText)) {
                working.put(file, oldText);
            } else if (!Objects.equals(oldText, newText)) {
                changedOverlays.add(file);
            }
        }

        final List<FileId> openFiles = this.sortedFiles(working.keySet());
        final boolean openFilesChanged = !openFiles.equals(before.openFiles());
        final boolean settingsChanged = !settings.equals(before.settings());
        final boolean foldersChanged = !folders.equals(before.folders());
        if (changedOverlays.isEmpty() && diskChanged.isEmpty() && !openFilesChanged && !settingsChanged
                && !foldersChanged) {
            return;
        }

        final Map<FileId, OverlayEdit> validEdits = new HashMap<>();
        for (final FileId file : this.sortedFiles(changedOverlays)) {
            final SourceText oldText = before.overlays().get(file);
            final SourceText newText = working.get(file);
            final PendingEdits edits = pending.get(file);
            final OverlayEdit edit = this.validEdit(oldText, newText, edits);
            if (edit != null) {
                validEdits.put(file, edit);
            }
        }

        final Set<ResourceId> changedResources = new HashSet<>();
        for (final FileId file : changedOverlays) {
            changedResources.add(this.requiredPath(file).resource());
        }
        for (final FileId file : diskChanged) {
            if (!working.containsKey(file)) {
                changedResources.add(this.requiredPath(file).resource());
            }
        }

        final HostEnvironment environment = before.environment();
        final IdeSettings finalSettings = settings;
        final List<VfsPath> finalFolders = folders;
        before.engine().update((final de.splatgames.aether.nodes.query.InputWriter writer) -> {
            environment.sources().sweep((final SourceUnit root) -> keepRoot(root, changedResources));
            for (final FileId file : this.sortedFiles(changedOverlays)) {
                final OverlayEdit edit = validEdits.get(file);
                if (edit == null) {
                    environment.edits().remove(file);
                } else {
                    environment.edits().put(file, edit);
                }
                final SourceText text = working.get(file);
                if (text == null) {
                    environment.tokenCache().remove(file);
                    writer.remove(HostInputs.OVERLAY, file);
                } else {
                    writer.set(HostInputs.OVERLAY, file, text, Durability.LOW);
                }
            }
            for (final FileId file : this.sortedFiles(diskChanged)) {
                writer.reload(HostInputs.DISK, new DiskKey(environment, file));
            }
            if (openFilesChanged) {
                writer.set(IdeInputs.OPEN_FILES, IdeInputs.WORKSPACE, openFiles, Durability.MEDIUM);
            }
            if (settingsChanged) {
                writer.set(IdeInputs.SETTINGS, IdeInputs.WORKSPACE, finalSettings, Durability.MEDIUM);
            }
            if (foldersChanged) {
                writer.set(IdeInputs.FOLDERS, IdeInputs.WORKSPACE, finalFolders, Durability.MEDIUM);
            }
        });

        final long engineRevision = before.engine().revision();
        if (engineRevision == before.engineRevision()) {
            return;
        }
        final HostState changed = new HostState(
                before.engine(), environment, engineRevision, before.hostRevision() + 1,
                openFiles, finalSettings, finalFolders, working);
        this.state = changed;
        if (environment.sources().size() > this.limits.lineageResetThreshold()) {
            final Runnable action = this.beforeLineageReset;
            if (action != null) {
                action.run();
            }
            final HostState reset = this.createState(
                    environment.generation() + 1,
                    changed.hostRevision() + 1,
                    changed.overlays(),
                    changed.openFiles(),
                    changed.settings(),
                    changed.folders());
            this.state = reset;
            changed.engine().close();
        }
    }

    /**
     * Creates and seeds one generation's engine and source lineage.
     *
     * @param generation the zero-based generation number
     * @param hostRevision the host revision published with the generation
     * @param overlays committed overlays to seed
     * @param openFiles committed open files in path order
     * @param settings committed workspace settings
     * @param folders committed workspace folders
     * @return the fully seeded immutable host state
     */
    @NotNull
    private HostState createState(final int generation, final long hostRevision,
                                  @NotNull final Map<FileId, SourceText> overlays,
                                  @NotNull final List<FileId> openFiles,
                                  @NotNull final IdeSettings settings,
                                  @NotNull final List<VfsPath> folders) {
        final HostEnvironment environment = new HostEnvironment(
                this.features,
                this.limits,
                this.loader,
                this.registry,
                SourceMap.create(),
                this.lifetime.token(),
                generation,
                this::snapshot,
                this.callbackDepth);
        final IncrementalQueryEngine.Builder engineBuilder = IncrementalQueryEngine.builder()
                .executor(this.executor)
                .sweepAfter(64)
                .lru(IdeQueries.PARSE, 128);
        if (this.features.relexer() != null) {
            engineBuilder.lru(IdeQueries.TOKENS, 128);
        }
        final IncrementalQueryEngine engine = engineBuilder.build();
        try {
            engine.update((final de.splatgames.aether.nodes.query.InputWriter writer) -> {
                writer.set(HostInputs.ENVIRONMENT, HostInputs.HOST, environment, Durability.HIGH);
                for (final FileId file : this.sortedFiles(overlays.keySet())) {
                    writer.set(HostInputs.OVERLAY, file, overlays.get(file), Durability.LOW);
                }
                writer.set(IdeInputs.OPEN_FILES, IdeInputs.WORKSPACE, openFiles, Durability.MEDIUM);
                writer.set(IdeInputs.SETTINGS, IdeInputs.WORKSPACE, settings, Durability.MEDIUM);
                writer.set(IdeInputs.FOLDERS, IdeInputs.WORKSPACE, folders, Durability.MEDIUM);
            });
            return new HostState(
                    engine, environment, engine.revision(), hostRevision, openFiles, settings, folders, overlays);
        } catch (final RuntimeException | Error failure) {
            engine.close();
            throw failure;
        }
    }

    /**
     * Builds a validated incremental edit or returns no hint.
     *
     * @param oldText the preceding committed overlay, or {@code null}
     * @param newText the new committed overlay, or {@code null}
     * @param edits accumulated replacement metadata, or {@code null}
     * @return a validated identity-bound edit, or {@code null} when full tokenization is required
     */
    @org.jetbrains.annotations.Nullable
    private OverlayEdit validEdit(@org.jetbrains.annotations.Nullable final SourceText oldText,
                                  @org.jetbrains.annotations.Nullable final SourceText newText,
                                  @org.jetbrains.annotations.Nullable final PendingEdits edits) {
        if (oldText == null || newText == null || edits == null || !edits.known()
                || edits.replacements().isEmpty()) {
            return null;
        }
        final TextDelta delta;
        try {
            delta = TextDelta.covering(edits.replacements());
        } catch (final IllegalArgumentException exception) {
            return null;
        }
        if (delta.oldEnd() > oldText.length() || delta.newEnd() > newText.length()
                || oldText.length() - delta.oldEnd() != newText.length() - delta.newEnd()) {
            return null;
        }
        final String oldString = oldText.asString();
        final String newString = newText.asString();
        if (!oldString.regionMatches(0, newString, 0, delta.start())
                || !oldString.regionMatches(
                        delta.oldEnd(), newString, delta.newEnd(), oldText.length() - delta.oldEnd())) {
            return null;
        }
        return new OverlayEdit(oldText, newText, delta);
    }

    /**
     * Returns registered files in canonical path order.
     *
     * @param files the registered ids to sort
     * @return an immutable sorted snapshot
     */
    @NotNull
    @Unmodifiable
    private List<FileId> sortedFiles(@NotNull final Collection<FileId> files) {
        final ArrayList<FileId> sorted = new ArrayList<>(files);
        sorted.sort(Comparator.comparing((final FileId file) -> this.requiredPath(file).value()));
        return List.copyOf(sorted);
    }

    /**
     * Resolves a file known to have been assigned by this host.
     *
     * @param file the registered file id
     * @return its canonical path
     * @throws IllegalStateException if the registry is internally inconsistent
     */
    @NotNull
    private VfsPath requiredPath(@NotNull final FileId file) {
        final VfsPath path = this.registry.path(file);
        if (path == null) {
            throw new IllegalStateException("registered workspace state names unknown file " + file);
        }
        return path;
    }

    /**
     * Keeps a current root unless its resource text changes in this update.
     *
     * @param root the current root considered by the source-map sweep
     * @param changedResources canonical resources whose text source changed
     * @return {@code true} when the root remains valid
     */
    private static boolean keepRoot(@NotNull final SourceUnit root,
                                    @NotNull final Set<ResourceId> changedResources) {
        return root.resource() == null || !changedResources.contains(root.resource());
    }

    /**
     * Rejects a host operation initiated from user code before it can wait for its own snapshot.
     *
     * @throws IllegalStateException if the current thread runs a provider, loader or lexer callback
     */
    void rejectUserCallback() {
        if (this.state != null && this.state.environment().inUserCode()) {
            throw new IllegalStateException("Analysis computations cannot run inside a provider or file loader of this "
                    + "host; read through the FeatureContext");
        }
    }

    /**
     * Carries a complete published host state.
     *
     * @param engine the generation's incremental engine
     * @param environment the generation's host environment
     * @param engineRevision the exact engine revision captured by analyses
     * @param hostRevision the externally visible host revision
     * @param openFiles open overlays in canonical path order
     * @param settings immutable workspace settings
     * @param folders immutable workspace folders
     * @param overlays committed overlay texts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record HostState(@NotNull IncrementalQueryEngine engine,
                     @NotNull HostEnvironment environment,
                     long engineRevision,
                     long hostRevision,
                     @NotNull @Unmodifiable List<FileId> openFiles,
                     @NotNull IdeSettings settings,
                     @NotNull @Unmodifiable List<VfsPath> folders,
                     @NotNull @Unmodifiable Map<FileId, SourceText> overlays) {

        /**
         * Validates and defensively copies published collections.
         *
         * @throws NullPointerException if a reference component, map key or map value is {@code null}
         * @throws IllegalArgumentException if a revision is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        HostState {
            Objects.requireNonNull(engine, "engine");
            Objects.requireNonNull(environment, "environment");
            if (engineRevision < 1) {
                throw new IllegalArgumentException("engineRevision must be positive: " + engineRevision);
            }
            if (hostRevision < 1) {
                throw new IllegalArgumentException("hostRevision must be positive: " + hostRevision);
            }
            openFiles = List.copyOf(Objects.requireNonNull(openFiles, "openFiles"));
            Objects.requireNonNull(settings, "settings");
            folders = List.copyOf(Objects.requireNonNull(folders, "folders"));
            overlays = Collections.unmodifiableMap(new HashMap<>(Objects.requireNonNull(overlays, "overlays")));
        }
    }

    /**
     * Accumulates sequential replacements for one file until metadata becomes unknown.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PendingEdits {

        /**
         * Whether every operation from the committed overlay is described.
         */
        private boolean known = true;

        /**
         * Sequential replacements in operation order.
         */
        @NotNull
        private final List<TextReplacement> replacements = new ArrayList<>();

        /**
         * Creates an empty known replacement sequence.
         */
        private PendingEdits() {
        }

        /**
         * Reports whether the sequence still completely describes the update.
         *
         * @return {@code true} until an unknown operation is observed
         */
        private boolean known() {
            return this.known;
        }

        /**
         * Marks the sequence unknown and discards no input needed for diagnostics.
         */
        private void markUnknown() {
            this.known = false;
        }

        /**
         * Appends copied replacements while metadata remains known.
         *
         * @param additions replacements already copied by the public change builder
         */
        private void addAll(@NotNull final List<TextReplacement> additions) {
            if (this.known) {
                this.replacements.addAll(additions);
            }
        }

        /**
         * Returns accumulated replacements in operation order.
         *
         * @return the private mutable list, read only during apply precomputation
         */
        @NotNull
        private List<TextReplacement> replacements() {
            return this.replacements;
        }
    }

    /**
     * Configures optional host services before construction.
     *
     * <p>The builder is mutable, reusable and confined to one thread. Each build creates an independent host, executor,
     * source lineage and file registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Required immutable language registration.
         */
        @NotNull
        private final LanguageFeatures features;

        /**
         * Optional lazy file loader.
         */
        @NotNull
        private FileLoader loader = FileLoader.none();

        /**
         * Optional finite host limits.
         */
        @NotNull
        private IdeLimits limits = IdeLimits.defaults();

        /**
         * Creates a builder for one language registration.
         *
         * @param features the required immutable language capabilities
         */
        private Builder(@NotNull final LanguageFeatures features) {
            this.features = features;
        }

        /**
         * Replaces the lazy disk loader.
         *
         * @param loader the thread-safe loader
         * @return this builder
         * @throws NullPointerException if {@code loader} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fileLoader(@NotNull final FileLoader loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
            return this;
        }

        /**
         * Replaces finite host limits.
         *
         * @param limits the immutable validated limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder limits(@NotNull final IdeLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Creates an independently owned analysis host.
         *
         * @return a new open host
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public AnalysisHost build() {
            return new AnalysisHost(this.features, this.loader, this.limits);
        }
    }
}
