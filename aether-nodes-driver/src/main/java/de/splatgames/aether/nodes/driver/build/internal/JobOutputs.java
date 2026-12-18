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

import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputSink;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Buffers one job's bytes and explicit artifact classifications before joiner-side publication.
 *
 * <p>Each byte array is copied once on input and is not exposed directly. Paths and artifacts remain in natural order
 * so cache encoding, commits, events, and output digests all observe the same deterministic sequence. Instances are
 * confined to one worker until queue publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JobOutputs implements OutputSink {

    /**
     * Buffered bytes in portable path order.
     */
    @NotNull
    private final SortedMap<OutputPath, byte[]> bytes = new TreeMap<>();

    /**
     * Explicit artifact kinds in portable path order.
     */
    @NotNull
    private final SortedMap<OutputPath, OutputKind> artifacts = new TreeMap<>();

    /**
     * Creates an empty output buffer.
     */
    JobOutputs() {
    }

    /**
     * Copies bytes under a path that has not already been written.
     *
     * @param path output path
     * @param bytes output bytes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} was already written
     */
    @Override
    public void write(@NotNull final OutputPath path, @NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(bytes, "bytes");
        if (this.bytes.putIfAbsent(path, bytes.clone()) != null) {
            throw new IllegalArgumentException("output path was already written: " + path.value());
        }
    }

    /**
     * Encodes strict UTF-8 and delegates to {@link #write(OutputPath, byte[])}.
     *
     * @param path output path
     * @param text output text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is duplicated or text contains an unpaired surrogate
     */
    @Override
    public void writeString(@NotNull final OutputPath path, @NotNull final CharSequence text) {
        Objects.requireNonNull(path, "path");
        this.write(path, StrictUtf8.encode(Objects.requireNonNull(text, "text")));
    }

    /**
     * Classifies a written path.
     *
     * @param path written path
     * @param kind semantic kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path has not been written
     */
    void artifact(@NotNull final OutputPath path, @NotNull final OutputKind kind) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kind, "kind");
        if (!this.bytes.containsKey(path)) {
            throw new IllegalArgumentException("output path was not written: " + path.value());
        }
        this.artifacts.put(path, kind);
    }

    /**
     * Replays every path and artifact into an open transaction.
     *
     * @param transaction target transaction
     * @throws NullPointerException if {@code transaction} is {@code null}
     */
    void replay(@NotNull final OutputTarget.Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        for (final Map.Entry<OutputPath, byte[]> entry : this.bytes.entrySet()) {
            transaction.write(entry.getKey(), entry.getValue());
        }
        for (final Map.Entry<OutputPath, OutputKind> entry : this.artifacts.entrySet()) {
            transaction.kind(entry.getKey(), entry.getValue());
        }
    }

    /**
     * Returns independent output bytes in natural path order.
     *
     * @return immutable sorted map whose arrays are fresh copies
     */
    @NotNull
    @Unmodifiable
    SortedMap<OutputPath, byte[]> snapshot() {
        final SortedMap<OutputPath, byte[]> copy = new TreeMap<>();
        for (final Map.Entry<OutputPath, byte[]> entry : this.bytes.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().clone());
        }
        return Collections.unmodifiableSortedMap(copy);
    }

    /**
     * Returns explicit artifact classifications in natural path order.
     *
     * @return immutable sorted artifact map
     */
    @NotNull
    @Unmodifiable
    SortedMap<OutputPath, OutputKind> artifacts() {
        return Collections.unmodifiableSortedMap(new TreeMap<>(this.artifacts));
    }

    /**
     * Returns the digest of output paths and byte digests in natural order.
     *
     * @return deterministic output-set digest
     */
    @NotNull
    Digest digest() {
        final KeyWriter writer = KeyWriter.start("aether-nodes/outputs/v1");
        for (final Map.Entry<OutputPath, byte[]> entry : this.bytes.entrySet()) {
            writer.put(entry.getKey().value(), Digest.of(entry.getValue()));
        }
        return writer.finish().digest();
    }

    /**
     * Returns whether the buffer contains a path.
     *
     * @param path path to test
     * @return whether bytes exist
     * @throws NullPointerException if {@code path} is {@code null}
     */
    boolean contains(@NotNull final OutputPath path) {
        return this.bytes.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns the number of buffered paths without exposing contents.
     *
     * @return path count
     */
    int size() {
        return this.bytes.size();
    }
}
