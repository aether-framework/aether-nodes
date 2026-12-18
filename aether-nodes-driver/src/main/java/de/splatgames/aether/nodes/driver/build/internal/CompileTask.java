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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.FatalDiagnosticException;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Looks up, verifies, compiles, serializes, and stores one compile group on a worker thread.
 *
 * <p>The task owns its collector, output buffer, contexts, input recorder, and codec instances for the duration of one
 * call. Its immutable result is published through {@link JobRunner}; diagnostics and outputs remain invisible to the
 * build root until the joiner processes that result in plan order.
 *
 * @param <I> interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CompileTask<I> {

    /**
     * Session settings.
     */
    @NotNull
    private final BuildSettings<I> settings;

    /**
     * Planned build state.
     */
    @NotNull
    private final PlannedBuild planned;

    /**
     * Compile job.
     */
    @NotNull
    private final Job.Compile job;

    /**
     * Session action-key calculator.
     */
    @NotNull
    private final ActionKeys keys;

    /**
     * Completed dependency results indexed by compile job id.
     */
    @NotNull
    private final Map<String, Result<I>> dependencies;

    /**
     * Immutable set of members in this compile group for dependency membership checks.
     */
    @NotNull
    private final Set<UnitId> groupMembers;

    /**
     * Shared build resource resolver.
     */
    @NotNull
    private final ResourceResolver resources;

    /**
     * Shared cache-disable state.
     */
    @NotNull
    private final CacheControl cacheControl;

    /**
     * Previous-key record reader and writer.
     */
    @NotNull
    private final UnitIndex unitIndex;

    /**
     * Build cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Unlimited private-job diagnostic policy derived from the build root.
     */
    @NotNull
    private final DiagnosticPolicy jobPolicy;

    /**
     * Planned root source ids mapped to unit ids.
     */
    @NotNull
    private final Map<SourceId, UnitId> scannedRoots;

    /**
     * Creates one compile task.
     *
     * @param settings session settings
     * @param planned planned build
     * @param job compile job
     * @param keys action-key calculator
     * @param dependencies dependency results by job id
     * @param resources build resource resolver
     * @param cacheControl shared cache state
     * @param cancellation build token
     * @param jobPolicy unlimited private-job diagnostic policy
     * @param scannedRoots planned source-id map
     * @throws NullPointerException if an argument is {@code null}
     */
    CompileTask(@NotNull final BuildSettings<I> settings,
            @NotNull final PlannedBuild planned,
            @NotNull final Job.Compile job,
            @NotNull final ActionKeys keys,
            @NotNull final Map<String, Result<I>> dependencies,
            @NotNull final ResourceResolver resources,
            @NotNull final CacheControl cacheControl,
            @NotNull final Cancellation cancellation,
            @NotNull final DiagnosticPolicy jobPolicy,
            @NotNull final Map<SourceId, UnitId> scannedRoots) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.planned = Objects.requireNonNull(planned, "planned");
        this.job = Objects.requireNonNull(job, "job");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.dependencies = Map.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
        this.groupMembers = Set.copyOf(this.job.group());
        this.resources = Objects.requireNonNull(resources, "resources");
        this.cacheControl = Objects.requireNonNull(cacheControl, "cacheControl");
        this.unitIndex = new UnitIndex(settings, keys);
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.jobPolicy = Objects.requireNonNull(jobPolicy, "jobPolicy");
        this.scannedRoots = Objects.requireNonNull(scannedRoots, "scannedRoots");
    }

    /**
     * Performs cache lookup or fresh compilation.
     *
     * @param holder runner collector holder
     * @return successful task-boundary completion
     * @throws Exception if fresh compilation fails unexpectedly
     */
    @NotNull
    JobCompletion<Result<I>> call(@NotNull final JobCompletion.Holder holder) throws Exception {
        this.cancellation.checkCancelled();
        for (final UnitId member : this.job.group()) {
            if (this.planned.unitsById().get(member).source() == null) {
                return JobCompletion.succeeded(this.job.id(), Result.loadFailed(this.job), null);
            }
        }
        final SortedMap<UnitId, MemberResult<I>> dependencyMembers = this.dependencyMembers();
        final SortedMap<UnitId, ActionKeys.DependencyKey> dependencyKeys = new TreeMap<>();
        for (final Map.Entry<UnitId, MemberResult<I>> entry : dependencyMembers.entrySet()) {
            dependencyKeys.put(entry.getKey(), entry.getValue().key());
        }
        final ActionKeys.CompileKey key = this.keys.compile(
                this.job, this.planned.unitsById(), dependencyKeys);
        final RecordingResolver resolver = new RecordingResolver(
                this.resources,
                this.planned.roots(),
                this.settings.workingDirectory(),
                this.settings.environment(),
                new InputRecorder());
        final Lookup<I> lookup = this.lookup(key, resolver);
        if (lookup.hit() != null && !this.settings.verifyCache()) {
            return JobCompletion.succeeded(
                    this.job.id(), Result.cached(this.job, key, lookup.hit()), null);
        }
        final List<RebuildReason> reasons;
        if (lookup.hit() != null) {
            reasons = List.of(new RebuildReason.Forced());
        } else {
            reasons = lookup.reasons();
        }
        holder.reasons(reasons);
        final Fresh<I> fresh = this.compileFresh(holder, dependencyMembers);
        String verification = null;
        if (lookup.hit() != null) {
            verification = firstDifference(lookup.hit(), fresh);
        }
        String putFailure = null;
        if (!this.settings.verifyCache() && !this.cacheControl.disabled()) {
            this.cancellation.checkCancelled();
            if (fresh.successful()) {
                putFailure = this.put(key, fresh);
            }
            if (putFailure == null && !this.cacheControl.disabled()) {
                this.cancellation.checkCancelled();
                putFailure = this.putIndex(key, fresh);
            }
        }
        final Result<I> result = Result.compiled(
                this.job,
                key,
                reasons,
                fresh,
                lookup.corruption(),
                verification,
                putFailure);
        return JobCompletion.succeeded(this.job.id(), result, fresh.collector());
    }

    /**
     * Collects external dependency member state in unit-id order.
     *
     * @return sorted state map
     */
    @NotNull
    private SortedMap<UnitId, MemberResult<I>> dependencyMembers() {
        final SortedMap<UnitId, MemberResult<I>> result = new TreeMap<>();
        for (final String dependencyId : this.job.dependsOn()) {
            final Result<I> dependency = Objects.requireNonNull(
                    this.dependencies.get(dependencyId), "dependency result " + dependencyId);
            result.putAll(dependency.members());
        }
        return result;
    }

    /**
     * Looks up and validates one cache entry.
     *
     * @param key current action key
     * @param resolver verifier resolver
     * @return hit data or rebuild reasons
     */
    @NotNull
    private Lookup<I> lookup(@NotNull final ActionKeys.CompileKey key,
            @NotNull final RecordingResolver resolver) {
        if (this.cacheControl.disabled()) {
            return Lookup.miss(List.of(new RebuildReason.CacheDisabled()), null);
        }
        final BuildCache.Lookup lookup = this.settings.cache().get(key.key());
        if (lookup instanceof BuildCache.Miss miss) {
            final List<RebuildReason> reasons = miss.reason() instanceof RebuildReason.NoEntry
                    ? this.unitIndex.reasons(this.job, key, this.cancellation)
                    : List.of(miss.reason());
            return Lookup.miss(reasons,
                    miss.reason() instanceof RebuildReason.CacheCorrupt corrupt ? corrupt.detail() : null);
        }
        final CacheEntry entry = ((BuildCache.Hit) lookup).entry();
        for (final Map.Entry<String, String> recorded : entry.recordedEnvironment().entrySet()) {
            this.cancellation.checkCancelled();
            if (!Objects.equals(recorded.getValue(), this.settings.environment().get(recorded.getKey()))) {
                return Lookup.miss(List.of(new RebuildReason.EnvironmentChanged(recorded.getKey())), null);
            }
        }
        for (final Map.Entry<String, Digest> recorded : entry.recordedFiles().entrySet()) {
            this.cancellation.checkCancelled();
            final Digest current = resolver.replay(recorded.getKey(), this.cancellation);
            if (current == null) {
                return Lookup.miss(
                        List.of(new RebuildReason.CacheCorrupt("recorded input " + recorded.getKey())),
                        "recorded input " + recorded.getKey());
            }
            if (!recorded.getValue().equals(current)) {
                return Lookup.miss(List.of(new RebuildReason.InputFileChanged(recorded.getKey())), null);
            }
        }
        final SortedMap<Digest, byte[]> blobs = new TreeMap<>();
        for (final Digest digest : entry.blobDigests()) {
            this.cancellation.checkCancelled();
            final byte[] bytes = this.settings.cache().blob(digest);
            if (bytes == null) {
                final String detail = "missing blob " + digest.toHex();
                return Lookup.miss(List.of(new RebuildReason.CacheCorrupt(detail)), detail);
            }
            blobs.put(digest, bytes);
        }
        final JobOutputs outputs = new JobOutputs();
        for (final Map.Entry<OutputPath, Digest> output : entry.outputs().entrySet()) {
            outputs.write(output.getKey(), Objects.requireNonNull(blobs.get(output.getValue()), "output blob"));
        }
        for (final Map.Entry<OutputPath, OutputKind> artifact : entry.artifacts().entrySet()) {
            outputs.artifact(artifact.getKey(), artifact.getValue());
        }
        final SortedMap<UnitId, MemberResult<I>> members;
        try {
            members = this.decodeMembers(entry, blobs, outputs.digest());
        } catch (final InterfaceFormatException failure) {
            final String detail = "interface: " + failure.getMessage();
            return Lookup.miss(List.of(new RebuildReason.CacheCorrupt(detail)), detail);
        }
        final byte[] diagnosticBytes = Objects.requireNonNull(
                blobs.get(entry.diagnosticsDigest()), "diagnostics blob");
        final DiagnosticsBlob.Replay replay = DiagnosticsBlob.replay(
                diagnosticBytes,
                this.planned.sources(),
                this.planned.unitsById(),
                resolver,
                this.settings.codes(),
                this.cancellation);
        if (!replay.exact()) {
            final String detail = "diagnostics: " + replay.detail();
            return Lookup.miss(List.of(new RebuildReason.CacheCorrupt(detail)), detail);
        }
        final Hit<I> hit = new Hit<>(
                outputs,
                members,
                Objects.requireNonNull(replay.diagnostics(), "replayed diagnostics"),
                entry,
                diagnosticBytes);
        return Lookup.hit(hit);
    }

    /**
     * Decodes cached member interfaces and builds dependency-visible member results.
     *
     * @param entry cache metadata
     * @param blobs loaded blobs
     * @param outputsDigest output-set digest
     * @return member state in group order
     * @throws InterfaceFormatException if cached interface bytes are absent or malformed
     */
    @NotNull
    private SortedMap<UnitId, MemberResult<I>> decodeMembers(@NotNull final CacheEntry entry,
            @NotNull final SortedMap<Digest, byte[]> blobs,
            @NotNull final Digest outputsDigest) {
        final InterfaceCodec<I> codec = this.settings.codec();
        final Digest interfaceDigest = entry.interfaceDigest();
        if (codec == null) {
            if (interfaceDigest != null) {
                throw new InterfaceFormatException("unexpected");
            }
            final SortedMap<UnitId, MemberResult<I>> result = new TreeMap<>();
            for (final UnitId member : this.job.group()) {
                result.put(member, MemberResult.success(null, null, outputsDigest));
            }
            return result;
        }
        final List<byte[]> memberBlobs;
        if (this.job.group().size() == 1) {
            final List<byte[]> singleton = new ArrayList<>(1);
            singleton.add(interfaceDigest == null ? null
                    : Objects.requireNonNull(blobs.get(interfaceDigest), "interface blob"));
            memberBlobs = Collections.unmodifiableList(singleton);
        } else if (interfaceDigest == null) {
            throw new InterfaceFormatException("missing group container");
        } else {
            memberBlobs = InterfaceBlobs.ungroup(
                    Objects.requireNonNull(blobs.get(interfaceDigest), "group blob"), this.job.group());
        }
        final SortedMap<UnitId, MemberResult<I>> result = new TreeMap<>();
        for (int index = 0; index < this.job.group().size(); index++) {
            this.cancellation.checkCancelled();
            final byte[] blob = memberBlobs.get(index);
            if (blob == null) {
                result.put(this.job.group().get(index), MemberResult.success(null, null, outputsDigest));
            } else {
                final I value = InterfaceBlobs.decode(blob, codec);
                result.put(this.job.group().get(index), MemberResult.success(value, blob, outputsDigest));
            }
        }
        return result;
    }

    /**
     * Compiles all group members sequentially with one collector and output buffer.
     *
     * @param holder runner collector holder
     * @param external external dependency state
     * @return fresh result
     * @throws NullPointerException if a compiler returns {@code null}
     * @throws Exception if a compiler or context close operation fails unexpectedly
     */
    @NotNull
    private Fresh<I> compileFresh(@NotNull final JobCompletion.Holder holder,
            @NotNull final SortedMap<UnitId, MemberResult<I>> external) throws Exception {
        final Diagnostics collector = Diagnostics.builder().policy(this.jobPolicy).build();
        holder.diagnostics(collector);
        final JobOutputs outputs = new JobOutputs();
        final InputRecorder recorder = new InputRecorder();
        final RecordingResolver resolver = new RecordingResolver(
                this.resources,
                this.planned.roots(),
                this.settings.workingDirectory(),
                this.settings.environment(),
                recorder);
        final SortedMap<UnitId, MemberResult<I>> members = new TreeMap<>();
        final Map<UnitId, I> available = new HashMap<>();
        if (this.settings.codec() != null) {
            for (final Map.Entry<UnitId, MemberResult<I>> entry : external.entrySet()) {
                if (entry.getValue().value() != null && !entry.getValue().failed()) {
                    available.put(entry.getKey(), entry.getValue().value());
                }
            }
        }
        UnitId unorderedUnit = null;
        String unorderedField = null;
        for (final UnitId member : this.job.group()) {
            this.cancellation.checkCancelled();
            final LoadedUnit unit = this.planned.unitsById().get(member);
            final int errorsBefore = collector.errorCount();
            UnitResult<I> compiled = null;
            boolean vouchedFatal = false;
            try (RecordingUnitContext<I> context = new RecordingUnitContext<>(
                    member,
                    Objects.requireNonNull(unit.source(), "loaded source"),
                    this.planned.sources(),
                    collector,
                    this.settings.options(),
                    outputs,
                    this.cancellation,
                    unit.dependencies(),
                    this.groupMembers,
                    available,
                    resolver)) {
                try {
                    compiled = this.settings.compiler().compile(context);
                } catch (final FatalDiagnosticException fatal) {
                    if (!collector.vouchesFor(fatal.proof())) {
                        throw fatal;
                    }
                    vouchedFatal = true;
                }
            }
            if (compiled == null && !vouchedFatal) {
                throw new NullPointerException("unit compiler returned null for " + member.toWire());
            }
            final boolean failed = collector.errorCount() > errorsBefore || vouchedFatal;
            if (failed || this.settings.codec() == null || compiled.interfaceValue() == null) {
                members.put(member, failed
                        ? MemberResult.failed(outputs.digest())
                        : MemberResult.success(null, null, outputs.digest()));
                continue;
            }
            try {
                final InterfaceBlobs.EncodedMember<I> encoded = InterfaceBlobs.encode(
                        compiled.interfaceValue(), this.settings.codec());
                final MemberResult<I> result = MemberResult.success(
                        encoded.value(), encoded.blob(), outputs.digest(), encoded.exports());
                members.put(member, result);
                available.put(member, encoded.value());
            } catch (final UnorderedCollectionException unordered) {
                unorderedUnit = member;
                unorderedField = unordered.field();
                members.put(member, MemberResult.failed(outputs.digest()));
            }
        }
        final DiagnosticList diagnostics = collector.finish();
        final Digest outputsDigest = outputs.digest();
        for (final Map.Entry<UnitId, MemberResult<I>> entry : members.entrySet()) {
            entry.setValue(entry.getValue().withOutputsDigest(outputsDigest));
        }
        return new Fresh<>(
                outputs,
                members,
                diagnostics,
                collector,
                recorder,
                this.planned.sources(),
                resolver,
                unorderedUnit,
                unorderedField,
                diagnostics.hasErrors() || unorderedUnit != null);
    }

    /**
     * Stores a successful fresh result and returns a stable put-failure reason when storage fails.
     *
     * @param key action key
     * @param fresh fresh result
     * @return failure reason or {@code null}
     */
    @Nullable
    private String put(@NotNull final ActionKeys.CompileKey key, @NotNull final Fresh<I> fresh) {
        final RecordingResolver resolver = new RecordingResolver(
                this.resources,
                this.planned.roots(),
                this.settings.workingDirectory(),
                this.settings.environment(),
                fresh.recorder());
        final byte[] diagnostics = DiagnosticsBlob.write(
                fresh.diagnostics(),
                this.planned.sources(),
                this.scannedRoots,
                this.groupMembers,
                resolver,
                this.settings.codes(),
                this.cancellation);
        if (diagnostics == null) {
            return null;
        }
        final SortedMap<Digest, byte[]> blobs = new TreeMap<>();
        final CacheEntry.Builder entry = CacheEntry.builder();
        for (final Map.Entry<OutputPath, byte[]> output : fresh.outputs().snapshot().entrySet()) {
            final Digest digest = Digest.of(output.getValue());
            blobs.put(digest, output.getValue());
            entry.output(output.getKey(), digest);
        }
        for (final Map.Entry<OutputPath, OutputKind> artifact : fresh.outputs().artifacts().entrySet()) {
            entry.artifact(artifact.getKey(), artifact.getValue());
        }
        final List<byte[]> memberBlobs = new ArrayList<>(this.job.group().size());
        for (final UnitId member : this.job.group()) {
            final MemberResult<I> result = fresh.members().get(member);
            final byte[] blob = result.blob();
            memberBlobs.add(blob);
            for (final Map.Entry<String, Digest> export : result.exports().entrySet()) {
                entry.exportDigest(member.toWire() + '#' + export.getKey(), export.getValue());
            }
        }
        if (this.settings.codec() != null) {
            final byte[] interfaceBlob = this.job.group().size() == 1
                    ? memberBlobs.getFirst()
                    : InterfaceBlobs.group(this.job.group(), memberBlobs);
            if (interfaceBlob != null) {
                final Digest digest = Digest.of(interfaceBlob);
                blobs.put(digest, interfaceBlob);
                entry.interfaceDigest(digest);
            }
        }
        final Digest diagnosticDigest = Digest.of(diagnostics);
        blobs.put(diagnosticDigest, diagnostics);
        entry.diagnosticsDigest(diagnosticDigest);
        for (final Map.Entry<String, Digest> input : fresh.recorder().files().entrySet()) {
            entry.recordedFile(input.getKey(), input.getValue());
        }
        for (final Map.Entry<String, String> environment : fresh.recorder().environment().entrySet()) {
            entry.recordedEnvironment(environment.getKey(), environment.getValue());
        }
        try {
            this.settings.cache().put(key.key(), CacheWrite.of(entry.build(), blobs));
            return null;
        } catch (final IOException | UncheckedIOException failure) {
            final String reason = de.splatgames.aether.nodes.driver.internal.IoReasons.of(failure);
            this.cacheControl.disable();
            return reason;
        }
    }

    /**
     * Stores the fresh group's rebuild index and returns a stable put-failure reason when storage fails.
     *
     * @param key action-key parts
     * @param fresh fresh compilation result
     * @return failure reason or {@code null}
     */
    @Nullable
    private String putIndex(@NotNull final ActionKeys.CompileKey key, @NotNull final Fresh<I> fresh) {
        try {
            this.unitIndex.put(this.job, key, !fresh.successful());
            return null;
        } catch (final IOException | UncheckedIOException failure) {
            final String reason = de.splatgames.aether.nodes.driver.internal.IoReasons.of(failure);
            this.cacheControl.disable();
            return reason;
        }
    }

    /**
     * Finds the first deterministic difference between a hit and fresh compilation.
     *
     * @param hit validated hit
     * @param fresh fresh compilation
     * @return mismatch detail or {@code null}
     */
    @Nullable
    private String firstDifference(@NotNull final Hit<I> hit, @NotNull final Fresh<I> fresh) {
        final SortedMap<OutputPath, byte[]> cached = hit.outputs().snapshot();
        final SortedMap<OutputPath, byte[]> compiled = fresh.outputs().snapshot();
        if (!cached.keySet().equals(compiled.keySet())) {
            final OutputPath path = firstDifferentPath(cached, compiled);
            return "output " + path.value() + " differs";
        }
        for (final OutputPath path : cached.keySet()) {
            if (!java.util.Arrays.equals(cached.get(path), compiled.get(path))) {
                return "output " + path.value() + " differs";
            }
        }
        if (!hit.outputs().artifacts().equals(fresh.outputs().artifacts())) {
            return "artifact kinds differ";
        }
        for (final Map.Entry<UnitId, MemberResult<I>> member : hit.members().entrySet()) {
            final MemberResult<I> current = fresh.members().get(member.getKey());
            if (!Objects.equals(member.getValue().blobDigest(), current.blobDigest())) {
                return "interface of " + member.getKey().toWire() + " differs";
            }
        }
        final byte[] freshBlob = DiagnosticsBlob.write(
                fresh.diagnostics(),
                fresh.sourceMap(),
                this.scannedRoots,
                this.groupMembers,
                fresh.resolver(),
                this.settings.codes(),
                this.cancellation);
        if (freshBlob == null || !Digest.of(hit.diagnosticsBlob()).equals(Digest.of(freshBlob))) {
            return "diagnostics differ";
        }
        return null;
    }

    /**
     * Returns one deterministic differing output path.
     *
     * @param first first map
     * @param second second map
     * @return smallest path in the symmetric key difference
     * @throws IllegalStateException if the key sets do not differ
     */
    @NotNull
    private static OutputPath firstDifferentPath(@NotNull final SortedMap<OutputPath, byte[]> first,
            @NotNull final SortedMap<OutputPath, byte[]> second) {
        final java.util.SortedSet<OutputPath> paths = new java.util.TreeSet<>(first.keySet());
        paths.addAll(second.keySet());
        for (final OutputPath path : paths) {
            if (!first.containsKey(path) || !second.containsKey(path)) {
                return path;
            }
        }
        throw new IllegalStateException("output key sets do not differ");
    }

    /**
     * Holds shared cache-disable state after the first failed write.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class CacheControl {

        /**
         * Whether later lookups and puts are disabled.
         */
        private volatile boolean disabled;

        /**
         * Creates enabled state.
         */
        CacheControl() {
        }

        /**
         * Returns whether cache use is disabled.
         *
         * @return state flag
         */
        boolean disabled() {
            return this.disabled;
        }

        /**
         * Disables all later cache operations.
         */
        void disable() {
            this.disabled = true;
        }
    }

    /**
     * Carries one member's dependency-facing state.
     *
     * @param <I> interface type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class MemberResult<I> {

        /**
         * Decoded interface or {@code null}.
         */
        @Nullable
        private final I value;

        /**
         * Encoded member blob or {@code null}.
         */
        @Nullable
        private final byte[] blob;

        /**
         * Export digests.
         */
        @NotNull
        private final SortedMap<String, Digest> exports;

        /**
         * Dependency job output digest.
         */
        @NotNull
        private final Digest outputsDigest;

        /**
         * Whether compilation failed.
         */
        private final boolean failed;

        /**
         * Stores immutable member state.
         *
         * @param value decoded interface
         * @param blob encoded interface
         * @param exports export digests
         * @param outputsDigest output digest
         * @param failed failure flag
         * @throws NullPointerException if {@code exports} or {@code outputsDigest} is {@code null}
         */
        private MemberResult(@Nullable final I value,
                @Nullable final byte[] blob,
                @NotNull final Map<String, Digest> exports,
                @NotNull final Digest outputsDigest,
                final boolean failed) {
            this.value = value;
            this.blob = blob == null ? null : blob.clone();
            this.exports = Collections.unmodifiableSortedMap(new TreeMap<>(exports));
            this.outputsDigest = Objects.requireNonNull(outputsDigest, "outputsDigest");
            this.failed = failed;
        }

        /**
         * Creates successful state without exports.
         *
         * @param <I> interface type
         * @param value decoded interface
         * @param blob encoded blob
         * @param outputsDigest output digest
         * @return member state
         */
        @NotNull
        static <I> MemberResult<I> success(@Nullable final I value,
                @Nullable final byte[] blob,
                @NotNull final Digest outputsDigest) {
            return success(value, blob, outputsDigest, Map.of());
        }

        /**
         * Creates successful state with exports.
         *
         * @param <I> interface type
         * @param value decoded interface
         * @param blob encoded blob
         * @param outputsDigest output digest
         * @param exports export digests
         * @return member state
         */
        @NotNull
        static <I> MemberResult<I> success(@Nullable final I value,
                @Nullable final byte[] blob,
                @NotNull final Digest outputsDigest,
                @NotNull final Map<String, Digest> exports) {
            return new MemberResult<>(value, blob, exports, outputsDigest, false);
        }

        /**
         * Creates failed state.
         *
         * @param <I> interface type
         * @param outputsDigest output digest
         * @return failed member state
         */
        @NotNull
        static <I> MemberResult<I> failed(@NotNull final Digest outputsDigest) {
            return new MemberResult<>(null, null, Map.of(), outputsDigest, true);
        }

        /**
         * Returns the decoded interface.
         *
         * @return decoded interface or {@code null}
         */
        @Nullable
        I value() {
            return this.value;
        }

        /**
         * Returns a copy of the member blob.
         *
         * @return copied member blob or {@code null}
         */
        byte @Nullable [] blob() {
            return this.blob == null ? null : this.blob.clone();
        }

        /**
         * Returns the member-blob digest.
         *
         * @return member blob digest or {@code null}
         */
        @Nullable
        Digest blobDigest() {
            return this.blob == null ? null : Digest.of(this.blob);
        }

        /**
         * Returns the export digests.
         *
         * @return immutable export digests
         */
        @NotNull
        @Unmodifiable
        SortedMap<String, Digest> exports() {
            return this.exports;
        }

        /**
         * Reports whether the member failed.
         *
         * @return whether the member failed
         */
        boolean failed() {
            return this.failed;
        }

        /**
         * Returns equivalent member state with the final complete-job output digest.
         *
         * @param digest complete job output digest
         * @return updated immutable state
         */
        @NotNull
        MemberResult<I> withOutputsDigest(@NotNull final Digest digest) {
            return new MemberResult<>(this.value, this.blob, this.exports, digest, this.failed);
        }

        /**
         * Creates the dependency key part.
         *
         * @return dependency key part
         */
        @NotNull
        ActionKeys.DependencyKey key() {
            return new ActionKeys.DependencyKey(this.blobDigest(), this.outputsDigest, this.failed);
        }
    }

    /**
     * Carries a compile job result to the scheduler.
     *
     * @param <I> interface type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Result<I> {

        /**
         * Compile job.
         */
        @NotNull
        private final Job.Compile job;

        /**
         * Computed action key or {@code null} for a failed load.
         */
        @Nullable
        private final ActionKeys.CompileKey key;

        /**
         * Ordered rebuild reasons.
         */
        @NotNull
        private final List<RebuildReason> reasons;

        /**
         * Whether this result came from cache.
         */
        private final boolean cached;

        /**
         * Output buffer.
         */
        @NotNull
        private final JobOutputs outputs;

        /**
         * Member states.
         */
        @NotNull
        private final SortedMap<UnitId, MemberResult<I>> members;

        /**
         * Finished diagnostics.
         */
        @NotNull
        private final DiagnosticList diagnostics;

        /**
         * Corrupt-hit detail to warn about.
         */
        @Nullable
        private final String corruption;

        /**
         * Cache verification mismatch.
         */
        @Nullable
        private final String verification;

        /**
         * Cache put failure reason.
         */
        @Nullable
        private final String putFailure;

        /**
         * Unordered-codec unit.
         */
        @Nullable
        private final UnitId unorderedUnit;

        /**
         * Unordered-codec field.
         */
        @Nullable
        private final String unorderedField;

        /**
         * Whether source loading failed before an action key.
         */
        private final boolean loadFailed;

        /**
         * Whether fresh compilation had an error.
         */
        private final boolean failed;

        /**
         * Stores one immutable scheduler handoff.
         *
         * @param job compile job
         * @param key action key
         * @param reasons rebuild reasons
         * @param cached cache-hit flag
         * @param outputs outputs
         * @param members member states
         * @param diagnostics diagnostics
         * @param corruption corruption detail
         * @param verification verification detail
         * @param putFailure put failure reason
         * @param unorderedUnit unordered-codec unit
         * @param unorderedField unordered-codec field
         * @param loadFailed load-failure flag
         * @param failed compile-failure flag
         * @throws NullPointerException if a mandatory component is {@code null}
         */
        private Result(@NotNull final Job.Compile job,
                @Nullable final ActionKeys.CompileKey key,
                @NotNull final List<RebuildReason> reasons,
                final boolean cached,
                @NotNull final JobOutputs outputs,
                @NotNull final SortedMap<UnitId, MemberResult<I>> members,
                @NotNull final DiagnosticList diagnostics,
                @Nullable final String corruption,
                @Nullable final String verification,
                @Nullable final String putFailure,
                @Nullable final UnitId unorderedUnit,
                @Nullable final String unorderedField,
                final boolean loadFailed,
                final boolean failed) {
            this.job = Objects.requireNonNull(job, "job");
            this.key = key;
            this.reasons = List.copyOf(reasons);
            this.cached = cached;
            this.outputs = Objects.requireNonNull(outputs, "outputs");
            this.members = Collections.unmodifiableSortedMap(new TreeMap<>(members));
            this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
            this.corruption = corruption;
            this.verification = verification;
            this.putFailure = putFailure;
            this.unorderedUnit = unorderedUnit;
            this.unorderedField = unorderedField;
            this.loadFailed = loadFailed;
            this.failed = failed;
        }

        /**
         * Creates failed-load state.
         *
         * @param <I> interface type
         * @param job compile job
         * @return failed-load result
         */
        @NotNull
        static <I> Result<I> loadFailed(@NotNull final Job.Compile job) {
            final SortedMap<UnitId, MemberResult<I>> members = new TreeMap<>();
            final Digest empty = new JobOutputs().digest();
            for (final UnitId member : job.group()) {
                members.put(member, MemberResult.failed(empty));
            }
            return new Result<>(job, null, List.of(), false, new JobOutputs(), members,
                    DiagnosticList.empty(), null, null, null, null, null, true, true);
        }

        /**
         * Creates replayed state.
         *
         * @param <I> interface type
         * @param job compile job
         * @param key action key
         * @param hit validated hit
         * @return cached result
         */
        @NotNull
        static <I> Result<I> cached(@NotNull final Job.Compile job,
                @NotNull final ActionKeys.CompileKey key,
                @NotNull final Hit<I> hit) {
            return new Result<>(job, key, List.of(), true, hit.outputs(), hit.members(), hit.diagnostics(),
                    null, null, null, null, null, false, hit.diagnostics().hasErrors());
        }

        /**
         * Creates fresh state.
         *
         * @param <I> interface type
         * @param job compile job
         * @param key action key
         * @param reasons rebuild reasons
         * @param fresh fresh result
         * @param corruption rejected-hit detail
         * @param verification verification mismatch
         * @param putFailure cache put failure
         * @return compiled result
         */
        @NotNull
        static <I> Result<I> compiled(@NotNull final Job.Compile job,
                @NotNull final ActionKeys.CompileKey key,
                @NotNull final List<RebuildReason> reasons,
                @NotNull final Fresh<I> fresh,
                @Nullable final String corruption,
                @Nullable final String verification,
                @Nullable final String putFailure) {
            return new Result<>(job, key, reasons, false, fresh.outputs(), fresh.members(), fresh.diagnostics(),
                    corruption, verification, putFailure, fresh.unorderedUnit(), fresh.unorderedField(),
                    false, fresh.failed());
        }

        /**
         * Returns the compile job.
         *
         * @return compile job
         */
        @NotNull
        Job.Compile job() {
            return this.job;
        }

        /**
         * Returns the computed key.
         *
         * @return computed key or {@code null}
         */
        @Nullable
        ActionKeys.CompileKey key() {
            return this.key;
        }

        /**
         * Returns the rebuild reasons.
         *
         * @return rebuild reasons
         */
        @NotNull
        @Unmodifiable
        List<RebuildReason> reasons() {
            return this.reasons;
        }

        /**
         * Reports whether the result came from cache.
         *
         * @return cache-hit flag
         */
        boolean cached() {
            return this.cached;
        }

        /**
         * Returns the output buffer.
         *
         * @return output buffer
         */
        @NotNull
        JobOutputs outputs() {
            return this.outputs;
        }

        /**
         * Returns immutable member state.
         *
         * @return immutable member state
         */
        @NotNull
        @Unmodifiable
        SortedMap<UnitId, MemberResult<I>> members() {
            return this.members;
        }

        /**
         * Returns the finished diagnostics.
         *
         * @return finished diagnostics
         */
        @NotNull
        DiagnosticList diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns cache-corruption detail.
         *
         * @return corruption detail or {@code null}
         */
        @Nullable
        String corruption() {
            return this.corruption;
        }

        /**
         * Returns cache-verification detail.
         *
         * @return verification detail or {@code null}
         */
        @Nullable
        String verification() {
            return this.verification;
        }

        /**
         * Returns the cache-put failure reason.
         *
         * @return put failure reason or {@code null}
         */
        @Nullable
        String putFailure() {
            return this.putFailure;
        }

        /**
         * Returns the unit whose codec used an unordered collection.
         *
         * @return unordered-codec unit or {@code null}
         */
        @Nullable
        UnitId unorderedUnit() {
            return this.unorderedUnit;
        }

        /**
         * Returns the field whose codec used an unordered collection.
         *
         * @return unordered-codec field or {@code null}
         */
        @Nullable
        String unorderedField() {
            return this.unorderedField;
        }

        /**
         * Reports whether source loading failed.
         *
         * @return load-failure flag
         */
        boolean loadFailed() {
            return this.loadFailed;
        }

        /**
         * Reports whether compilation failed.
         *
         * @return compile failure flag
         */
        boolean failed() {
            return this.failed;
        }
    }

    /**
     * Carries fresh compilation state before optional cache storage.
     *
     * @param <T> interface type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Fresh<T> {

        /**
         * Fresh outputs.
         */
        @NotNull
        private final JobOutputs outputs;

        /**
         * Fresh members.
         */
        @NotNull
        private final SortedMap<UnitId, MemberResult<T>> members;

        /**
         * Fresh diagnostics.
         */
        @NotNull
        private final DiagnosticList diagnostics;

        /**
         * Finished collector retained for holder identity.
         */
        @NotNull
        private final Diagnostics collector;

        /**
         * Recorded inputs.
         */
        @NotNull
        private final InputRecorder recorder;

        /**
         * Source map used by diagnostics.
         */
        @NotNull
        private final de.splatgames.aether.nodes.source.SourceMap sourceMap;

        /**
         * Recording resolver used by diagnostics.
         */
        @NotNull
        private final RecordingResolver resolver;

        /**
         * Unordered-codec unit.
         */
        @Nullable
        private final UnitId unorderedUnit;

        /**
         * Unordered-codec field.
         */
        @Nullable
        private final String unorderedField;

        /**
         * Failure flag.
         */
        private final boolean failed;

        /**
         * Stores fresh state.
         *
         * @param outputs output buffer
         * @param members member state
         * @param diagnostics diagnostics
         * @param collector collector
         * @param recorder inputs
         * @param sourceMap source map
         * @param resolver recording resolver
         * @param unorderedUnit unordered-codec unit
         * @param unorderedField unordered field
         * @param failed failure flag
         * @throws NullPointerException if a mandatory component is {@code null}
         */
        Fresh(@NotNull final JobOutputs outputs,
                @NotNull final SortedMap<UnitId, MemberResult<T>> members,
                @NotNull final DiagnosticList diagnostics,
                @NotNull final Diagnostics collector,
                @NotNull final InputRecorder recorder,
                @NotNull final de.splatgames.aether.nodes.source.SourceMap sourceMap,
                @NotNull final RecordingResolver resolver,
                @Nullable final UnitId unorderedUnit,
                @Nullable final String unorderedField,
                final boolean failed) {
            this.outputs = Objects.requireNonNull(outputs, "outputs");
            this.members = Objects.requireNonNull(members, "members");
            this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
            this.collector = Objects.requireNonNull(collector, "collector");
            this.recorder = Objects.requireNonNull(recorder, "recorder");
            this.sourceMap = Objects.requireNonNull(sourceMap, "sourceMap");
            this.resolver = Objects.requireNonNull(resolver, "resolver");
            this.unorderedUnit = unorderedUnit;
            this.unorderedField = unorderedField;
            this.failed = failed;
        }

        /**
         * Returns fresh outputs.
         *
         * @return outputs
         */
        @NotNull
        JobOutputs outputs() {
            return this.outputs;
        }

        /**
         * Returns fresh member state.
         *
         * @return members
         */
        @NotNull
        SortedMap<UnitId, MemberResult<T>> members() {
            return this.members;
        }

        /**
         * Returns fresh diagnostics.
         *
         * @return diagnostics
         */
        @NotNull
        DiagnosticList diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns the finished collector.
         *
         * @return collector
         */
        @NotNull
        Diagnostics collector() {
            return this.collector;
        }

        /**
         * Returns recorded inputs.
         *
         * @return inputs
         */
        @NotNull
        InputRecorder recorder() {
            return this.recorder;
        }

        /**
         * Returns the unordered-codec unit.
         *
         * @return unordered unit
         */
        @Nullable
        UnitId unorderedUnit() {
            return this.unorderedUnit;
        }

        /**
         * Returns the unordered-codec field.
         *
         * @return unordered field
         */
        @Nullable
        String unorderedField() {
            return this.unorderedField;
        }

        /**
         * Reports whether fresh compilation failed.
         *
         * @return failure flag
         */
        boolean failed() {
            return this.failed;
        }

        /**
         * Reports whether cache storage is allowed.
         *
         * @return whether cache storage is allowed
         */
        boolean successful() {
            return !this.failed;
        }

        /**
         * Returns the source map.
         *
         * @return source map
         */
        @NotNull
        de.splatgames.aether.nodes.source.SourceMap sourceMap() {
            return this.sourceMap;
        }

        /**
         * Returns the recording resolver.
         *
         * @return resolver
         */
        @NotNull
        RecordingResolver resolver() {
            return this.resolver;
        }
    }

    /**
     * Carries a fully validated hit.
     *
     * @param <I> interface type
     * @param outputs replayed outputs
     * @param members replayed member state
     * @param diagnostics replayed diagnostics
     * @param entry entry metadata
     * @param diagnosticsBlob raw diagnostic bytes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Hit<I>(@NotNull JobOutputs outputs,
            @NotNull SortedMap<UnitId, MemberResult<I>> members,
            @NotNull DiagnosticList diagnostics,
            @NotNull CacheEntry entry,
            byte @NotNull [] diagnosticsBlob) {

        /**
         * Validates and copies hit state.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Hit {
            Objects.requireNonNull(outputs, "outputs");
            members = Collections.unmodifiableSortedMap(new TreeMap<>(members));
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(entry, "entry");
            diagnosticsBlob = diagnosticsBlob.clone();
        }

        /**
         * Returns a copy of the diagnostics blob.
         *
         * @return copied diagnostics blob
         */
        @Override
        public byte @NotNull [] diagnosticsBlob() {
            return this.diagnosticsBlob.clone();
        }
    }

    /**
     * Carries either a cache hit or reasons for fresh compilation.
     *
     * @param <I> interface type
     * @param hit validated hit or {@code null}
     * @param reasons rebuild reasons
     * @param corruption warning detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Lookup<I>(@Nullable Hit<I> hit,
            @NotNull List<RebuildReason> reasons,
            @Nullable String corruption) {

        /**
         * Validates lookup state.
         *
         * @throws NullPointerException if {@code reasons} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Lookup {
            reasons = List.copyOf(reasons);
        }

        /**
         * Creates a hit.
         *
         * @param <I> interface type
         * @param hit hit data
         * @return lookup
         * @throws NullPointerException if {@code hit} is {@code null}
         */
        @NotNull
        static <I> Lookup<I> hit(@NotNull final Hit<I> hit) {
            return new Lookup<>(Objects.requireNonNull(hit, "hit"), List.of(), null);
        }

        /**
         * Creates a miss.
         *
         * @param <I> interface type
         * @param reasons rebuild reasons
         * @param corruption warning detail
         * @return lookup
         */
        @NotNull
        static <I> Lookup<I> miss(@NotNull final List<RebuildReason> reasons,
                @Nullable final String corruption) {
            return new Lookup<>(null, reasons, corruption);
        }
    }
}
