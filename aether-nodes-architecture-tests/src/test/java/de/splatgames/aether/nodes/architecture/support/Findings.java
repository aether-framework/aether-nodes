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

package de.splatgames.aether.nodes.architecture.support;

import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.tree.Tree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Accumulates deterministic, source-located architecture findings.
 *
 * <p>The mutable accumulator is confined to one checker invocation. Each snapshot is independently sorted, deduplicated
 * and immutable, so checkers cannot expose insertion-order or hash-order differences.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Findings {

    /**
     * Orders findings by repository path, numeric line and message.
     */
    private static final Comparator<Entry> ORDER = Comparator.comparing(Entry::location)
            .thenComparingLong(Entry::line)
            .thenComparing(Entry::message);

    /**
     * Findings in insertion order until a snapshot is requested.
     */
    private final List<Entry> entries = new ArrayList<>();

    /**
     * Creates an empty accumulator.
     */
    private Findings() {
    }

    /**
     * Creates an empty finding accumulator.
     *
     * @return new accumulator confined to the calling thread
     */
    @NotNull
    public static Findings create() {
        return new Findings();
    }

    /**
     * Adds a finding at a repository location.
     *
     * @param location repository-relative location using forward slashes
     * @param line one-based line number, or {@code 0} when no line applies
     * @param message stable explanation of the violation
     * @throws NullPointerException if {@code location} or {@code message} is {@code null}
     */
    public void add(@NotNull final String location, final long line, @NotNull final String message) {
        this.entries.add(new Entry(
                Objects.requireNonNull(location, "location"),
                line,
                Objects.requireNonNull(message, "message")));
    }

    /**
     * Adds a finding at the start of a Java syntax tree.
     *
     * @param source parsed source that owns the tree
     * @param tree syntax tree carrying the location
     * @param message stable explanation of the violation
     * @throws NullPointerException if any parameter is {@code null}
     */
    public void add(@NotNull final ParsedSource source, @NotNull final Tree tree, @NotNull final String message) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(tree, "tree");
        this.add(source.file().relativePath(), source.line(tree), message);
    }

    /**
     * Adds a finding at the start of a JavaDoc tree.
     *
     * @param source parsed source that owns the comment
     * @param comment enclosing JavaDoc comment
     * @param tree JavaDoc tree carrying the location
     * @param message stable explanation of the violation
     * @throws NullPointerException if any parameter is {@code null}
     */
    public void add(@NotNull final ParsedSource source, @NotNull final DocCommentTree comment,
                    @NotNull final DocTree tree, @NotNull final String message) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(comment, "comment");
        Objects.requireNonNull(tree, "tree");
        this.add(source.file().relativePath(), source.line(comment, tree), message);
    }

    /**
     * Returns a sorted, duplicate-free snapshot rendered for assertion output.
     *
     * @return fresh unmodifiable list ordered by path, numeric line and message
     */
    @NotNull
    public @Unmodifiable List<String> list() {
        final List<Entry> sorted = this.entries.stream().distinct().sorted(ORDER).toList();
        final List<String> rendered = new ArrayList<>(sorted.size());
        for (final Entry entry : sorted) {
            if (entry.line() == 0) {
                rendered.add(entry.location() + ": " + entry.message());
            } else {
                rendered.add(entry.location() + ":" + entry.line() + ": " + entry.message());
            }
        }
        return Collections.unmodifiableList(rendered);
    }

    /**
     * Stores one finding before rendering and ordering.
     *
     * @param location repository-relative location
     * @param line one-based line or zero
     * @param message finding text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@NotNull String location, long line, @NotNull String message) {
    }
}
