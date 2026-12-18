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
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Stores the most recent compile-key parts for a group and derives deterministic cache-miss explanations.
 *
 * <p>The index is advisory: absent, malformed, incomplete, or unreadable records degrade to a plain no-entry reason.
 * Index records never affect action keys or whether compilation runs. Values are encoded as compact JSON and stored as
 * the sole blob of an otherwise empty cache entry.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnitIndex {

    /**
     * Session settings supplying the cache and compiler language.
     */
    @NotNull
    private final BuildSettings<?> settings;

    /**
     * Session key parts supplying compiler and option fingerprints.
     */
    @NotNull
    private final ActionKeys keys;

    /**
     * Creates a build-local index accessor.
     *
     * @param settings session settings
     * @param keys session key parts
     * @throws NullPointerException if an argument is {@code null}
     */
    UnitIndex(@NotNull final BuildSettings<?> settings, @NotNull final ActionKeys keys) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    /**
     * Explains a no-entry action lookup by comparing the current and previous group-key parts.
     *
     * @param job current compile group
     * @param key current compile-key parts
     * @param cancellation cancellation token used while parsing an index blob
     * @return non-empty ordered rebuild reasons
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    List<RebuildReason> reasons(@NotNull final Job.Compile job,
            @NotNull final ActionKeys.CompileKey key,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(cancellation, "cancellation");
        final Record previous = this.read(job, cancellation);
        if (previous == null) {
            return List.of(new RebuildReason.NoEntry());
        }
        final Record current = this.current(key, false);
        final List<RebuildReason> reasons = new ArrayList<>();
        if (!current.compiler().equals(previous.compiler())) {
            reasons.add(new RebuildReason.CompilerChanged());
        }
        final SortedSet<String> options = union(current.options(), previous.options());
        for (final String option : options) {
            if (!Objects.equals(current.options().get(option), previous.options().get(option))) {
                reasons.add(new RebuildReason.OptionChanged(option));
            }
        }
        if (!current.sources().equals(previous.sources())) {
            reasons.add(new RebuildReason.SourceChanged());
        }
        final SortedSet<UnitId> dependencies = union(current.dependencies(), previous.dependencies());
        for (final UnitId dependency : dependencies) {
            if (!Objects.equals(
                    current.dependencies().get(dependency), previous.dependencies().get(dependency))) {
                reasons.add(new RebuildReason.DependencyInterfaceChanged(dependency));
            }
        }
        if (!reasons.isEmpty()) {
            return List.copyOf(reasons);
        }
        return previous.failed()
                ? List.of(new RebuildReason.PreviousFailure())
                : List.of(new RebuildReason.NoEntry());
    }

    /**
     * Stores current key parts as the only blob of an index cache entry.
     *
     * @param job compiled group
     * @param key current compile-key parts
     * @param failed whether fresh compilation failed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the cache cannot store the index record
     */
    void put(@NotNull final Job.Compile job,
            @NotNull final ActionKeys.CompileKey key,
            final boolean failed) throws IOException {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(key, "key");
        final byte[] bytes = encode(this.current(key, failed));
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        this.settings.cache().put(this.indexKey(job), CacheWrite.of(entry, Map.of(digest, bytes)));
    }

    /**
     * Reads and validates the previous group index record.
     *
     * @param job compile group
     * @param cancellation cancellation token
     * @return previous record, or {@code null} when absent or unreadable
     */
    @Nullable
    private Record read(@NotNull final Job.Compile job,
            @NotNull final Cancellation cancellation) {
        final BuildCache.Lookup lookup = this.settings.cache().get(this.indexKey(job));
        if (!(lookup instanceof BuildCache.Hit hit)) {
            return null;
        }
        final CacheEntry entry = hit.entry();
        if (!entry.outputs().isEmpty()
                || !entry.artifacts().isEmpty()
                || entry.interfaceDigest() != null
                || !entry.exportDigests().isEmpty()
                || !entry.recordedFiles().isEmpty()
                || !entry.recordedEnvironment().isEmpty()
                || entry.blobDigests().size() != 1) {
            return null;
        }
        final byte[] bytes = this.settings.cache().blob(entry.diagnosticsDigest());
        return bytes == null ? null : decode(bytes, cancellation);
    }

    /**
     * Creates the stable per-language, per-first-member index key.
     *
     * @param job compile group
     * @return index action key
     */
    @NotNull
    private ActionKey indexKey(@NotNull final Job.Compile job) {
        return KeyWriter.start("aether-nodes/unit-index/v1")
                .put("compiler.language", this.settings.salt().language())
                .put("group", job.group().getFirst().toWire())
                .finish();
    }

    /**
     * Snapshots current compiler, option, source, and dependency key parts.
     *
     * @param key compile-key parts
     * @param failed failure flag
     * @return immutable index record
     */
    @NotNull
    private Record current(@NotNull final ActionKeys.CompileKey key, final boolean failed) {
        final SortedMap<UnitId, String> dependencies = new TreeMap<>();
        for (final Map.Entry<UnitId, ActionKeys.DependencyKey> entry : key.dependencies().entrySet()) {
            final ActionKeys.DependencyKey dependency = entry.getValue();
            dependencies.put(entry.getKey(), dependency.failed()
                    ? "failed"
                    : Objects.requireNonNull(dependency.effectiveDigest(), "dependency digest").toHex());
        }
        return new Record(
                failed,
                this.keys.compilerPart(),
                this.keys.optionDigests(),
                key.sources(),
                dependencies);
    }

    /**
     * Encodes one index record as compact JSON with deterministic field and map order.
     *
     * @param record index record
     * @return strict UTF-8 bytes
     */
    private static byte @NotNull [] encode(@NotNull final Record record) {
        final JsonWriter writer = JsonWriter.compact().beginObject()
                .name("version").value(1L)
                .name("failed").value(record.failed())
                .name("compiler").value(record.compiler().toHex())
                .name("options").beginObject();
        for (final Map.Entry<String, Digest> option : record.options().entrySet()) {
            writer.name(option.getKey()).value(option.getValue().toHex());
        }
        writer.endObject().name("sources").beginObject();
        for (final Map.Entry<UnitId, Digest> source : record.sources().entrySet()) {
            writer.name(source.getKey().toWire()).value(source.getValue().toHex());
        }
        writer.endObject().name("dependencies").beginObject();
        for (final Map.Entry<UnitId, String> dependency : record.dependencies().entrySet()) {
            writer.name(dependency.getKey().toWire()).value(dependency.getValue());
        }
        return writer.endObject().endObject().toUtf8();
    }

    /**
     * Decodes a strictly shaped index record without exposing malformed cache content.
     *
     * @param bytes candidate JSON bytes
     * @param cancellation cancellation token
     * @return decoded record, or {@code null} when malformed
     */
    @Nullable
    private static Record decode(@NotNull final byte @NotNull [] bytes,
            @NotNull final Cancellation cancellation) {
        final JsonParseResult parsed = Json.readUtf8(bytes, de.splatgames.aether.nodes.json.JsonLimits.defaults(),
                cancellation);
        final JsonValue value = parsed.value();
        if (!(value instanceof JsonObject object)
                || object.size() != 6
                || !(object.find("version") instanceof JsonNumber version)
                || !version.lexeme().equals("1")
                || !(object.find("failed") instanceof JsonBoolean failed)
                || !(object.find("compiler") instanceof JsonString compiler)
                || !(object.find("options") instanceof JsonObject options)
                || !(object.find("sources") instanceof JsonObject sources)
                || !(object.find("dependencies") instanceof JsonObject dependencies)) {
            return null;
        }
        try {
            return new Record(
                    failed.value(),
                    Digest.parseHex(compiler.value()),
                    digestMap(options),
                    unitDigestMap(sources),
                    dependencyMap(dependencies));
        } catch (final IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Decodes a string-to-digest object.
     *
     * @param object JSON object
     * @return sorted digest map
     * @throws IllegalArgumentException if a value is not a canonical digest string
     */
    @NotNull
    private static SortedMap<String, Digest> digestMap(@NotNull final JsonObject object) {
        final SortedMap<String, Digest> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
            if (!(entry.getValue() instanceof JsonString text)) {
                throw new IllegalArgumentException("index digest is not a string");
            }
            result.put(entry.getKey(), Digest.parseHex(text.value()));
        }
        return result;
    }

    /**
     * Decodes a unit-to-digest object.
     *
     * @param object JSON object
     * @return sorted unit digest map
     * @throws IllegalArgumentException if a key or value is malformed
     */
    @NotNull
    private static SortedMap<UnitId, Digest> unitDigestMap(@NotNull final JsonObject object) {
        final SortedMap<UnitId, Digest> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
            if (!(entry.getValue() instanceof JsonString text)) {
                throw new IllegalArgumentException("index digest is not a string");
            }
            final UnitId unit = UnitId.parse(entry.getKey());
            if (result.put(unit, Digest.parseHex(text.value())) != null) {
                throw new IllegalArgumentException("duplicate canonical unit " + unit.toWire());
            }
        }
        return result;
    }

    /**
     * Decodes a unit-to-fingerprint object, accepting a digest or the exact failed marker.
     *
     * @param object JSON object
     * @return sorted unit fingerprint map
     * @throws IllegalArgumentException if a key or value is malformed
     */
    @NotNull
    private static SortedMap<UnitId, String> dependencyMap(@NotNull final JsonObject object) {
        final SortedMap<UnitId, String> result = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> entry : object.members().entrySet()) {
            if (!(entry.getValue() instanceof JsonString text)) {
                throw new IllegalArgumentException("index dependency is not a string");
            }
            final String fingerprint = text.value();
            if (!fingerprint.equals("failed")) {
                Digest.parseHex(fingerprint);
            }
            final UnitId unit = UnitId.parse(entry.getKey());
            if (result.put(unit, fingerprint) != null) {
                throw new IllegalArgumentException("duplicate canonical unit " + unit.toWire());
            }
        }
        return result;
    }

    /**
     * Returns a sorted union of comparable map keys.
     *
     * @param <K> key type
     * @param first first map
     * @param second second map
     * @return mutable sorted union
     */
    @NotNull
    private static <K extends Comparable<? super K>> SortedSet<K> union(@NotNull final Map<K, ?> first,
            @NotNull final Map<K, ?> second) {
        final SortedSet<K> result = new TreeSet<>(first.keySet());
        result.addAll(second.keySet());
        return result;
    }

    /**
     * Holds one validated immutable index record.
     *
     * @param failed whether compilation failed
     * @param compiler compiler-part digest
     * @param options tracked-option digests
     * @param sources member source digests
     * @param dependencies dependency fingerprints
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Record(boolean failed,
            @NotNull Digest compiler,
            @NotNull SortedMap<String, Digest> options,
            @NotNull SortedMap<UnitId, Digest> sources,
            @NotNull SortedMap<UnitId, String> dependencies) {

        /**
         * Validates and snapshots every record component.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Record {
            Objects.requireNonNull(compiler, "compiler");
            options = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(options, "options")));
            sources = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(sources, "sources")));
            dependencies = Collections.unmodifiableSortedMap(
                    new TreeMap<>(Objects.requireNonNull(dependencies, "dependencies")));
        }
    }
}
