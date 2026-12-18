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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Stores an ordered immutable batch of diagnostics with precomputed severity counts.
 *
 * <p>Construction copies the input. Filtering and concatenation preserve order. Location sorting is stable and uses
 * raw anchor spans by source-unit index, start and end; locationless diagnostics sort last and preserve their relative
 * order. Instances are immutable and thread-safe.
 *
 * <h2>Fail-fast boundary</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=failFast :
 * final DiagnosticList diagnostics = DiagnosticList.of(List.of(
 *         Diagnostic.error(span, "invalid port")));
 * try {
 *     diagnostics.throwIfErrors(sources);
 *     return "ok";
 * } catch (final DiagnosticException exception) {
 *     return exception.getMessage();
 * }
 * }
 * <!-- @formatter:on -->
 * {@link #throwIfErrors(SourceMap)} treats both error and bug severities as failure. Cancellation remains a distinct
 * control-flow condition and is not converted by this value layer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticException
 */
@Debug.Renderer(text = "toString()")
public final class DiagnosticList implements Iterable<Diagnostic> {

    /**
     * Shared empty value.
     */
    @NotNull
    private static final DiagnosticList EMPTY = new DiagnosticList(List.of());

    /**
     * Diagnostics in stable list order.
     */
    @NotNull
    private final List<Diagnostic> diagnostics;

    /**
     * Counts indexed by severity ordinal.
     */
    @NotNull
    private final int[] counts;

    /**
     * Whether any error or bug is present.
     */
    private final boolean hasErrors;

    /**
     * Stores a pre-copied list and computes all severity counts in one pass.
     *
     * @param diagnostics the immutable diagnostic list
     */
    @SuppressWarnings("EnumOrdinal")
    private DiagnosticList(@NotNull final List<Diagnostic> diagnostics) {
        this.diagnostics = diagnostics;
        this.counts = new int[Severity.values().length];
        boolean errors = false;
        for (final Diagnostic diagnostic : diagnostics) {
            this.counts[diagnostic.severity().ordinal()]++;
            errors |= diagnostic.severity().isError();
        }
        this.hasErrors = errors;
    }

    /**
     * Returns the shared empty list.
     *
     * @return the same empty instance on every call
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticList empty() {
        return EMPTY;
    }

    /**
     * Copies diagnostics in caller-provided order.
     *
     * @param diagnostics the values to retain
     * @return a new immutable diagnostic list
     * @throws NullPointerException if {@code diagnostics} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DiagnosticList of(@NotNull final List<Diagnostic> diagnostics) {
        return new DiagnosticList(List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics")));
    }

    /**
     * Returns every diagnostic in stable list order.
     *
     * @return the retained unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> all() {
        return this.diagnostics;
    }

    /**
     * Returns the number of retained diagnostics.
     *
     * @return the list size
     */
    @Contract(pure = true)
    public int size() {
        return this.diagnostics.size();
    }

    /**
     * Reports whether no diagnostics are retained.
     *
     * @return {@code true} when {@link #size()} is zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.diagnostics.isEmpty();
    }

    /**
     * Returns one diagnostic by zero-based list index.
     *
     * @param index the index from zero inclusive to {@link #size()} exclusive
     * @return the diagnostic at the index
     * @throws IndexOutOfBoundsException if {@code index} is outside the list
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostic get(final int index) {
        return this.diagnostics.get(index);
    }

    /**
     * Reports whether any retained diagnostic has error or bug severity.
     *
     * @return the precomputed error-presence flag
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return this.hasErrors;
    }

    /**
     * Returns the precomputed count for one exact severity.
     *
     * @param severity the severity to count
     * @return the number of diagnostics with exactly that severity
     * @throws NullPointerException if {@code severity} is {@code null}
     */
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public int count(@NotNull final Severity severity) {
        Objects.requireNonNull(severity, "severity");
        return this.counts[severity.ordinal()];
    }

    /**
     * Selects error and bug diagnostics in list order.
     *
     * @return a newly computed unmodifiable list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> errors() {
        final List<Diagnostic> errors = new ArrayList<>();
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (diagnostic.severity().isError()) {
                errors.add(diagnostic);
            }
        }
        return List.copyOf(errors);
    }

    /**
     * Returns distinct non-null code ids in first-appearance order.
     *
     * @return a newly computed unmodifiable ordered list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> codeIds() {
        final Set<String> ids = new LinkedHashSet<>();
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (diagnostic.code() != null) {
                ids.add(diagnostic.code().id());
            }
        }
        return List.copyOf(ids);
    }

    /**
     * Selects diagnostics for which a predicate returns true, preserving order.
     *
     * @param predicate the synchronous selection predicate
     * @return a new immutable list
     * @throws NullPointerException if {@code predicate} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DiagnosticList filter(@NotNull final Predicate<? super Diagnostic> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        final List<Diagnostic> selected = new ArrayList<>();
        for (final Diagnostic diagnostic : this.diagnostics) {
            if (predicate.test(diagnostic)) {
                selected.add(diagnostic);
            }
        }
        return new DiagnosticList(List.copyOf(selected));
    }

    /**
     * Stably sorts anchored diagnostics by unit index, start and end, followed by locationless values.
     *
     * @return a new immutable list
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public DiagnosticList sortedByLocation() {
        final List<Diagnostic> sorted = new ArrayList<>(this.diagnostics);
        sorted.sort(DiagnosticList::compareLocation);
        return new DiagnosticList(List.copyOf(sorted));
    }

    /**
     * Appends another list after this list without changing either input.
     *
     * @param other the list to append
     * @return a new immutable concatenation
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DiagnosticList concat(@NotNull final DiagnosticList other) {
        Objects.requireNonNull(other, "other");
        final List<Diagnostic> combined = new ArrayList<>(this.size() + other.size());
        combined.addAll(this.diagnostics);
        combined.addAll(other.diagnostics);
        return new DiagnosticList(List.copyOf(combined));
    }

    /**
     * Returns a sequential stream over stable list order.
     *
     * @return a new sequential stream
     */
    @NotNull
    public Stream<Diagnostic> stream() {
        return this.diagnostics.stream();
    }

    /**
     * Returns an iterator whose removal operation is unsupported.
     *
     * @return an iterator over the retained unmodifiable list
     */
    @NotNull
    @Override
    public Iterator<Diagnostic> iterator() {
        return this.diagnostics.iterator();
    }

    /**
     * Converts an error-bearing list to the shared fail-fast boundary exception.
     *
     * <p>The source map must belong to the lineage that produced the diagnostic spans. A {@code null} or incomplete map
     * is permitted and produces raw span locations in the exception message.
     *
     * @param sources the matching source lineage, or {@code null} for raw spans
     * @throws DiagnosticException if the list contains an error or bug
     */
    public void throwIfErrors(@Nullable final SourceMap sources) {
        if (this.hasErrors) {
            throw DiagnosticException.of(this, sources);
        }
    }

    /**
     * Compares retained diagnostics structurally and in order.
     *
     * @param other the candidate value
     * @return {@code true} when both lists contain equal diagnostics in equal order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final DiagnosticList list
                && this.diagnostics.equals(list.diagnostics));
    }

    /**
     * Returns the structural list hash.
     *
     * @return the retained list's hash
     */
    @Override
    public int hashCode() {
        return this.diagnostics.hashCode();
    }

    /**
     * Returns a bounded count summary without dumping diagnostic contents.
     *
     * @return size and combined error count
     */
    @NotNull
    @Override
    @SuppressWarnings("EnumOrdinal")
    public String toString() {
        final int errorCount = this.counts[Severity.ERROR.ordinal()] + this.counts[Severity.BUG.ordinal()];
        return "DiagnosticList[" + this.size() + " diagnostics, " + errorCount + " errors]";
    }

    /**
     * Compares two diagnostics by nullable raw anchor spans.
     *
     * @param left the first diagnostic
     * @param right the second diagnostic
     * @return negative, zero or positive according to stable location order
     */
    private static int compareLocation(@NotNull final Diagnostic left, @NotNull final Diagnostic right) {
        final Span leftSpan = left.anchorSpan();
        final Span rightSpan = right.anchorSpan();
        if (leftSpan == null) {
            return rightSpan == null ? 0 : 1;
        }
        if (rightSpan == null) {
            return -1;
        }
        int comparison = Integer.compare(leftSpan.unit().index(), rightSpan.unit().index());
        if (comparison == 0) {
            comparison = Integer.compare(leftSpan.start(), rightSpan.start());
        }
        if (comparison == 0) {
            comparison = Integer.compare(leftSpan.end(), rightSpan.end());
        }
        return comparison;
    }
}
