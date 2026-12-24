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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.DiagnosticMapper;
import de.splatgames.aether.nodes.lsp.convert.DocumentUris;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Schedules debounced, cancellable diagnostics jobs and publishes per-target contribution unions.
 *
 * <p>One source job can contribute diagnostics to its own file and to included files. Contributions are retained by
 * source, then unioned in canonical source-path order for each affected target. Equivalent diagnostics are deduplicated
 * and limited by {@link DiagnosticMapper} immediately before publication. Closing a source removes all its
 * contributions and publishes changed or empty unions.
 *
 * <h2>Versions</h2>
 * A client may drop a list that names another version than its own, and never says so. A list is therefore sent again
 * when its open document has a new version, also when it is equal, but only once for each version. An empty list is
 * repeated the same way until one was sent without a version, which every client takes. A client can also count a
 * version that it never reports, for example after it reloaded a file. After {@link #versionDiverged} the lists of
 * that document name no version until the client changes, closes or opens it.
 *
 * <h2>Mutation protocol</h2>
 * The dispatcher calls {@link #cancelAll()} before changing the document store or analysis host, applies the mutation,
 * and then calls {@link #scheduleAll(List)}. One lock serializes cancellation, contribution replacement and
 * publication.
 * A job therefore either publishes before the mutation with old document versions or observes that it was superseded.
 * Analysis snapshots made stale by the mutation raise
 * {@link de.splatgames.aether.nodes.query.QueryCancelledException} and publish nothing. Every job's linked cancellation
 * source is closed when the job ends.
 *
 * <h2>Thread safety</h2>
 * All public methods are thread-safe. Publication callbacks run under the scheduler lock so notification order matches
 * deterministic target order and no stale job can interleave. The callback must therefore be non-blocking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DiagnosticsScheduler implements AutoCloseable {

    /**
     * Settings captured for every job and publication.
     */
    @NotNull
    private final Settings settings;

    /**
     * Open-document versions and retained URI spellings.
     */
    @NotNull
    private final DocumentStore documents;

    /**
     * Dispatch-time analysis scope supplier.
     */
    @NotNull
    private final Supplier<RequestScope> scopes;

    /**
     * Bounded diagnostics work executor.
     */
    @NotNull
    private final Executor executor;

    /**
     * Debounce timer adapter.
     */
    @NotNull
    private final Delayer delayer;

    /**
     * Push-publication callback.
     */
    @NotNull
    private final Publisher publisher;

    /**
     * Runtime failure callback.
     */
    @NotNull
    private final Consumer<Throwable> failures;

    /**
     * Serializes jobs, contributions and publications.
     */
    @NotNull
    private final ReentrantLock publication = new ReentrantLock();

    /**
     * Cancels every job when the scheduler closes.
     */
    @NotNull
    private final CancellationSource lifetime = CancellationSource.create();

    /**
     * Latest job by source path.
     */
    @NotNull
    private final Map<VfsPath, Job> jobs = new HashMap<>();

    /**
     * Last retained contribution by source and target.
     */
    @NotNull
    private final Map<VfsPath, Map<VfsPath, Contribution>> contributions = new HashMap<>();

    /**
     * Last successfully published list by target. A target without an entry shows no diagnostics at the client.
     */
    @NotNull
    private final Map<VfsPath, Sent> published = new HashMap<>();

    /**
     * State of each source document that its last completed check belongs to.
     */
    @NotNull
    private final Map<VfsPath, DocumentStore.OpenDocument> checked = new HashMap<>();

    /**
     * Documents whose version at the client is unknown. An entry counts only while its state is the current one.
     */
    @NotNull
    private final Map<VfsPath, Diverged> diverged = new HashMap<>();

    /**
     * Most recent mapper, retaining initialized client capability gates.
     */
    @Nullable
    private DiagnosticMapper lastMapper;

    /**
     * Monotonic job generation.
     */
    private long sequence;

    /**
     * Whether schedules and publications are permanently refused.
     */
    private boolean stopped;

    /**
     * Creates an empty scheduler around explicit execution and publication collaborators.
     *
     * @param settings immutable diagnostics settings
     * @param documents open-document store
     * @param scopes current-snapshot scope supplier
     * @param executor bounded job executor
     * @param delayer debounce timer adapter
     * @param publisher non-blocking publication callback
     * @param failures runtime failure callback
     * @throws NullPointerException if an argument is {@code null}
     */
    public DiagnosticsScheduler(@NotNull final Settings settings, @NotNull final DocumentStore documents,
                                @NotNull final Supplier<RequestScope> scopes, @NotNull final Executor executor,
                                @NotNull final Delayer delayer, @NotNull final Publisher publisher,
                                @NotNull final Consumer<Throwable> failures) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.delayer = Objects.requireNonNull(delayer, "delayer");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.failures = Objects.requireNonNull(failures, "failures");
    }

    /**
     * Cancels and forgets every pending or running source job.
     *
     * <p>Completed contributions remain available until a replacement publishes. Each contribution records the open
     * target version at which it was mapped, so a publication excludes retained data from an earlier document version.
     */
    public void cancelAll() {
        this.publication.lock();
        try {
            this.cancelJobs();
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Replaces each listed source's pending job with work against a newly supplied scope.
     *
     * <p>Sources are scheduled in caller order. A zero debounce submits immediately; a positive debounce submits only
     * after the timer fires. Scheduling after {@link #stop()} is a no-op.
     *
     * @param sources source paths to analyze
     * @throws NullPointerException if {@code sources}, an element or a supplied scope is {@code null}
     */
    public void scheduleAll(@NotNull final List<VfsPath> sources) {
        Objects.requireNonNull(sources, "sources");
        this.publication.lock();
        try {
            this.diverged.entrySet().removeIf(
                    entry -> this.documents.find(entry.getKey()) != entry.getValue().document());
            int index = 0;
            for (final VfsPath candidate : sources) {
                final VfsPath source = Objects.requireNonNull(candidate, "sources[" + index + "]");
                this.schedule(source);
                index++;
            }
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Drops one source's retained contribution and republishes every changed target union.
     *
     * <p>An empty list that the client may have dropped is repeated for the closed document itself, unless another
     * source still reports into it. That source publishes with its next check.
     *
     * @param source closed source path
     * @throws NullPointerException if {@code source} is {@code null}
     */
    public void sourceClosed(@NotNull final VfsPath source) {
        Objects.requireNonNull(source, "source");
        this.publication.lock();
        try {
            final Job pending = this.jobs.remove(source);
            if (pending != null) {
                pending.cancel();
            }
            this.checked.remove(source);
            final Map<VfsPath, Contribution> removed = this.contributions.remove(source);
            if (this.stopped) {
                return;
            }
            final TreeSet<VfsPath> affected = new TreeSet<>();
            if (removed != null) {
                affected.addAll(removed.keySet());
            }
            if (this.isComplete(source, this.versionOf(source))) {
                affected.add(source);
            }
            this.publishTargets(affected, this.mapper());
        } catch (final RuntimeException failure) {
            this.failures.accept(failure);
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Returns the sources whose last completed check reported into a target.
     *
     * <p>An included file is checked by the files that include it, so these are the files to ask for its problems. A
     * contribution counts whatever version of the target it was made for: which file includes the target rarely changes
     * with an edit, and the caller checks the current text anyway.
     *
     * @param target canonical path that diagnostics are located in
     * @return source paths in ascending order, possibly with the target itself
     * @throws NullPointerException if {@code target} is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public List<VfsPath> sourcesOf(@NotNull final VfsPath target) {
        Objects.requireNonNull(target, "target");
        this.publication.lock();
        try {
            return this.contributions.entrySet().stream()
                    .filter(entry -> entry.getValue().containsKey(target))
                    .map(Map.Entry::getKey)
                    .sorted()
                    .toList();
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Sends the current list of an open document again and leaves the version out of its lists from now on.
     *
     * <p>The client counts another version of the document than the server, so it would drop a list that names one.
     * The list is sent at once, also when it is equal or empty. Before the check of the current text has ended there is
     * no such list; the next one is then sent whatever it holds. Versions return with the next change, close or open of
     * the document, each of which replaces its state in the document store.
     *
     * <p>A request can be overtaken by a later edit. The call does nothing when {@code document} is no longer the
     * current state, because the edit has brought the version of the client. It holds no lock but the one for
     * publications and never waits for a computation.
     *
     * @param target canonical path of the document
     * @param document state of the document that the client spoke about
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    public void versionDiverged(@NotNull final VfsPath target, @NotNull final DocumentStore.OpenDocument document) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(document, "document");
        this.publication.lock();
        try {
            if (this.stopped || this.documents.find(target) != document) {
                return;
            }
            this.diverged.put(target, new Diverged(document, true));
            if (this.checked.get(target) == document && this.isComplete(target, document.version())) {
                // With this state and not the current one: the dispatcher may replace it at any moment.
                this.publishTarget(target, document, new TreeSet<>(this.contributions.keySet()), this.mapper());
            }
        } catch (final RuntimeException failure) {
            this.failures.accept(failure);
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Cancels current work and permanently refuses later schedules and publications.
     */
    public void stop() {
        this.publication.lock();
        try {
            if (this.stopped) {
                return;
            }
            this.stopped = true;
            this.cancelJobs();
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Stops publication, cancels the lifetime token and detaches its registrations.
     *
     * <p>Closing is idempotent.
     */
    @Override
    public void close() {
        this.stop();
        this.lifetime.cancel();
        this.lifetime.close();
    }

    /**
     * Returns a bounded state summary under the publication lock.
     *
     * @return current job count, published-target count and stop state
     */
    @NotNull
    @Override
    public String toString() {
        this.publication.lock();
        try {
            return "DiagnosticsScheduler[jobs=" + this.jobs.size() + ", targets=" + this.published.size()
                    + ", stopped=" + this.stopped + ']';
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Schedules one source while the publication lock is held.
     *
     * @param source source path
     */
    private void schedule(@NotNull final VfsPath source) {
        if (this.stopped) {
            return;
        }
        final Job previous = this.jobs.remove(source);
        if (previous != null) {
            previous.cancel();
        }
        final RequestScope scope = Objects.requireNonNull(this.scopes.get(), "scopes returned null");
        final CancellationSource cancellation = CancellationSource.linkedTo(this.lifetime.token());
        final Job job = new Job(++this.sequence, source, scope, cancellation);
        this.jobs.put(source, job);
        if (this.settings.debounce().isZero()) {
            this.execute(job);
            return;
        }
        final Future<?> timer = this.delayer.schedule(() -> this.execute(job), this.settings.debounce());
        job.timer(timer);
        if (timer == null) {
            this.jobs.remove(source, job);
            job.cancel();
        }
    }

    /**
     * Submits a still-current job and converts executor rejection into cancellation.
     *
     * @param job candidate job
     */
    private void execute(@NotNull final Job job) {
        this.publication.lock();
        try {
            if (this.stopped || this.jobs.get(job.source()) != job || job.cancelled()) {
                return;
            }
            try {
                this.executor.execute(job);
            } catch (final RejectedExecutionException rejected) {
                this.jobs.remove(job.source(), job);
                job.cancel();
            }
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Replaces one current source contribution and publishes affected target unions.
     *
     * @param job completed current job
     * @param next newly mapped target contribution
     * @param mapper mapper retaining the job's client capability gates
     */
    private void publish(@NotNull final Job job,
                         @NotNull final Map<VfsPath, List<LspDiagnostic>> next,
                         @NotNull final DiagnosticMapper mapper) {
        this.publication.lock();
        try {
            if (this.stopped || this.jobs.get(job.source()) != job || job.cancelled()) {
                return;
            }
            final Map<VfsPath, Contribution> previous = this.contributions.get(job.source());
            final LinkedHashMap<VfsPath, Contribution> retained = new LinkedHashMap<>();
            for (final Map.Entry<VfsPath, List<LspDiagnostic>> entry : next.entrySet()) {
                final Integer targetVersion = this.versionOf(entry.getKey());
                final Contribution old = previous == null ? null : previous.get(entry.getKey());
                retained.put(entry.getKey(), old != null && Objects.equals(old.version(), targetVersion)
                        && equalIgnoringGenerationKey(old.diagnostics(), entry.getValue())
                        ? old : new Contribution(entry.getValue(), targetVersion));
            }
            this.contributions.put(job.source(), Map.copyOf(retained));
            this.lastMapper = mapper;
            final DocumentStore.OpenDocument document = this.documents.find(job.source());
            if (document != null) {
                this.checked.put(job.source(), document);
            }
            final TreeSet<VfsPath> affected = new TreeSet<>();
            if (previous != null) {
                affected.addAll(previous.keySet());
            }
            affected.addAll(next.keySet());
            // Without messages the source is no target, but the client may still show some that were dropped for it.
            if (this.isComplete(job.source(), this.versionOf(job.source()))) {
                affected.add(job.source());
            }
            this.publishTargets(affected, mapper);
        } finally {
            this.publication.unlock();
        }
    }

    /**
     * Publishes unions that are changed or belong to a new version, while holding the publication lock.
     *
     * @param targets affected targets in canonical path order
     * @param mapper publication mapper
     */
    private void publishTargets(@NotNull final Set<VfsPath> targets, @NotNull final DiagnosticMapper mapper) {
        final TreeSet<VfsPath> sources = new TreeSet<>(this.contributions.keySet());
        for (final VfsPath target : targets) {
            this.publishTarget(target, this.documents.find(target), sources, mapper);
        }
    }

    /**
     * Publishes one union that is changed or belongs to a new version, while holding the publication lock.
     *
     * @param target affected target
     * @param document state of the target, or {@code null} when it is not open
     * @param sources every source with a retained contribution, in canonical path order
     * @param mapper publication mapper
     */
    private void publishTarget(@NotNull final VfsPath target, @Nullable final DocumentStore.OpenDocument document,
                               @NotNull final TreeSet<VfsPath> sources, @NotNull final DiagnosticMapper mapper) {
        final Integer version = document == null ? null : document.version();
        final ArrayList<LspDiagnostic> union = new ArrayList<>();
        for (final VfsPath source : sources) {
            final Contribution contribution = this.contributions.get(source).get(target);
            if (contribution != null && Objects.equals(contribution.version(), version)) {
                union.addAll(contribution.diagnostics());
            }
        }
        final List<LspDiagnostic> next = mapper.forPublication(union, this.settings.limit());
        final Diverged mark = this.diverged.get(target);
        final boolean unversioned = mark != null && mark.document() == document;
        final Sent previous = this.published.get(target);
        final boolean known = previous == null ? next.isEmpty()
                : Objects.equals(previous.version(), version) && previous.diagnostics().equals(next);
        if (known && !(unversioned && mark.owed())) {
            return;
        }
        final Integer named = unversioned ? null : version;
        this.publisher.publish(this.uriOf(target), named, next);
        if (next.isEmpty() && named == null) {
            this.published.remove(target);
        } else {
            this.published.put(target, new Sent(next, version));
        }
        if (unversioned) {
            this.diverged.put(target, new Diverged(mark.document(), false));
        }
    }

    /**
     * Tells whether every retained contribution to a target belongs to its current text.
     *
     * <p>After an edit, the contributions of other sources are outdated until their checks end. The union lacks them
     * meanwhile, and publishing it would make their messages vanish for a moment.
     *
     * @param target target path
     * @param version current version of the target, or {@code null} when it is not open
     * @return whether no contribution has another version
     */
    private boolean isComplete(@NotNull final VfsPath target, @Nullable final Integer version) {
        for (final Map<VfsPath, Contribution> targets : this.contributions.values()) {
            final Contribution contribution = targets.get(target);
            if (contribution != null && !Objects.equals(contribution.version(), version)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the mapper of the last completed check, or one for a client without capabilities before the first.
     *
     * @return publication mapper
     */
    @NotNull
    private DiagnosticMapper mapper() {
        final DiagnosticMapper last = this.lastMapper;
        return last == null ? DiagnosticMapper.of(ClientCapabilities.empty(), this.settings.source()) : last;
    }

    /**
     * Returns a retained client URI or canonical target URI.
     *
     * @param target target path
     * @return URI text
     */
    @NotNull
    private String uriOf(@NotNull final VfsPath target) {
        final String retained = this.documents.uriOf(target);
        return retained == null ? DocumentUris.toUri(target) : retained;
    }

    /**
     * Returns the open target version when one exists.
     *
     * @param target target path
     * @return current version or {@code null}
     */
    @Nullable
    private Integer versionOf(@NotNull final VfsPath target) {
        final DocumentStore.OpenDocument document = this.documents.find(target);
        return document == null ? null : document.version();
    }

    /**
     * Cancels every job while the publication lock is held.
     */
    private void cancelJobs() {
        for (final Job job : this.jobs.values()) {
            job.cancel();
        }
        this.jobs.clear();
    }

    /**
     * Compares mapped lists while ignoring only regenerated diagnostic data keys.
     *
     * <p>Every other data member, including a provider payload, is client-visible and therefore replaces the retained
     * contribution. Retaining an equal contribution preserves the key held by the client for later resolution.
     *
     * @param first retained list
     * @param second newly mapped list
     * @return whether every component except each data object's {@code key} member is equal
     */
    private static boolean equalIgnoringGenerationKey(@NotNull final List<LspDiagnostic> first,
                                                       @NotNull final List<LspDiagnostic> second) {
        if (first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            final LspDiagnostic left = first.get(index);
            final LspDiagnostic right = second.get(index);
            if (!left.range().equals(right.range())
                    || !Objects.equals(left.severity(), right.severity())
                    || !Objects.equals(left.code(), right.code())
                    || !Objects.equals(left.codeDescriptionHref(), right.codeDescriptionHref())
                    || !Objects.equals(left.source(), right.source())
                    || !left.message().equals(right.message())
                    || !left.tags().equals(right.tags())
                    || !left.relatedInformation().equals(right.relatedInformation())
                    || !equalDataIgnoringGenerationKey(left.data(), right.data())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares data values after excluding one generated key member from JSON objects.
     *
     * @param first retained optional data
     * @param second newly mapped optional data
     * @return whether both values have equal client-visible data
     */
    private static boolean equalDataIgnoringGenerationKey(@Nullable final JsonValue first,
                                                           @Nullable final JsonValue second) {
        if (first == second) {
            return true;
        }
        if (!(first instanceof JsonObject left) || !(second instanceof JsonObject right)) {
            return Objects.equals(first, second);
        }
        final int leftSize = left.size() - (left.has("key") ? 1 : 0);
        final int rightSize = right.size() - (right.has("key") ? 1 : 0);
        if (leftSize != rightSize) {
            return false;
        }
        for (final Map.Entry<String, JsonValue> entry : left.members().entrySet()) {
            if (!entry.getKey().equals("key") && !Objects.equals(entry.getValue(), right.find(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Retains one source's complete mapped list with the target document version observed at publication.
     *
     * @param diagnostics immutable mapped diagnostics
     * @param version open target version, or {@code null} when the target is not open
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Contribution(@NotNull List<LspDiagnostic> diagnostics, @Nullable Integer version) {
    }

    /**
     * Remembers one list as it was sent.
     *
     * @param diagnostics complete list
     * @param version version of the open target that the list was made for, also when the message did not name it, or
     *                {@code null} when the target was not open
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Sent(@NotNull List<LspDiagnostic> diagnostics, @Nullable Integer version) {
    }

    /**
     * Marks one document state whose lists name no version.
     *
     * @param document state of the document, compared by identity because every synchronization creates a new one
     * @param owed whether the next list is sent even if it is the same as the last one
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Diverged(@NotNull DocumentStore.OpenDocument document, boolean owed) {
    }

    /**
     * Holds immutable diagnostics publication settings.
     *
     * @param debounce non-negative delay before work submission
     * @param source non-blank source for uncoded diagnostics
     * @param limit ordinary per-target publication limit
     * @param mirror whether include errors are mirrored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Settings(@NotNull Duration debounce, @NotNull String source, int limit, boolean mirror) {

        /**
         * Validates finite settings.
         *
         * @throws NullPointerException if {@code debounce} or {@code source} is {@code null}
         * @throws IllegalArgumentException if the delay is negative, source blank or limit outside
         *                                  {@code [1, 1000000]}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Settings {
            Objects.requireNonNull(debounce, "debounce");
            Objects.requireNonNull(source, "source");
            if (debounce.isNegative()) {
                throw new IllegalArgumentException("debounce must not be negative: " + debounce);
            }
            if (source.isBlank()) {
                throw new IllegalArgumentException("source must not be blank");
            }
            if (limit < 1 || limit > DiagnosticMapper.MAX_LIMIT) {
                throw new IllegalArgumentException(
                        "limit must be in [1, " + DiagnosticMapper.MAX_LIMIT + "]: " + limit);
            }
        }
    }

    /**
     * Schedules one delayed task.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Delayer {

        /**
         * Schedules one task after a positive delay.
         *
         * @param task task to submit later
         * @param delay positive delay
         * @return cancellation handle, or {@code null} when the timer is closed
         * @throws NullPointerException if an argument is {@code null}
         */
        @Nullable
        Future<?> schedule(@NotNull final Runnable task, @NotNull final Duration delay);
    }

    /**
     * Publishes one target's complete diagnostics list.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Publisher {

        /**
         * Publishes one diagnostics list that is new or belongs to a new version.
         *
         * @param uri target document URI
         * @param version open document version, or {@code null} for a non-open target and for a document whose version
         *                at the client is unknown
         * @param diagnostics complete sorted diagnostics list
         * @throws NullPointerException if {@code uri} or {@code diagnostics} is {@code null}
         */
        void publish(@NotNull final String uri, @Nullable final Integer version,
                     @NotNull @Unmodifiable final List<LspDiagnostic> diagnostics);
    }

    /**
     * Computes one source's diagnostics contribution.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Job implements Runnable {

        /**
         * Job generation.
         */
        private final long generation;

        /**
         * Source path whose analysis owns the contribution.
         */
        @NotNull
        private final VfsPath source;

        /**
         * Scope captured after the latest mutation.
         */
        @NotNull
        private final RequestScope scope;

        /**
         * Linked cancellation source.
         */
        @NotNull
        private final CancellationSource cancellation;

        /**
         * Optional debounce timer handle.
         */
        @Nullable
        private Future<?> timer;

        /**
         * Captures one latest source job.
         *
         * @param generation monotonic generation
         * @param source source path
         * @param scope current analysis scope
         * @param cancellation linked cancellation source
         */
        private Job(final long generation, @NotNull final VfsPath source,
                    @NotNull final RequestScope scope, @NotNull final CancellationSource cancellation) {
            this.generation = generation;
            this.source = source;
            this.scope = scope;
            this.cancellation = cancellation;
        }

        /**
         * Installs the optional debounce timer handle.
         *
         * @param value future or {@code null} when the timer closed
         */
        private void timer(@Nullable final Future<?> value) {
            this.timer = value;
        }

        /**
         * Cancels timer and analysis work without waiting.
         */
        private void cancel() {
            final Future<?> currentTimer = this.timer;
            if (currentTimer != null) {
                currentTimer.cancel(false);
            }
            try {
                this.cancellation.cancel();
            } finally {
                this.cancellation.close();
            }
        }

        /**
         * Reports whether cancellation is currently visible.
         *
         * @return whether this job was superseded or the scheduler lifetime ended
         */
        private boolean cancelled() {
            return this.cancellation.isCancelled();
        }

        /**
         * Returns the source path used as the latest-job key.
         *
         * @return source path
         */
        @NotNull
        private VfsPath source() {
            return this.source;
        }

        /**
         * Computes, maps and conditionally publishes this source contribution.
         */
        @Override
        public void run() {
            try (this.cancellation) {
                if (this.cancelled()) {
                    return;
                }
                final RequestScope active = this.scope.withCancellation(this.cancellation.token());
                final FileId file = active.analysis().fileId(this.source);
                final Map<FileId, List<LspDiagnostic>> mapped;
                final DiagnosticMapper mapper = DiagnosticMapper.of(
                        active.client(), DiagnosticsScheduler.this.settings.source());
                if (file == null) {
                    mapped = Map.of();
                } else {
                    final List<FileDiagnostic> diagnostics = active.analysis().diagnostics(file, active.cancellation());
                    final Map<FileId, Optional<PositionConverter>> memoized = new HashMap<>();
                    final Function<FileId, PositionConverter> positions = target -> memoized.computeIfAbsent(
                            target, key -> Optional.ofNullable(active.positions(key))).orElse(null);
                    mapped = mapper.mapAll(diagnostics, this.generation,
                            DiagnosticsScheduler.this.settings.mirror(), active::uriOf, positions);
                }
                final LinkedHashMap<VfsPath, List<LspDiagnostic>> byTarget = new LinkedHashMap<>();
                final TreeSet<VfsPath> targets = new TreeSet<>();
                final Map<VfsPath, List<LspDiagnostic>> indexed = new HashMap<>();
                for (final Map.Entry<FileId, List<LspDiagnostic>> entry : mapped.entrySet()) {
                    final VfsPath target = active.analysis().path(entry.getKey());
                    targets.add(target);
                    indexed.put(target, entry.getValue());
                }
                for (final VfsPath target : targets) {
                    byTarget.put(target, indexed.get(target));
                }
                DiagnosticsScheduler.this.publish(this, byTarget, mapper);
            } catch (final CancelledException ignored) {
                // Superseded jobs intentionally publish nothing.
            } catch (final RuntimeException failure) {
                DiagnosticsScheduler.this.failures.accept(failure);
            } finally {
                DiagnosticsScheduler.this.publication.lock();
                try {
                    DiagnosticsScheduler.this.jobs.remove(this.source, this);
                } finally {
                    DiagnosticsScheduler.this.publication.unlock();
                }
            }
        }
    }
}
