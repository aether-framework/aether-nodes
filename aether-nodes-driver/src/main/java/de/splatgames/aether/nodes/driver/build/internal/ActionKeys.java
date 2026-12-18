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

import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Computes build-wide and compile-job action-key parts in their versioned canonical field order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ActionKeys {

    /**
     * Session settings supplying identity and tracked options.
     */
    @NotNull
    private final BuildSettings<?> settings;

    /**
     * Digest of all tracked option records.
     */
    @NotNull
    private final Digest optionsDigest;

    /**
     * Explanatory option records.
     */
    @NotNull
    private final List<String> optionsDescription;

    /**
     * Per-option explanatory fingerprints.
     */
    @NotNull
    private final SortedMap<String, Digest> optionDigests;

    /**
     * Compiler and codec identity part used by the rebuild index.
     */
    @NotNull
    private final Digest compilerPart;

    /**
     * Computes session-wide parts, including validation of tracked option canonical forms.
     *
     * @param settings session settings
     * @throws NullPointerException if {@code settings} is {@code null}
     * @throws IllegalStateException if a tracked option has no canonical form
     */
    ActionKeys(@NotNull final BuildSettings<?> settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
        final KeyWriter options = KeyWriter.start("aether-nodes/options/v1");
        settings.options().writeTracked(options);
        this.optionsDigest = options.finish().digest();
        this.optionsDescription = options.describe();
        this.optionDigests = optionDigests(this.optionsDescription);
        final KeyWriter compiler = KeyWriter.start("aether-nodes/compiler-part/v1")
                .put("framework", settings.salt().framework())
                .put("compiler.language", settings.salt().language())
                .put("compiler.version", settings.salt().version())
                .put("compiler.implementation", settings.salt().implementation())
                .put("key-material", settings.salt().material())
                .put("interface.format", settings.codec() == null ? 0L : settings.codec().formatVersion());
        this.compilerPart = compiler.finish().digest();
    }

    /**
     * Computes one compile key and retains its explanatory lines and rebuild-index parts.
     *
     * @param job compile job
     * @param units planned units by identity
     * @param dependencies dependency fingerprints by identity
     * @return action key and deterministic component snapshots
     * @throws NullPointerException if an argument or required component is {@code null}
     */
    @NotNull
    CompileKey compile(@NotNull final Job.Compile job,
            @NotNull final Map<UnitId, LoadedUnit> units,
            @NotNull final Map<UnitId, DependencyKey> dependencies) {
        Objects.requireNonNull(job, "job");
        Objects.requireNonNull(units, "units");
        Objects.requireNonNull(dependencies, "dependencies");
        final KeyWriter writer = KeyWriter.start("aether-nodes/compile/v1")
                .put("format", 1L)
                .put("framework", this.settings.salt().framework())
                .put("compiler.language", this.settings.salt().language())
                .put("compiler.version", this.settings.salt().version())
                .put("compiler.implementation", this.settings.salt().implementation())
                .put("key-material", this.settings.salt().material())
                .put("options", this.optionsDigest)
                .put("interface.format", this.settings.codec() == null
                        ? 0L : this.settings.codec().formatVersion())
                .put("job", "compile");
        final SortedMap<UnitId, Digest> sources = new TreeMap<>();
        for (final UnitId member : job.group()) {
            final LoadedUnit unit = Objects.requireNonNull(units.get(member), "planned member");
            final Digest digest = Objects.requireNonNull(unit.textDigest(), "member text digest");
            writer.put("unit", member.toWire()).put("source", digest);
            sources.put(member, digest);
        }
        final SortedMap<UnitId, DependencyKey> ordered = new TreeMap<>(dependencies);
        for (final Map.Entry<UnitId, DependencyKey> entry : ordered.entrySet()) {
            writer.put("dependency", entry.getKey().toWire());
            final DependencyKey dependency = entry.getValue();
            if (dependency.failed()) {
                writer.put("dependency.failed", 1L);
            } else if (dependency.interfaceDigest() != null) {
                writer.put("dependency.interface", dependency.interfaceDigest());
            } else {
                writer.put("dependency.outputs", dependency.outputsDigest());
            }
        }
        final ActionKey key = writer.finish();
        return new CompileKey(key, writer.describe(), sources, ordered);
    }

    /**
     * Returns the tracked-options digest.
     *
     * @return options digest
     */
    @NotNull
    Digest optionsDigest() {
        return this.optionsDigest;
    }

    /**
     * Returns explanatory option lines.
     *
     * @return immutable lines in write order
     */
    @NotNull
    @Unmodifiable
    List<String> optionsDescription() {
        return this.optionsDescription;
    }

    /**
     * Returns per-option description fingerprints.
     *
     * @return immutable natural-order map
     */
    @NotNull
    @Unmodifiable
    SortedMap<String, Digest> optionDigests() {
        return this.optionDigests;
    }

    /**
     * Returns the compiler identity part used by the unit index.
     *
     * @return compiler-part digest
     */
    @NotNull
    Digest compilerPart() {
        return this.compilerPart;
    }

    /**
     * Converts tracked option description lines to per-long-name fingerprints.
     *
     * @param lines writer descriptions including the domain line
     * @return immutable sorted digest map
     */
    @NotNull
    private static SortedMap<String, Digest> optionDigests(@NotNull final List<String> lines) {
        final SortedMap<String, List<String>> grouped = new TreeMap<>();
        for (final String line : lines) {
            if (!line.startsWith("\"option ")) {
                continue;
            }
            final int end = line.indexOf('"', 1);
            if (end < 0) {
                continue;
            }
            final String field = line.substring(8, end);
            final String suffix = " value";
            final String name = field.endsWith(suffix)
                    ? field.substring(0, field.length() - suffix.length())
                    : field;
            grouped.computeIfAbsent(name, _ -> new ArrayList<>()).add(line);
        }
        final SortedMap<String, Digest> result = new TreeMap<>();
        for (final Map.Entry<String, List<String>> entry : grouped.entrySet()) {
            result.put(entry.getKey(), Digest.of(StrictUtf8.encode(String.join("\n", entry.getValue()))));
        }
        return Collections.unmodifiableSortedMap(result);
    }

    /**
     * Describes one dependency's key contribution.
     *
     * @param interfaceDigest member-interface digest when present
     * @param outputsDigest dependency job output-set digest
     * @param failed whether the dependency failed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record DependencyKey(@Nullable Digest interfaceDigest, @NotNull Digest outputsDigest, boolean failed) {

        /**
         * Validates the always-present output digest.
         *
         * @throws NullPointerException if {@code outputsDigest} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        DependencyKey {
            Objects.requireNonNull(outputsDigest, "outputsDigest");
        }

        /**
         * Returns the one digest persisted in the unit index, or {@code null} for failed dependencies.
         *
         * @return interface or output digest, or {@code null}
         */
        @Nullable
        Digest effectiveDigest() {
            if (this.failed) {
                return null;
            }
            return this.interfaceDigest == null ? this.outputsDigest : this.interfaceDigest;
        }
    }

    /**
     * Carries one finished compile key and the parts needed for explanation and the unit index.
     *
     * @param key action key
     * @param description explanatory records
     * @param sources member source digests
     * @param dependencies external dependency parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CompileKey(@NotNull ActionKey key,
            @NotNull @Unmodifiable List<String> description,
            @NotNull @Unmodifiable SortedMap<UnitId, Digest> sources,
            @NotNull @Unmodifiable SortedMap<UnitId, DependencyKey> dependencies) {

        /**
         * Snapshots all collections.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CompileKey {
            Objects.requireNonNull(key, "key");
            description = List.copyOf(Objects.requireNonNull(description, "description"));
            sources = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(sources, "sources")));
            dependencies = Collections.unmodifiableSortedMap(
                    new TreeMap<>(Objects.requireNonNull(dependencies, "dependencies")));
        }
    }
}
