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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Exposes an immutable typed snapshot of graph artifacts.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=graphRun :
 * final ArtifactKey<String> source = ArtifactKey.of("source");
 * final ArtifactKey<List<String>> words = ArtifactKey.of("words");
 * final ArtifactKey<Integer> count = ArtifactKey.of("count");
 * final GraphPhase tokenize = GraphPhase.builder("tokenize")
 *         .requires(source)
 *         .produces(words)
 *         .action(context -> context.produce(words, List.of(context.require(source).split("\\s+"))))
 *         .build();
 * final GraphPhase measure = GraphPhase.builder("measure")
 *         .requires(words)
 *         .produces(count)
 *         .action(context -> context.produce(count, context.require(words).size()))
 *         .build();
 * final PhaseGraph graph = PhaseGraph.builder()
 *         .seed(source)
 *         .add(measure)
 *         .add(tokenize)
 *         .build();
 * final PipelineResult<ArtifactSet> result = graph.run(
 *         RunOptions.defaults().withSeed(source, "alpha beta gamma"));
 * final ArtifactSet artifacts = result.outputOrThrow();
 * return artifacts.get(count) + ":"
 *         + artifacts.keys().stream().map(ArtifactKey::name).toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contents and ordering</h2>
 * A completed graph result contains declared seeds first in seed declaration order, followed by products in phase
 * execution order and, within a phase, production-call order. A seed supplied for a key the graph did not declare is
 * readable during a phase but is excluded from the result. The set passed to a phase listener contains only that
 * phase's products.
 *
 * <p>Keys compare by identity and carry the compile-time value type. An incorrect raw association may surface as a
 * {@link ClassCastException} at a caller assignment. Values are never rendered by {@link #toString()}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and safe to share. Contained artifact values retain their own thread-safety properties.
 * Reads are expected O(1), while {@link #keys()} and {@link #size()} do not allocate.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PhaseGraph#run(RunOptions)
 */
public final class ArtifactSet {

    /**
     * Immutable identity-keyed values in externally visible order.
     */
    @NotNull
    private final Map<ArtifactKey<?>, Object> values;

    /**
     * Pre-built externally visible key order.
     */
    @NotNull
    private final List<ArtifactKey<?>> keys;

    /**
     * Snapshots one ordered artifact map at a runner boundary.
     *
     * @param values the non-null keyed values in externally visible order
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    ArtifactSet(@NotNull final Map<ArtifactKey<?>, Object> values) {
        Objects.requireNonNull(values, "values");
        final Map<ArtifactKey<?>, Object> copied = new LinkedHashMap<>(values.size());
        for (final Map.Entry<ArtifactKey<?>, Object> entry : values.entrySet()) {
            copied.put(Objects.requireNonNull(entry.getKey(), "artifact key"),
                    Objects.requireNonNull(entry.getValue(), "artifact value"));
        }
        this.values = Collections.unmodifiableMap(copied);
        this.keys = List.copyOf(copied.keySet());
    }

    /**
     * Returns the value associated with a key identity in expected O(1) time.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the non-null associated value
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws NoSuchElementException if no value is associated with that key identity
     */
    @NotNull
    public <T> T get(@NotNull final ArtifactKey<T> key) {
        Objects.requireNonNull(key, "key");
        final T value = this.findValue(key);
        if (value == null) {
            throw new NoSuchElementException("no artifact is associated with \"" + key.name() + "\"");
        }
        return value;
    }

    /**
     * Finds the value associated with a key identity in expected O(1) time.
     *
     * @param <T> artifact type
     * @param key the shared artifact identity
     * @return the associated value, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public <T> T find(@NotNull final ArtifactKey<T> key) {
        Objects.requireNonNull(key, "key");
        return this.findValue(key);
    }

    /**
     * Returns artifact identities in deterministic result order.
     *
     * <p>The pre-built list is returned in O(1) time without allocation.
     *
     * @return the pre-built unmodifiable key list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ArtifactKey<?>> keys() {
        return this.keys;
    }

    /**
     * Returns the number of keyed values.
     *
     * @return the non-negative artifact count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.values.size();
    }

    /**
     * Returns a bounded summary containing key names but no artifact values.
     *
     * @return the deterministic key-name list
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder rendered = new StringBuilder("ArtifactSet[keys=[");
        for (int index = 0; index < this.keys.size(); index++) {
            if (index > 0) {
                rendered.append(", ");
            }
            rendered.append(this.keys.get(index).name());
        }
        return rendered.append("]]").toString();
    }

    /**
     * Reads a value whose type is coupled to its key at every supported write boundary.
     *
     * @param <T> artifact type
     * @param key the shared key identity
     * @return the typed value, or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked") // Graph contexts and run seeds bind key and value types before construction.
    private <T> T findValue(@NotNull final ArtifactKey<T> key) {
        return (T) this.values.get(key);
    }
}
