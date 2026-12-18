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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Declares a closed set of identity option keys, spelling lookup, conflicts, parsing, and help layout.
 *
 * <p>A set rejects duplicate key identities, every cross-key spelling collision, generated flag-negation collisions,
 * and adjacent-short collisions. Equivalent conflict declarations are retained once. Parsing expanded in-memory tokens
 * is deterministic and linear in token count apart
 * from bounded edit-distance suggestions. Built sets are immutable and thread-safe.
 *
 * <h2>Parsing</h2>
 * A standalone {@code --} ends option recognition. Long values can be attached with {@code =}; otherwise a value option
 * consumes the next token unconditionally. Short options are never bundled. An adjacent short form consumes all text
 * after its letter. Operands and options may interleave.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseCommandLine :
 * final OptionKey<Integer> level = OptionKey.value("--opt-level", ValueParser.integer(0, 3))
 *         .adjacentShort('O')
 *         .metavar("level")
 *         .defaultValue(0)
 *         .help("optimisation level")
 *         .build();
 * final OptionSet options = OptionSet.builder()
 *         .addAll(OptionSet.standard())
 *         .add(level)
 *         .build();
 * final ParseOutcome outcome = options.parse(args, environment, workingDirectory, null);
 * return switch (outcome) {
 *     case ParseOutcome.Parsed parsed ->
 *             "level " + parsed.options().get(level) + " inputs " + parsed.options().operands();
 *     case ParseOutcome.Help help -> "help " + help.level();
 *     case ParseOutcome.Version _ -> "version";
 *     case ParseOutcome.Explain explain -> "explain " + explain.code();
 *     case ParseOutcome.Invalid invalid -> invalid.diagnostics().get(0).message().toPlainString();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OptionKey
 * @see ParseOutcome
 */
public final class OptionSet {

    /**
     * Keys in insertion order for help grouping.
     */
    @NotNull
    private final List<OptionKey<?>> insertionKeys;

    /**
     * Keys in canonical long-name order for API iteration and action keys.
     */
    @NotNull
    private final List<OptionKey<?>> sortedKeys;

    /**
     * Exact declared and generated spelling lookup.
     */
    @NotNull
    private final Map<String, OptionKey<?>> spellings;

    /**
     * Adjacent short-letter lookup.
     */
    @NotNull
    private final Map<Character, OptionKey<?>> adjacent;

    /**
     * Identity membership without observable iteration.
     */
    @NotNull
    private final IdentityHashMap<OptionKey<?>, Boolean> membership;

    /**
     * Unique unordered conflict pairs in first-declaration order.
     */
    @NotNull
    private final List<Conflict> conflicts;

    /**
     * Candidate spellings for typo suggestions.
     */
    @NotNull
    private final List<String> suggestionCandidates;

    /**
     * Freezes one validated builder.
     *
     * @param builder completed builder
     */
    private OptionSet(@NotNull final Builder builder) {
        this.insertionKeys = List.copyOf(builder.keys);
        final List<OptionKey<?>> sorted = new ArrayList<>(this.insertionKeys);
        sorted.sort((left, right) -> left.longName().compareTo(right.longName()));
        this.sortedKeys = List.copyOf(sorted);
        this.spellings = Map.copyOf(builder.spellings);
        this.adjacent = Map.copyOf(builder.adjacent);
        this.membership = new IdentityHashMap<>();
        for (final OptionKey<?> key : this.insertionKeys) {
            this.membership.put(key, Boolean.TRUE);
        }
        this.conflicts = List.copyOf(builder.conflicts);
        final List<String> candidates = new ArrayList<>();
        for (final OptionKey<?> key : this.insertionKeys) {
            if (key.visibility() != HelpVisibility.HIDDEN) {
                candidates.addAll(spellingsFor(key));
            }
        }
        this.suggestionCandidates = List.copyOf(candidates);
    }

    /**
     * Starts an empty option-set declaration.
     *
     * @return a new single-use builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the framework's standard compiler-driver option set.
     *
     * @return shared immutable {@link StandardOptions#ALL} set
     */
    @NotNull
    public static OptionSet standard() {
        return StandardOptions.ALL;
    }

    /**
     * Expands direct argument files and parses the resulting stream without cancellation.
     *
     * @param args caller's original arguments
     * @param environment environment-variable map
     * @param workingDirectory base for relative argument-file paths
     * @param envOptionsVariable selected environment-options variable, or {@code null}
     * @return parsed, informational, or invalid outcome
     * @throws NullPointerException if a non-null argument or list element is {@code null}
     * @throws IllegalArgumentException if {@code envOptionsVariable} is empty
     */
    @Blocking
    @NotNull
    public ParseOutcome parse(@NotNull final List<String> args,
            @NotNull final Map<String, String> environment,
            @NotNull final Path workingDirectory,
            @Nullable final String envOptionsVariable) {
        return this.parse(ArgumentFileExpander.expand(
                args, workingDirectory, environment, envOptionsVariable, Cancellation.NONE));
    }

    /**
     * Parses an already expanded in-memory argument stream.
     *
     * <p>Malformed user input returns {@link ParseOutcome.Invalid}; it does not throw. Work is linear in token count,
     * and typo comparison is bounded to visible spellings and two edit operations.
     *
     * @param arguments expanded tokens, parallel origins, and prior diagnostics
     * @return parsed, informational, or invalid outcome
     * @throws NullPointerException if {@code arguments} is {@code null}
     */
    @NotNull
    public ParseOutcome parse(@NotNull final ExpandedArguments arguments) {
        return OptionParser.parse(this, Objects.requireNonNull(arguments, "arguments"));
    }

    /**
     * Returns effective declaration defaults with no occurrences or operands.
     *
     * @return immutable empty parsed state
     */
    @NotNull
    public ParsedOptions defaults() {
        return new OptionValues(this, List.of(), List.of(), List.of());
    }

    /**
     * Formats deterministic grouped help with LF line endings.
     *
     * <p>Enum defaults without a declared canonical form use lower-case hyphenated names; other defaults use their
     * action-key form. A group takes the insertion position of its first declared key, even when that key is hidden at
     * {@code level}; groups without a visible key are omitted.
     *
     * @param out destination appendable
     * @param programName non-empty single-line executable name
     * @param level inclusive help visibility
     * @param width wrap width from 40 through 400 code points
     * @throws NullPointerException if {@code out}, {@code programName}, or {@code level} is {@code null}
     * @throws IllegalArgumentException if {@code programName} is empty or multiline, or {@code width} is outside
     *         {@code 40..400}
     * @throws IOException if appending fails
     */
    public void formatHelp(@NotNull final Appendable out,
            @NotNull final String programName,
            @NotNull final HelpVisibility level,
            @Range(from = 40, to = 400) final int width) throws IOException {
        HelpFormatter.format(this, out, programName, level, width);
    }

    /**
     * Determines help width from an ASCII-decimal {@code COLUMNS} variable.
     *
     * <p>A value from 40 through 400 with at most nine digits is accepted, including leading zeroes. Missing,
     * malformed, signed, oversized, or out-of-range values use 80. No terminal query is performed.
     *
     * @param environment environment-variable map
     * @return selected width from 40 through 400
     * @throws NullPointerException if {@code environment} is {@code null}
     */
    public static @Range(from = 40, to = 400) int helpWidth(@NotNull final Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        final String columns = environment.get("COLUMNS");
        if (columns == null || columns.isEmpty() || columns.length() > 9) {
            return 80;
        }
        int value = 0;
        for (int index = 0; index < columns.length(); index++) {
            final char character = columns.charAt(index);
            if (character < '0' || character > '9') {
                return 80;
            }
            value = value * 10 + character - '0';
        }
        return value >= 40 && value <= 400 ? value : 80;
    }

    /**
     * Returns keys in canonical long-name order.
     *
     * @return immutable sorted key list
     */
    @NotNull
    public @Unmodifiable List<OptionKey<?>> keys() {
        return this.sortedKeys;
    }

    /**
     * Tests identity membership.
     *
     * @param key candidate key
     * @return whether the exact key instance belongs to this set
     * @throws NullPointerException if {@code key} is {@code null}
     */
    public boolean contains(@NotNull final OptionKey<?> key) {
        Objects.requireNonNull(key, "key");
        return this.membership.containsKey(key);
    }

    /**
     * Returns a bounded declaration count.
     *
     * @return {@code OptionSet[<n> options]}
     */
    @NotNull
    @Override
    public String toString() {
        return "OptionSet[" + this.insertionKeys.size() + " options]";
    }

    /**
     * Looks up an exact declared or generated spelling.
     *
     * @param spelling option spelling
     * @return matching key, or {@code null}
     */
    @Nullable
    OptionKey<?> findSpelling(@NotNull final String spelling) {
        return this.spellings.get(spelling);
    }

    /**
     * Looks up a value option supporting adjacent short text.
     *
     * @param letter short letter
     * @return matching key, or {@code null}
     */
    @Nullable
    OptionKey<?> findAdjacent(final char letter) {
        return this.adjacent.get(letter);
    }

    /**
     * Returns keys in insertion order for deterministic help layout.
     *
     * @return immutable insertion-order keys
     */
    @NotNull
    List<OptionKey<?>> insertionKeys() {
        return this.insertionKeys;
    }

    /**
     * Returns unique conflict declarations in first-declaration order.
     *
     * @return immutable unordered conflict pairs
     */
    @NotNull
    List<Conflict> conflicts() {
        return this.conflicts;
    }

    /**
     * Returns visible spellings eligible for typo suggestions.
     *
     * @return immutable candidate list
     */
    @NotNull
    List<String> suggestionCandidates() {
        return this.suggestionCandidates;
    }

    /**
     * Computes every exact spelling owned by one key, including flag negations.
     *
     * @param key option key
     * @return spellings in deterministic declaration order
     */
    @NotNull
    private static List<String> spellingsFor(@NotNull final OptionKey<?> key) {
        final List<String> result = new ArrayList<>();
        result.add(key.longName());
        result.addAll(key.aliases());
        if (key.isFlag()) {
            final List<String> positives = List.copyOf(result);
            for (final String spelling : positives) {
                if (spelling.startsWith("--")) {
                    result.add("--no-" + spelling.substring(2));
                }
            }
        }
        return result;
    }

    /**
     * Retains one member pair as an unordered conflict declaration.
     *
     * @param first first key
     * @param second second key
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Conflict(@NotNull OptionKey<?> first, @NotNull OptionKey<?> second) {

        /**
         * Rejects missing keys.
         *
         * @throws NullPointerException if a key is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Conflict {
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
        }
    }

    /**
     * Builds a validated immutable option set.
     *
     * <p>A builder is mutable, single-use, and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Keys in help declaration order.
         */
        @NotNull
        private final List<OptionKey<?>> keys = new ArrayList<>();

        /**
         * Exact spelling ownership.
         */
        @NotNull
        private final Map<String, OptionKey<?>> spellings = new HashMap<>();

        /**
         * Adjacent letter ownership.
         */
        @NotNull
        private final Map<Character, OptionKey<?>> adjacent = new HashMap<>();

        /**
         * Unique unordered conflicts in first-declaration order.
         */
        @NotNull
        private final List<Conflict> conflicts = new ArrayList<>();

        /**
         * Terminal state.
         */
        private boolean built;

        /**
         * Creates an empty mutable declaration.
         */
        private Builder() {
        }

        /**
         * Adds one key after checking identity and every spelling.
         *
         * @param key key to add
         * @return this builder
         * @throws NullPointerException if {@code key} is {@code null}
         * @throws IllegalArgumentException if the key identity is present or any spelling or adjacent letter clashes
         * @throws IllegalStateException if this builder has already built a set
         */
        @NotNull
        @Contract("_ -> this")
        public Builder add(@NotNull final OptionKey<?> key) {
            this.ensureMutable();
            Objects.requireNonNull(key, "key");
            for (final OptionKey<?> existing : this.keys) {
                if (existing == key) {
                    throw new IllegalArgumentException("option key already added: " + key.longName());
                }
            }
            final Map<String, Boolean> local = new HashMap<>();
            for (final String spelling : spellingsFor(key)) {
                if (local.put(spelling, Boolean.TRUE) != null) {
                    throw new IllegalArgumentException(
                            "option " + key.longName() + " owns duplicate spelling " + spelling);
                }
                final OptionKey<?> previous = this.spellings.get(spelling);
                if (previous != null) {
                    throw new IllegalArgumentException(
                            "option " + key.longName() + " spelling " + spelling
                                    + " clashes with " + previous.longName());
                }
            }
            if (key.adjacentShort() >= 0) {
                final char letter = (char) key.adjacentShort();
                final OptionKey<?> previous = this.adjacent.get(letter);
                if (previous != null) {
                    throw new IllegalArgumentException(
                            "option " + key.longName() + " adjacent short -" + letter
                                    + " clashes with " + previous.longName());
                }
            }
            this.keys.add(key);
            for (final String spelling : local.keySet()) {
                this.spellings.put(spelling, key);
            }
            if (key.adjacentShort() >= 0) {
                this.adjacent.put((char) key.adjacentShort(), key);
            }
            return this;
        }

        /**
         * Adds all keys and unique conflict declarations from another set in its insertion order.
         *
         * @param set set to copy
         * @return this builder
         * @throws NullPointerException if {@code set} is {@code null}
         * @throws IllegalArgumentException if a copied key clashes
         * @throws IllegalStateException if this builder has already built a set
         */
        @NotNull
        @Contract("_ -> this")
        public Builder addAll(@NotNull final OptionSet set) {
            this.ensureMutable();
            Objects.requireNonNull(set, "set");
            for (final OptionKey<?> key : set.insertionKeys) {
                this.add(key);
            }
            for (final Conflict conflict : set.conflicts) {
                this.addConflict(conflict.first(), conflict.second());
            }
            return this;
        }

        /**
         * Declares two distinct keys as incompatible when both are effectively given.
         *
         * <p>A repeated declaration, including one with the keys reversed, is ignored.
         *
         * @param first first key named by {@code AN0810}
         * @param second second key named by {@code AN0810}
         * @return this builder
         * @throws NullPointerException if a key is {@code null}
         * @throws IllegalArgumentException if both arguments are the same key
         * @throws IllegalStateException if this builder has already built a set
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder conflicts(@NotNull final OptionKey<?> first,
                @NotNull final OptionKey<?> second) {
            this.ensureMutable();
            Objects.requireNonNull(first, "first");
            Objects.requireNonNull(second, "second");
            if (first == second) {
                throw new IllegalArgumentException("an option cannot conflict with itself: " + first.longName());
            }
            this.addConflict(first, second);
            return this;
        }

        /**
         * Adds a conflict only when neither declaration order is already present.
         *
         * @param first first member key
         * @param second second member key
         */
        private void addConflict(@NotNull final OptionKey<?> first, @NotNull final OptionKey<?> second) {
            for (final Conflict existing : this.conflicts) {
                if ((existing.first() == first && existing.second() == second)
                        || (existing.first() == second && existing.second() == first)) {
                    return;
                }
            }
            this.conflicts.add(new Conflict(first, second));
        }

        /**
         * Validates conflict membership and freezes the set.
         *
         * @return immutable option set
         * @throws IllegalArgumentException if a conflict names a key not added to this builder
         * @throws IllegalStateException if this builder has already built a set
         */
        @NotNull
        @CheckReturnValue
        public OptionSet build() {
            this.ensureMutable();
            for (final Conflict conflict : this.conflicts) {
                if (!this.containsIdentity(conflict.first()) || !this.containsIdentity(conflict.second())) {
                    throw new IllegalArgumentException(
                            "conflict keys must belong to the option set: "
                                    + conflict.first().longName() + " and " + conflict.second().longName());
                }
            }
            this.built = true;
            return new OptionSet(this);
        }

        /**
         * Tests key identity in the insertion list without relying on value equality.
         *
         * @param candidate candidate key
         * @return whether the exact key was added
         */
        private boolean containsIdentity(@NotNull final OptionKey<?> candidate) {
            for (final OptionKey<?> key : this.keys) {
                if (key == candidate) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Rejects every operation after the terminal build.
         *
         * @throws IllegalStateException if this builder has already built a set
         */
        private void ensureMutable() {
            if (this.built) {
                throw new IllegalStateException("option-set builder has already built a set");
            }
        }
    }
}
