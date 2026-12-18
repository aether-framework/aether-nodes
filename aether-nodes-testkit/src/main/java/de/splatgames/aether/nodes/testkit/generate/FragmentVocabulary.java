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

package de.splatgames.aether.nodes.testkit.generate;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.testkit.dump.DumpText;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Holds the deterministic fragment alphabet consumed by seeded generators.
 *
 * <p>Construction rejects empty or oversized fragments, removes duplicates and sorts by
 * {@link String#compareTo(String)}. Consequently equal fragment sets have one representation regardless of source
 * collection iteration order, and generator sequences do not depend on hash randomization. Fragments may contain any
 * UTF-16 content, including unpaired surrogates and line endings.
 *
 * <h2>Limits and performance</h2>
 * A vocabulary contains at most {@value #MAX_FRAGMENTS} distinct fragments, each at most
 * {@value #MAX_FRAGMENT_LENGTH} UTF-16 units. Construction takes {@code O(n log n)} comparisons plus validation over
 * fragment contents. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenSequenceGenerator
 * @see EditGenerator
 */
public final class FragmentVocabulary {

    /**
     * Maximum number of distinct fragments in one vocabulary.
     */
    public static final int MAX_FRAGMENTS = 65_536;

    /**
     * Maximum UTF-16 length of one fragment.
     */
    public static final int MAX_FRAGMENT_LENGTH = 1_024;

    /**
     * Maximum fragments shown by the bounded string form.
     */
    private static final int TO_STRING_FRAGMENT_COUNT = 8;

    /**
     * Maximum UTF-16 units shown for each fragment in the bounded string form.
     */
    private static final int TO_STRING_FRAGMENT_LENGTH = 32;

    /**
     * Sorted immutable normal form.
     */
    @NotNull
    private final List<String> fragments;

    /**
     * Stores an already validated normal form.
     *
     * @param fragments sorted distinct fragments
     */
    private FragmentVocabulary(@NotNull final List<String> fragments) {
        this.fragments = List.copyOf(fragments);
    }

    /**
     * Creates a normalized vocabulary from arbitrary collection iteration order.
     *
     * @param fragments fragments to validate and normalize
     * @return a new immutable vocabulary
     * @throws NullPointerException if {@code fragments} or one of its elements is {@code null}
     * @throws IllegalArgumentException if a fragment is empty, a fragment exceeds 1,024 UTF-16 units or more than
     *         65,536 distinct fragments are supplied
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static FragmentVocabulary of(@NotNull final Collection<String> fragments) {
        Objects.requireNonNull(fragments, "fragments");
        final List<String> values = new ArrayList<>(fragments.size());
        int index = 0;
        for (final String value : fragments) {
            final String fragment = Objects.requireNonNull(value, "fragments[" + index + "]");
            validateFragment(fragment, index);
            values.add(fragment);
            index++;
        }
        return new FragmentVocabulary(normalize(values));
    }

    /**
     * Creates a vocabulary from every kind carrying fixed spelling.
     *
     * <p>The registry snapshot is normalized by spelling rather than kind id. Plain tokens and nodes are omitted. A
     * registry without fixed spellings produces an empty vocabulary.
     *
     * @param registry the kind registry to inspect
     * @return a new normalized vocabulary
     * @throws NullPointerException if {@code registry} is {@code null}
     * @throws IllegalArgumentException if a fixed spelling exceeds 1,024 UTF-16 units or the registry exposes more than
     *         65,536 distinct fixed spellings
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static FragmentVocabulary fromFixedTextKinds(@NotNull final KindRegistry registry) {
        Objects.requireNonNull(registry, "registry");
        final List<String> values = new ArrayList<>();
        for (final SyntaxKind kind : registry.kinds()) {
            final String fixedText = kind.fixedText();
            if (fixedText != null) {
                if (fixedText.length() > MAX_FRAGMENT_LENGTH) {
                    throw new IllegalArgumentException("fixed text of " + kind.qualifiedName() + " has "
                            + fixedText.length() + " UTF-16 units, at most " + MAX_FRAGMENT_LENGTH + " allowed");
                }
                values.add(fixedText);
            }
        }
        return new FragmentVocabulary(normalize(values));
    }

    /**
     * Returns a new vocabulary containing the union with additional fragments.
     *
     * @param more additional fragments to validate and add
     * @return a new normalized vocabulary
     * @throws NullPointerException if {@code more} or one of its elements is {@code null}
     * @throws IllegalArgumentException if an additional fragment is empty or oversized, or the union exceeds the
     *         vocabulary limit
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public FragmentVocabulary with(@NotNull final Collection<String> more) {
        Objects.requireNonNull(more, "more");
        final List<String> combined = new ArrayList<>(this.fragments.size() + more.size());
        combined.addAll(this.fragments);
        int index = 0;
        for (final String value : more) {
            final String fragment = Objects.requireNonNull(value, "more[" + index + "]");
            validateFragment(fragment, index);
            combined.add(fragment);
            index++;
        }
        return new FragmentVocabulary(normalize(combined));
    }

    /**
     * Returns the sorted distinct fragments used as generator draw indices.
     *
     * @return the immutable fragment list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> fragments() {
        return this.fragments;
    }

    /**
     * Returns the number of distinct fragments.
     *
     * @return a value from zero through 65,536
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_FRAGMENTS) int size() {
        return this.fragments.size();
    }

    /**
     * Reports whether no fragment can be drawn.
     *
     * @return {@code true} when the vocabulary has size zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.fragments.isEmpty();
    }

    /**
     * Compares normalized fragment lists.
     *
     * @param other the candidate value
     * @return {@code true} when both vocabularies contain the same fragments
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof FragmentVocabulary vocabulary
                && this.fragments.equals(vocabulary.fragments));
    }

    /**
     * Hashes the normalized fragment list.
     *
     * @return a value hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return this.fragments.hashCode();
    }

    /**
     * Renders the size and at most the first eight escaped fragments.
     *
     * @return a bounded deterministic description
     */
    @Override
    @NotNull
    public String toString() {
        final StringBuilder result = new StringBuilder("FragmentVocabulary[size=")
                .append(this.fragments.size()).append(", fragments=[");
        final int displayed = Math.min(this.fragments.size(), TO_STRING_FRAGMENT_COUNT);
        for (int index = 0; index < displayed; index++) {
            if (index > 0) {
                result.append(", ");
            }
            final String fragment = this.fragments.get(index);
            final int end = Utf16Boundaries.capEnd(fragment, TO_STRING_FRAGMENT_LENGTH);
            result.append('"').append(DumpText.escape(fragment.subSequence(0, end))).append('"');
            if (end < fragment.length()) {
                result.append("...");
            }
        }
        if (displayed < this.fragments.size()) {
            if (displayed > 0) {
                result.append(", ");
            }
            result.append("...");
        }
        return result.append("]]").toString();
    }

    /**
     * Validates one collection element with its source index for actionable failures.
     *
     * @param fragment non-null fragment text
     * @param index source collection index
     * @throws IllegalArgumentException if the fragment is empty or oversized
     */
    private static void validateFragment(@NotNull final String fragment, final int index) {
        if (fragment.isEmpty()) {
            throw new IllegalArgumentException("fragment " + index + " is empty");
        }
        if (fragment.length() > MAX_FRAGMENT_LENGTH) {
            throw new IllegalArgumentException("fragment " + index + " has " + fragment.length()
                    + " UTF-16 units, at most " + MAX_FRAGMENT_LENGTH + " allowed");
        }
    }

    /**
     * Sorts, removes adjacent duplicates and enforces the distinct-count limit.
     *
     * @param values validated fragment values
     * @return the sorted distinct normal form
     * @throws IllegalArgumentException if more than 65,536 distinct values remain
     */
    @NotNull
    private static List<String> normalize(@NotNull final List<String> values) {
        values.sort(String::compareTo);
        final List<String> unique = new ArrayList<>(Math.min(values.size(), MAX_FRAGMENTS));
        String previous = null;
        for (final String value : values) {
            if (!value.equals(previous)) {
                if (unique.size() == MAX_FRAGMENTS) {
                    throw new IllegalArgumentException("at most " + MAX_FRAGMENTS + " distinct fragments allowed");
                }
                unique.add(value);
                previous = value;
            }
        }
        return unique;
    }
}
