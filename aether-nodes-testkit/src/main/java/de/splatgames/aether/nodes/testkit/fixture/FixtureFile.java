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

package de.splatgames.aether.nodes.testkit.fixture;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Holds one virtual file produced by parsing an annotated fixture.
 *
 * <p>The text contains source lines only: file headers, annotation lines and cursor markers are removed. Caret
 * annotations remain aligned to physical source columns by translating through removed cursor markers. Metadata keys
 * iterate in ascending string order, annotations retain fixture order and cursor offsets index the stripped text in
 * UTF-16 code units. Instances use identity equality because a file is one parse result rather than a standalone value.
 *
 * <h2>Thread safety</h2>
 * Instances and every returned collection are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fixture
 */
public final class FixtureFile {

    /**
     * Virtual path declared by the header or default syntax.
     */
    private final String path;

    /**
     * Source text after markup and cursor removal.
     */
    private final String text;

    /**
     * Metadata in ascending key order.
     */
    private final Map<String, String> metadata;

    /**
     * Annotations in physical fixture order.
     */
    private final List<FixtureAnnotation> annotations;

    /**
     * Cursor offsets in source scan order.
     */
    private final List<Integer> cursorOffsets;

    /**
     * Freezes one parser result and establishes deterministic metadata order.
     *
     * @param path virtual file path
     * @param text stripped source text
     * @param metadata header metadata
     * @param annotations annotations in fixture order
     * @param cursorOffsets cursor offsets in source order
     * @throws NullPointerException if an argument, key, value or list element is {@code null}
     */
    FixtureFile(@NotNull final String path,
            @NotNull final String text,
            @NotNull final Map<String, String> metadata,
            @NotNull final List<FixtureAnnotation> annotations,
            @NotNull final List<Integer> cursorOffsets) {
        this.path = Objects.requireNonNull(path, "path");
        this.text = Objects.requireNonNull(text, "text");
        Objects.requireNonNull(metadata, "metadata");
        final List<String> keys = new ArrayList<>(metadata.keySet());
        keys.sort(String::compareTo);
        final LinkedHashMap<String, String> sorted = new LinkedHashMap<>();
        for (final String key : keys) {
            sorted.put(Objects.requireNonNull(key, "metadata key"),
                    Objects.requireNonNull(metadata.get(key), "metadata value"));
        }
        this.metadata = Collections.unmodifiableMap(sorted);
        this.annotations = List.copyOf(Objects.requireNonNull(annotations, "annotations"));
        this.cursorOffsets = List.copyOf(Objects.requireNonNull(cursorOffsets, "cursorOffsets"));
    }

    /**
     * Returns the virtual path declared for the file.
     *
     * @return stable file path
     */
    @NotNull
    @Contract(pure = true)
    public String path() {
        return this.path;
    }

    /**
     * Returns source text with all fixture markup and cursor markers removed.
     *
     * @return stripped source text with original source-line endings preserved
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns immutable header metadata in ascending key iteration order.
     *
     * @return deterministic metadata map
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Map<String, String> metadata() {
        return this.metadata;
    }

    /**
     * Returns immutable annotations in their physical fixture order.
     *
     * @return ordered annotation list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<FixtureAnnotation> annotations() {
        return this.annotations;
    }

    /**
     * Returns the first cursor marker's stripped-text offset.
     *
     * @return first cursor offset, or {@code -1} when the file contains no cursor marker
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int cursorOffset() {
        return this.cursorOffsets.isEmpty() ? -1 : this.cursorOffsets.getFirst();
    }

    /**
     * Returns annotations whose tag exactly equals {@code tag}, retaining fixture order.
     *
     * @param tag exact case-sensitive tag to select
     * @return immutable filtered annotations
     * @throws NullPointerException if {@code tag} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<FixtureAnnotation> annotations(@NotNull final String tag) {
        Objects.requireNonNull(tag, "tag");
        final List<FixtureAnnotation> matching = new ArrayList<>();
        for (final FixtureAnnotation annotation : this.annotations) {
            if (annotation.tag().equals(tag)) {
                matching.add(annotation);
            }
        }
        return List.copyOf(matching);
    }

    /**
     * Returns all cursor positions to the owning fixture without exposing mutable parser state.
     *
     * @return immutable cursor offsets in source scan order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<Integer> cursorOffsets() {
        return this.cursorOffsets;
    }

    /**
     * Renders path and bounded structural counts without source text.
     *
     * @return bounded file rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "FixtureFile[path=" + this.path
                + ", length=" + this.text.length()
                + ", annotations=" + this.annotations.size()
                + ", cursor=" + this.cursorOffset() + ']';
    }
}
