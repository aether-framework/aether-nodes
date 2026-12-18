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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Maps synthetic or direct JVM line numbers back to immutable source spans.
 *
 * <h2>Contract</h2>
 * <p>Entries are owned by the map, sorted by ascending JVM line number and limited to the unsigned 16-bit range
 * {@code 1..65535}. A source file name is the non-empty value read from a completed class-file {@code SourceFile}
 * attribute; {@code null} represents either no attribute or an attribute whose written value is empty. A non-null name
 * fits in one class-file modified-UTF-8 entry. {@link #spanOf(int)} accepts every integer so stack-trace sentinel line
 * numbers such as
 * {@code -1} and {@code -2} simply remain unmapped.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. The input map is copied before validation, and the
 * returned sorted map is an unmodifiable view of the owned copy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineMapper
 */
public final class JvmLineMap {

    /**
     * Maximum source-file text retained by {@link #toString()}.
     */
    private static final int MAX_TO_STRING_SOURCE = 160;

    /**
     * Shared map for a class without source metadata.
     */
    @NotNull
    private static final JvmLineMap EMPTY = new JvmLineMap(null, new TreeMap<>());

    /**
     * Optional class-file source name.
     */
    @Nullable
    private final String sourceFileName;

    /**
     * Owned ascending mapping exposed only through an unmodifiable view.
     */
    @NotNull
    private final SortedMap<Integer, Span> entries;

    /**
     * Stores one already-copied and validated mapping.
     *
     * @param sourceFileName the optional class-file source name
     * @param entries the owned ascending entries
     */
    private JvmLineMap(@Nullable final String sourceFileName, @NotNull final SortedMap<Integer, Span> entries) {
        this.sourceFileName = sourceFileName;
        this.entries = Collections.unmodifiableSortedMap(entries);
    }

    /**
     * Returns the shared map for a class without source metadata.
     *
     * @return an empty map whose source-file name is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static JvmLineMap empty() {
        return EMPTY;
    }

    /**
     * Creates an immutable ascending line map.
     *
     * @param sourceFileName the exact non-empty {@code SourceFile} attribute value, or {@code null} when source
     *         metadata is absent or empty
     * @param entries source mappings keyed by JVM line number
     * @return an immutable defensive copy
     * @throws NullPointerException if {@code entries}, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key is outside {@code 1..65535}, or a non-null source name is empty or
     *         longer than 65,535 modified UTF-8 bytes
     */
    @NotNull
    @Contract(pure = true)
    public static JvmLineMap of(@Nullable final String sourceFileName,
                                @NotNull final Map<Integer, Span> entries) {
        Objects.requireNonNull(entries, "entries");
        if (sourceFileName != null) {
            requireSourceFileName(sourceFileName);
        }
        final SortedMap<Integer, Span> copy = new TreeMap<>();
        copy.putAll(entries);
        for (final Map.Entry<Integer, Span> entry : copy.entrySet()) {
            final Integer line = Objects.requireNonNull(entry.getKey(), "entries key");
            Objects.requireNonNull(entry.getValue(), "entries value");
            if (line < 1 || line > 65_535) {
                throw new IllegalArgumentException("JVM line must be in [1, 65535]: " + line);
            }
        }
        return copy.isEmpty() && sourceFileName == null ? EMPTY : new JvmLineMap(sourceFileName, copy);
    }

    /**
     * Validates one non-null source-file attribute value for every line-mapping entry point.
     *
     * @param name the proposed exact source-file name
     * @return {@code name} unchanged
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty or longer than 65,535 modified UTF-8 bytes
     */
    @NotNull
    static String requireSourceFileName(@NotNull final String name) {
        Objects.requireNonNull(name, "sourceFileName");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("sourceFileName must not be empty");
        }
        final int bytes = JavaLiterals.modifiedUtf8Length(name);
        if (bytes > 65_535) {
            throw new IllegalArgumentException(
                    "sourceFileName is longer than 65535 modified UTF-8 bytes: " + bytes);
        }
        return name;
    }

    /**
     * Returns the source span assigned to one JVM line number.
     *
     * @param jvmLine any line number, including stack-trace sentinels
     * @return the mapped source span, or {@code null} when the number is unmapped
     */
    @Nullable
    @Contract(pure = true)
    public Span spanOf(final int jvmLine) {
        return this.entries.get(jvmLine);
    }

    /**
     * Returns all mappings in ascending JVM line order.
     *
     * @return an unmodifiable sorted view of the owned entries
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public SortedMap<Integer, Span> entries() {
        return this.entries;
    }

    /**
     * Returns the class-file source name.
     *
     * @return the exact non-empty {@code SourceFile} value, or {@code null} when the attribute is absent or its
     *         written value is empty
     */
    @Nullable
    @Contract(pure = true)
    public String sourceFileName() {
        return this.sourceFileName;
    }

    /**
     * Tests whether no line number has a source span.
     *
     * @return {@code true} when the mapping contains no entries
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.entries.isEmpty();
    }

    /**
     * Returns the number of mapped JVM line numbers.
     *
     * @return the mapping size
     */
    @Contract(pure = true)
    public int size() {
        return this.entries.size();
    }

    /**
     * Compares source metadata and every ordered mapping structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both maps contain equal source metadata
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof JvmLineMap that)) {
            return false;
        }
        return Objects.equals(this.sourceFileName, that.sourceFileName) && this.entries.equals(that.entries);
    }

    /**
     * Hashes source metadata and mappings without identity-dependent values.
     *
     * @return the structural hash code
     */
    @Override
    public int hashCode() {
        return 31 * Objects.hashCode(this.sourceFileName) + this.entries.hashCode();
    }

    /**
     * Returns a bounded summary without expanding source spans.
     *
     * @return the source-file name or {@code none}, followed by the mapping count
     */
    @NotNull
    @Override
    public String toString() {
        final String source = this.sourceFileName == null
                ? "none"
                : ClassFileFailures.summarize(this.sourceFileName, MAX_TO_STRING_SOURCE);
        return "JvmLineMap[" + source + ", " + this.entries.size() + " lines]";
    }
}
