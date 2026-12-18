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

package de.splatgames.aether.nodes.kit.config.merge;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Describes how a merge strategy selected, combined, rejected, or removed one leaf's candidates.
 *
 * <p>{@link #winner(Definition)} asks the engine to use that candidate's effective value and derive single or
 * overridden
 * provenance. {@link #merged(ConfigValue, ConfigProvenance.Kind, Definition, List, List)} supplies a value assembled by
 * the strategy and a complete identity-based partition of the candidates.
 * {@link #conflict(ErrorReported, List)} carries
 * a proof and a poisoned unknown value; the engine assigns candidates not listed as conflicting to the overridden set.
 * {@link #absent()} omits the leaf.
 *
 * <p>Outcomes and their copied lists are immutable and thread-safe. Outcome instances retain identity equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MergeStrategy
 */
public final class MergeOutcome {

    /**
     * Shared outcome that removes a leaf.
     */
    @NotNull
    private static final MergeOutcome ABSENT = new MergeOutcome(null, null, null, List.of(), List.of(), null, true);

    /**
     * The candidate treated as the winner, or {@code null} for absence.
     */
    @Nullable
    private final Definition winner;

    /**
     * The explicit merged value, or {@code null} when derived from the winner or absent.
     */
    @Nullable
    private final ConfigValue value;

    /**
     * The explicit provenance kind, or {@code null} when derived or absent.
     */
    @Nullable
    private final ConfigProvenance.Kind kind;

    /**
     * Definitions that directly formed the value.
     */
    @NotNull
    private final List<Definition> contributors;

    /**
     * Definitions deliberately superseded by the merged value.
     */
    @NotNull
    private final List<Definition> overridden;

    /**
     * Error proof carried by a conflict.
     */
    @Nullable
    private final ErrorReported proof;

    /**
     * Whether this is the shared absent form.
     */
    private final boolean absent;

    /**
     * Stores one already validated outcome form.
     *
     * @param winner the winner, or {@code null}
     * @param value the explicit value, or {@code null}
     * @param kind the explicit kind, or {@code null}
     * @param contributors copied contributors
     * @param overridden copied overridden definitions
     * @param proof the conflict proof, or {@code null}
     * @param absent whether the leaf is absent
     */
    private MergeOutcome(@Nullable final Definition winner,
            @Nullable final ConfigValue value,
            @Nullable final ConfigProvenance.Kind kind,
            @NotNull final List<Definition> contributors,
            @NotNull final List<Definition> overridden,
            @Nullable final ErrorReported proof,
            final boolean absent
    ) {
        this.winner = winner;
        this.value = value;
        this.kind = kind;
        this.contributors = contributors;
        this.overridden = overridden;
        this.proof = proof;
        this.absent = absent;
    }

    /**
     * Selects one candidate and lets the engine derive its effective value and provenance.
     *
     * @param winner the candidate that wins
     * @return a new winner outcome
     * @throws NullPointerException if {@code winner} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static MergeOutcome winner(@NotNull final Definition winner) {
        return new MergeOutcome(
                Objects.requireNonNull(winner, "winner"), null, null, List.of(), List.of(), null, false);
    }

    /**
     * Supplies an accumulated or unified value and a complete candidate partition.
     *
     * @param value the merged configuration value
     * @param kind {@link ConfigProvenance.Kind#ACCUMULATED} or {@link ConfigProvenance.Kind#UNIFIED}
     * @param winner the contributor treated as the winner
     * @param contributors the non-empty definitions that formed {@code value}
     * @param overridden definitions superseded by the contributors
     * @return a new merged outcome with copied lists
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a merge kind, the contributors are empty, the winner is
     * not a contributor, or a definition occurs more than once or in both lists
     */
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    @NotNull
    public static MergeOutcome merged(@NotNull final ConfigValue value,
            @NotNull final ConfigProvenance.Kind kind,
            @NotNull final Definition winner,
            @NotNull final List<Definition> contributors,
            @NotNull final List<Definition> overridden
    ) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(winner, "winner");
        if (kind != ConfigProvenance.Kind.ACCUMULATED && kind != ConfigProvenance.Kind.UNIFIED) {
            throw new IllegalArgumentException("merged outcome kind must be ACCUMULATED or UNIFIED, got " + kind);
        }
        final List<Definition> contributorCopy = copyDefinitions(contributors, "contributors");
        final List<Definition> overriddenCopy = copyDefinitions(overridden, "overridden");
        if (contributorCopy.isEmpty()) {
            throw new IllegalArgumentException("merged outcome contributors must not be empty");
        }
        final IdentityHashMap<Definition, String> seen = new IdentityHashMap<>();
        for (final Definition contributor : contributorCopy) {
            if (seen.put(contributor, "contributors") != null) {
                throw new IllegalArgumentException("merged outcome contains a contributor more than once");
            }
        }
        if (!seen.containsKey(winner)) {
            throw new IllegalArgumentException("merged outcome winner is not a contributor");
        }
        for (final Definition definition : overriddenCopy) {
            final String previous = seen.put(definition, "overridden");
            if (previous != null) {
                throw new IllegalArgumentException(
                        "merged outcome definition occurs more than once or in both lists: " + previous);
            }
        }
        return new MergeOutcome(winner, value, kind, contributorCopy, overriddenCopy, null, false);
    }

    /**
     * Returns the shared outcome that omits a resolved leaf.
     *
     * @return the shared absent outcome
     */
    @Contract(pure = true)
    @NotNull
    public static MergeOutcome absent() {
        return ABSENT;
    }

    /**
     * Creates a poisoned conflict outcome from definitions covered by an emitted error.
     *
     * @param proof proof of the conflict diagnostic
     * @param conflicting non-empty conflicting candidates without identity duplicates
     * @return a new conflict outcome whose winner has the greatest order key
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code conflicting} is empty or contains an identity duplicate
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static MergeOutcome conflict(@NotNull final ErrorReported proof,
            @NotNull final List<Definition> conflicting
    ) {
        Objects.requireNonNull(proof, "proof");
        final List<Definition> copy = copyDefinitions(conflicting, "conflicting");
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("conflicting definitions must not be empty");
        }
        final IdentityHashMap<Definition, Boolean> seen = new IdentityHashMap<>();
        Definition greatest = copy.getFirst();
        for (final Definition definition : copy) {
            if (seen.put(definition, Boolean.TRUE) != null) {
                throw new IllegalArgumentException("conflicting definitions contain an identity duplicate");
            }
            if (definition.compareOrder(greatest) >= 0) {
                greatest = definition;
            }
        }
        return new MergeOutcome(
                greatest,
                UnknownValue.poisoned(proof),
                ConfigProvenance.Kind.CONFLICT,
                copy,
                List.of(),
                proof,
                false);
    }

    /**
     * Reports whether the leaf should be omitted.
     *
     * @return {@code true} only for {@link #absent()}
     */
    @Contract(pure = true)
    public boolean isAbsent() {
        return this.absent;
    }

    /**
     * Returns the selected definition.
     *
     * @return the winner, or {@code null} only for the absent form
     */
    @Contract(pure = true)
    @Nullable
    public Definition winner() {
        return this.winner;
    }

    /**
     * Returns a value supplied by a merged or conflict form.
     *
     * @return the explicit value, or {@code null} for winner and absent forms
     */
    @Contract(pure = true)
    @Nullable
    public ConfigValue value() {
        return this.value;
    }

    /**
     * Returns explicit provenance for a merged or conflict form.
     *
     * @return the explicit kind, or {@code null} for winner and absent forms
     */
    @Contract(pure = true)
    @Nullable
    public ConfigProvenance.Kind kind() {
        return this.kind;
    }

    /**
     * Returns definitions that directly formed the explicit value.
     *
     * @return an unmodifiable list in the factory's order
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> contributors() {
        return this.contributors;
    }

    /**
     * Returns definitions deliberately superseded by a merged value.
     *
     * @return an unmodifiable list in the factory's order
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<Definition> overridden() {
        return this.overridden;
    }

    /**
     * Returns the proof carried by a conflict.
     *
     * @return the conflict proof, or {@code null} for every other form
     */
    @Contract(pure = true)
    @Nullable
    public ErrorReported proof() {
        return this.proof;
    }

    /**
     * Returns a bounded summary without rendering definitions or values.
     *
     * @return the outcome form, winner sequence, and list counts where applicable
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        if (this.absent) {
            return "MergeOutcome[absent]";
        }
        if (this.kind == null) {
            return "MergeOutcome[winner sequence " + Objects.requireNonNull(this.winner).sequence() + "]";
        }
        return "MergeOutcome[" + this.kind + ", winner sequence "
                + Objects.requireNonNull(this.winner).sequence() + ", "
                + this.contributors.size() + " contributors, " + this.overridden.size() + " overridden]";
    }

    /**
     * Copies a definition list by iteration while rejecting null entries.
     *
     * @param definitions the caller-supplied list
     * @param name the parameter name used in failures
     * @return an unmodifiable insertion-order snapshot
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    private static List<Definition> copyDefinitions(@NotNull final List<Definition> definitions,
            @NotNull final String name
    ) {
        Objects.requireNonNull(definitions, name);
        final List<Definition> copy = new ArrayList<>();
        int index = 0;
        for (final Definition definition : definitions) {
            copy.add(Objects.requireNonNull(definition, name + " contains null at index " + index));
            index++;
        }
        return List.copyOf(copy);
    }
}
