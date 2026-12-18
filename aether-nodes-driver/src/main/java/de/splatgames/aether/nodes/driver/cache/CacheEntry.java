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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Describes every digest and recorded input needed to replay one cached unit result.
 *
 * <p>Outputs map portable paths to byte-content digests. Artifacts classify the subset of outputs explicitly marked by
 * the compiler; replay treats every other output as {@link OutputKind#OTHER}. The optional interface digest identifies
 * serialized interface bytes. Export, recorded-file, and recorded-environment values are fingerprints rather than
 * stored blobs. A {@code null} environment value records that the variable was absent and differs from an unrecorded
 * variable. The diagnostics digest always names a blob, including the digest of an empty byte sequence when no
 * diagnostics exist.
 *
 * <p>{@link #blobDigests()} is the sorted, de-duplicated union of output values, the optional interface digest, and the
 * diagnostics digest. Export and recorded-file digests are not included. Values, collections, and their views are
 * immutable and thread-safe. The builder is mutable, reusable, and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Builder
 */
public final class CacheEntry {

    /**
     * Stored output bytes by portable path.
     */
    @NotNull
    private final SortedMap<OutputPath, Digest> outputs;

    /**
     * Explicit semantic classifications for a subset of outputs.
     */
    @NotNull
    private final SortedMap<OutputPath, OutputKind> artifacts;

    /**
     * Serialized unit-interface blob digest, or {@code null}.
     */
    @Nullable
    private final Digest interfaceDigest;

    /**
     * Per-export fingerprints in natural export-name order.
     */
    @NotNull
    private final SortedMap<String, Digest> exportDigests;

    /**
     * Serialized diagnostics blob digest.
     */
    @NotNull
    private final Digest diagnosticsDigest;

    /**
     * Recorded input-file fingerprints in natural name order.
     */
    @NotNull
    private final SortedMap<String, Digest> recordedFiles;

    /**
     * Recorded environment values, including explicit absent values.
     */
    @NotNull
    private final SortedMap<String, @Nullable String> recordedEnvironment;

    /**
     * Sorted union of all stored blobs referenced by the entry.
     */
    @NotNull
    private final SortedSet<Digest> blobDigests;

    /**
     * Snapshots a validated reusable builder.
     *
     * @param builder validated source state
     */
    private CacheEntry(@NotNull final Builder builder) {
        this.outputs = immutableMap(builder.outputs);
        this.artifacts = immutableMap(builder.artifacts);
        this.interfaceDigest = builder.interfaceDigest;
        this.exportDigests = immutableMap(builder.exportDigests);
        this.diagnosticsDigest = Objects.requireNonNull(builder.diagnosticsDigest, "diagnosticsDigest");
        this.recordedFiles = immutableMap(builder.recordedFiles);
        this.recordedEnvironment = immutableMap(builder.recordedEnvironment);
        final TreeSet<Digest> blobs = new TreeSet<>(this.outputs.values());
        if (this.interfaceDigest != null) {
            blobs.add(this.interfaceDigest);
        }
        blobs.add(this.diagnosticsDigest);
        this.blobDigests = Collections.unmodifiableSortedSet(blobs);
    }

    /**
     * Creates an empty reusable builder.
     *
     * @return new builder without a diagnostics digest
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns every stored output and its byte digest in natural path order.
     *
     * @return immutable output map
     */
    @NotNull
    public @Unmodifiable SortedMap<OutputPath, Digest> outputs() {
        return this.outputs;
    }

    /**
     * Returns explicit artifact classifications in natural path order.
     *
     * <p>Every key also occurs in {@link #outputs()}.
     *
     * @return immutable artifact map
     */
    @NotNull
    public @Unmodifiable SortedMap<OutputPath, OutputKind> artifacts() {
        return this.artifacts;
    }

    /**
     * Returns the serialized unit-interface blob digest.
     *
     * @return digest, or {@code null} when the unit has no interface
     */
    @Nullable
    public Digest interfaceDigest() {
        return this.interfaceDigest;
    }

    /**
     * Returns per-export fingerprints in natural export-name order.
     *
     * @return immutable export map; empty when no export fingerprints were recorded
     */
    @NotNull
    public @Unmodifiable SortedMap<String, Digest> exportDigests() {
        return this.exportDigests;
    }

    /**
     * Returns the digest of serialized diagnostics.
     *
     * @return referenced diagnostics blob digest
     */
    @NotNull
    public Digest diagnosticsDigest() {
        return this.diagnosticsDigest;
    }

    /**
     * Returns fingerprints of files read through the recording resolver.
     *
     * @return immutable map in natural file-name order
     */
    @NotNull
    public @Unmodifiable SortedMap<String, Digest> recordedFiles() {
        return this.recordedFiles;
    }

    /**
     * Returns environment values observed by the compiler.
     *
     * <p>A present key with a {@code null} value records absence. Call {@link Map#containsKey(Object)} to distinguish
     * it from a variable that was not recorded.
     *
     * @return immutable map in natural variable-name order
     */
    @NotNull
    public @Unmodifiable SortedMap<String, @Nullable String> recordedEnvironment() {
        return this.recordedEnvironment;
    }

    /**
     * Returns every stored blob referenced by the entry.
     *
     * @return immutable sorted, de-duplicated digest set
     */
    @NotNull
    public @Unmodifiable SortedSet<Digest> blobDigests() {
        return this.blobDigests;
    }

    /**
     * Compares every stored map and digest.
     *
     * @param other candidate entry
     * @return whether every value is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CacheEntry entry)) {
            return false;
        }
        return this.outputs.equals(entry.outputs)
                && this.artifacts.equals(entry.artifacts)
                && Objects.equals(this.interfaceDigest, entry.interfaceDigest)
                && this.exportDigests.equals(entry.exportDigests)
                && this.diagnosticsDigest.equals(entry.diagnosticsDigest)
                && this.recordedFiles.equals(entry.recordedFiles)
                && this.recordedEnvironment.equals(entry.recordedEnvironment);
    }

    /**
     * Hashes stable value spellings without using enum identity hashes.
     *
     * @return deterministic value hash
     */
    @Override
    public int hashCode() {
        int artifactHash = 0;
        for (final Map.Entry<OutputPath, OutputKind> artifact : this.artifacts.entrySet()) {
            artifactHash += artifact.getKey().hashCode() ^ artifact.getValue().ordinal();
        }
        int hash = this.outputs.hashCode();
        hash = 31 * hash + artifactHash;
        hash = 31 * hash + Objects.hashCode(this.interfaceDigest);
        hash = 31 * hash + this.exportDigests.hashCode();
        hash = 31 * hash + this.diagnosticsDigest.hashCode();
        hash = 31 * hash + this.recordedFiles.hashCode();
        hash = 31 * hash + this.recordedEnvironment.hashCode();
        return hash;
    }

    /**
     * Returns a bounded count-oriented representation.
     *
     * @return counts and the two central digest spellings
     */
    @NotNull
    @Override
    public String toString() {
        return "CacheEntry[outputs=" + this.outputs.size()
                + ", artifacts=" + this.artifacts.size()
                + ", interface=" + (this.interfaceDigest == null ? "none" : this.interfaceDigest.toHex())
                + ", exports=" + this.exportDigests.size()
                + ", diagnostics=" + this.diagnosticsDigest.toHex()
                + ", files=" + this.recordedFiles.size()
                + ", environment=" + this.recordedEnvironment.size() + ']';
    }

    /**
     * Copies a sorted or unsorted map into an immutable natural-order view.
     *
     * @param <K> naturally ordered key type
     * @param <V> value type
     * @param source source map
     * @return immutable natural-order snapshot
     */
    @NotNull
    private static <K extends Comparable<? super K>, V> SortedMap<K, V> immutableMap(@NotNull final Map<K, V> source) {
        return Collections.unmodifiableSortedMap(new TreeMap<>(source));
    }

    /**
     * Accumulates one entry and snapshots it on each successful {@link #build()} call.
     *
     * <p>Repeated keys use the last supplied value. Calling {@code interfaceDigest(null)} clears the interface. The
     * builder is mutable, reusable after building, and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Mutable output map.
         */
        @NotNull
        private final SortedMap<OutputPath, Digest> outputs = new TreeMap<>();

        /**
         * Mutable artifact map.
         */
        @NotNull
        private final SortedMap<OutputPath, OutputKind> artifacts = new TreeMap<>();

        /**
         * Optional mutable interface digest.
         */
        @Nullable
        private Digest interfaceDigest;

        /**
         * Mutable export fingerprint map.
         */
        @NotNull
        private final SortedMap<String, Digest> exportDigests = new TreeMap<>();

        /**
         * Required diagnostics digest, set before build.
         */
        @Nullable
        private Digest diagnosticsDigest;

        /**
         * Mutable recorded-file map.
         */
        @NotNull
        private final SortedMap<String, Digest> recordedFiles = new TreeMap<>();

        /**
         * Mutable recorded-environment map with nullable values.
         */
        @NotNull
        private final SortedMap<String, @Nullable String> recordedEnvironment = new TreeMap<>();

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Records or replaces one output digest.
         *
         * @param path portable output path
         * @param digest byte-content digest
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder output(@NotNull final OutputPath path, @NotNull final Digest digest) {
            this.outputs.put(
                    Objects.requireNonNull(path, "path"),
                    Objects.requireNonNull(digest, "digest"));
            return this;
        }

        /**
         * Records or replaces an explicit artifact classification.
         *
         * <p>The path must also be recorded with {@link #output(OutputPath, Digest)} before building.
         *
         * @param path portable output path
         * @param kind semantic output kind
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder artifact(@NotNull final OutputPath path, @NotNull final OutputKind kind) {
            this.artifacts.put(
                    Objects.requireNonNull(path, "path"),
                    Objects.requireNonNull(kind, "kind"));
            return this;
        }

        /**
         * Sets or clears the serialized interface digest.
         *
         * @param digest interface blob digest, or {@code null} to clear it
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder interfaceDigest(@Nullable final Digest digest) {
            this.interfaceDigest = digest;
            return this;
        }

        /**
         * Records or replaces one export fingerprint.
         *
         * @param export non-empty export name
         * @param digest export fingerprint
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code export} is empty
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder exportDigest(@NotNull final String export, @NotNull final Digest digest) {
            requireName(export, "export");
            this.exportDigests.put(export, Objects.requireNonNull(digest, "digest"));
            return this;
        }

        /**
         * Sets the required serialized diagnostics digest.
         *
         * @param digest diagnostics blob digest
         * @return this builder
         * @throws NullPointerException if {@code digest} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder diagnosticsDigest(@NotNull final Digest digest) {
            this.diagnosticsDigest = Objects.requireNonNull(digest, "digest");
            return this;
        }

        /**
         * Records or replaces one input-file fingerprint.
         *
         * @param name non-empty recorded file name
         * @param digest content fingerprint observed by the compiler
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder recordedFile(@NotNull final String name, @NotNull final Digest digest) {
            requireName(name, "name");
            this.recordedFiles.put(name, Objects.requireNonNull(digest, "digest"));
            return this;
        }

        /**
         * Records or replaces one observed environment value.
         *
         * @param variable non-empty environment variable name
         * @param value observed value, or {@code null} when the variable was absent
         * @return this builder
         * @throws NullPointerException if {@code variable} is {@code null}
         * @throws IllegalArgumentException if {@code variable} is empty
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder recordedEnvironment(@NotNull final String variable, @Nullable final String value) {
            requireName(variable, "variable");
            this.recordedEnvironment.put(variable, value);
            return this;
        }

        /**
         * Validates relationships and returns an immutable snapshot.
         *
         * @return new immutable entry
         * @throws IllegalStateException if no diagnostics digest is set
         * @throws IllegalArgumentException if an artifact is not an output or exports exist without an interface digest
         */
        @NotNull
        @CheckReturnValue
        public CacheEntry build() {
            if (this.diagnosticsDigest == null) {
                throw new IllegalStateException("diagnostics digest is not set");
            }
            for (final OutputPath path : this.artifacts.keySet()) {
                if (!this.outputs.containsKey(path)) {
                    throw new IllegalArgumentException("artifact " + path + " is not an output");
                }
            }
            if (!this.exportDigests.isEmpty() && this.interfaceDigest == null) {
                throw new IllegalArgumentException("export digests require an interface digest");
            }
            return new CacheEntry(this);
        }

        /**
         * Rejects an absent or empty textual map key.
         *
         * @param value candidate key
         * @param name parameter name
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is empty
         */
        private static void requireName(@NotNull final String value, @NotNull final String name) {
            Objects.requireNonNull(value, name);
            if (value.isEmpty()) {
                throw new IllegalArgumentException(name + " must not be empty");
            }
        }
    }
}
