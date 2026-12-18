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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;

/**
 * Declares one typed command-line option and the policy attached to its values.
 *
 * <p>Keys use identity equality. A key belongs only to sets that explicitly contain that instance; two declarations
 * with
 * the same spelling remain distinct values and cannot coexist in one set. Built keys are immutable and thread-safe when
 * their parser and optional canonical-form function are thread-safe.
 *
 * <h2>Declaration</h2>
 * Value options require a parser. Flags use the strict boolean parser and default to {@code false}. A builder is
 * single-use and confined to one thread. Defaults are: no aliases or adjacent short form, metavar {@code value}, empty
 * help, repetition {@link Repetition#LAST_WINS}, tracking {@link Tracking#AFFECTS_OUTPUT}, standard visibility, group
 * {@code Options}, not required, and no custom canonical form. Default help text is always a single line.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=declareOptionKeys :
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
 * }
 * <!-- @formatter:on -->
 *
 * @param <T> option value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OptionSet
 */
public final class OptionKey<T> {

    /**
     * Canonical long spelling.
     */
    @NotNull
    private final String longName;

    /**
     * Alternate spellings in declaration order.
     */
    @NotNull
    private final List<String> aliases;

    /**
     * Converts raw values.
     */
    @NotNull
    private final ValueParser<T> parser;

    /**
     * Distinguishes boolean flag parsing from general values.
     */
    private final boolean flag;

    /**
     * Requires a given value for ordinary parsed outcomes.
     */
    private final boolean required;

    /**
     * Supplies an effective value when no occurrence is given.
     */
    @Nullable
    private final T defaultValue;

    /**
     * Governs repeated occurrences.
     */
    @NotNull
    private final Repetition repetition;

    /**
     * Governs action-key contribution.
     */
    @NotNull
    private final Tracking tracking;

    /**
     * Governs help display.
     */
    @NotNull
    private final HelpVisibility visibility;

    /**
     * Help section heading.
     */
    @NotNull
    private final String group;

    /**
     * Value placeholder without angle brackets.
     */
    @NotNull
    private final String metavar;

    /**
     * Single-line help description.
     */
    @NotNull
    private final String help;

    /**
     * Adjacent short-option letter, or {@code -1}.
     */
    private final int adjacentShort;

    /**
     * Optional deterministic action-key form.
     */
    @Nullable
    private final Function<? super T, String> canonical;

    /**
     * Freezes one validated builder.
     *
     * @param builder completed builder
     */
    private OptionKey(@NotNull final Builder<T> builder) {
        this.longName = builder.longName;
        this.aliases = List.copyOf(builder.aliases);
        this.parser = builder.parser;
        this.flag = builder.flag;
        this.required = builder.required;
        this.defaultValue = builder.defaultValue;
        this.repetition = builder.repetition;
        this.tracking = builder.tracking;
        this.visibility = builder.visibility;
        this.group = builder.group;
        this.metavar = builder.metavar;
        this.help = builder.help;
        this.adjacentShort = builder.adjacentShort;
        this.canonical = builder.canonical;
    }

    /**
     * Starts a declaration for a value-taking option.
     *
     * @param <T> option value type
     * @param longName canonical spelling matching {@code --[a-z0-9]+(-[a-z0-9]+)*}, at most 64 characters
     * @param parser parser used for every raw occurrence
     * @return a new single-use builder
     * @throws NullPointerException if {@code longName} or {@code parser} is {@code null}
     * @throws IllegalArgumentException if {@code longName} violates the long-option grammar or length limit
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <T> Builder<T> value(@NotNull final String longName,
            @NotNull final ValueParser<T> parser) {
        requireLongName(longName, "option");
        return new Builder<>(longName, Objects.requireNonNull(parser, "parser"), false, null);
    }

    /**
     * Starts a boolean flag declaration whose default is {@code false}.
     *
     * @param longName canonical spelling matching {@code --[a-z0-9]+(-[a-z0-9]+)*}, at most 64 characters
     * @return a new single-use builder
     * @throws NullPointerException if {@code longName} is {@code null}
     * @throws IllegalArgumentException if {@code longName} violates the long-option grammar or length limit
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder<Boolean> flag(@NotNull final String longName) {
        requireLongName(longName, "option");
        return new Builder<>(longName, ValueParser.bool(), true, Boolean.FALSE);
    }

    /**
     * Returns the canonical long spelling.
     *
     * @return validated spelling beginning with {@code --}
     */
    @NotNull
    public String longName() {
        return this.longName;
    }

    /**
     * Returns alternate spellings in declaration order, including the active adjacent short form.
     *
     * @return immutable alias list
     */
    @NotNull
    public @Unmodifiable List<String> aliases() {
        return this.aliases;
    }

    /**
     * Returns the parser applied to raw values.
     *
     * @return configured parser
     */
    @NotNull
    public ValueParser<T> parser() {
        return this.parser;
    }

    /**
     * Reports whether this option is a boolean flag.
     *
     * @return {@code true} for a flag, otherwise {@code false}
     */
    public boolean isFlag() {
        return this.flag;
    }

    /**
     * Reports whether ordinary successful parsing requires a given value.
     *
     * @return configured required state
     */
    public boolean isRequired() {
        return this.required;
    }

    /**
     * Returns the declaration default.
     *
     * @return configured value, or {@code null} when no default exists
     */
    @Nullable
    public T defaultValue() {
        return this.defaultValue;
    }

    /**
     * Returns the repeated-occurrence policy.
     *
     * @return configured repetition policy
     */
    @NotNull
    public Repetition repetition() {
        return this.repetition;
    }

    /**
     * Returns the action-key tracking policy.
     *
     * @return configured tracking policy
     */
    @NotNull
    public Tracking tracking() {
        return this.tracking;
    }

    /**
     * Returns the least-inclusive help level that displays this option.
     *
     * @return configured help visibility
     */
    @NotNull
    public HelpVisibility visibility() {
        return this.visibility;
    }

    /**
     * Returns the help section heading.
     *
     * @return non-empty single-line group name
     */
    @NotNull
    public String group() {
        return this.group;
    }

    /**
     * Returns the value placeholder without angle brackets.
     *
     * @return validated lower-case metavar
     */
    @NotNull
    public String metavar() {
        return this.metavar;
    }

    /**
     * Returns the single-line help description.
     *
     * @return description, possibly empty
     */
    @NotNull
    public String help() {
        return this.help;
    }

    /**
     * Returns the letter whose value may be adjacent to a single-dash option.
     *
     * @return ASCII letter or digit value, or {@code -1} when adjacency is not declared
     */
    public int adjacentShort() {
        return this.adjacentShort;
    }

    /**
     * Returns a bounded declaration identifier.
     *
     * @return {@code OptionKey[} followed by the long name and {@code ]}
     */
    @NotNull
    @Override
    public String toString() {
        return "OptionKey[" + this.longName + ']';
    }

    /**
     * Converts an effective value to deterministic action-key text.
     *
     * @param value non-null effective value
     * @return deterministic canonical text
     * @throws NullPointerException if {@code value} or a custom form's result is {@code null}
     * @throws IllegalStateException if the value type has no built-in or declared form
     */
    @NotNull
    String canonicalValue(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        if (this.canonical != null) {
            @SuppressWarnings("unchecked") final T typed = (T) value;
            return Objects.requireNonNull(this.canonical.apply(typed), "canonical form");
        }
        if (value instanceof String text) {
            return text;
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return value.toString();
        }
        if (value instanceof Boolean bool) {
            return bool.toString();
        }
        if (value instanceof Enum<?> enumeration) {
            return enumeration.name();
        }
        if (value instanceof Path || value instanceof Duration || value instanceof Character) {
            return value.toString();
        }
        if (value instanceof Double number) {
            return number == 0.0d ? "0.0" : number.toString();
        }
        if (value instanceof Float number) {
            return number == 0.0f ? "0.0" : number.toString();
        }
        throw new IllegalStateException(
                "option " + this.longName + " has a value of type " + value.getClass().getSimpleName()
                        + " without a canonical form; declare OptionKey.Builder.canonical");
    }

    /**
     * Converts a default value to help text.
     *
     * <p>Enums without a declared form use the lower-case hyphenated spelling accepted by
     * {@link ValueParser#choice(Class)}. Other values, including values with a declared form, use their action-key
     * form.
     *
     * @param value non-null default value
     * @return help text for the default
     * @throws NullPointerException if {@code value} or a custom form's result is {@code null}
     * @throws IllegalStateException if the value type has no built-in or declared form
     */
    @NotNull
    String helpDefaultValue(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        if (this.canonical != null) {
            return this.canonicalValue(value);
        }
        if (value instanceof Enum<?> enumeration) {
            return enumeration.name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
        return this.canonicalValue(value);
    }

    /**
     * Validates a canonical or alias long spelling.
     *
     * @param name candidate long spelling
     * @param what subject named by a failure
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the grammar or 64-character limit is violated
     */
    private static void requireLongName(@NotNull final String name, @NotNull final String what) {
        Objects.requireNonNull(name, "longName");
        if (name.length() > 64 || name.length() < 3 || name.charAt(0) != '-' || name.charAt(1) != '-') {
            throw new IllegalArgumentException(what + " " + name + " must be a long option of at most 64 characters");
        }
        boolean previousHyphen = true;
        for (int index = 2; index < name.length(); index++) {
            final char character = name.charAt(index);
            final boolean alphanumeric = character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9';
            if (alphanumeric) {
                previousHyphen = false;
            } else if (character == '-' && !previousHyphen && index + 1 < name.length()) {
                previousHyphen = true;
            } else {
                throw new IllegalArgumentException(
                        what + " " + name + " must match --[a-z0-9]+(-[a-z0-9]+)*");
            }
        }
    }

    /**
     * Checks whether a character is allowed as a one-character short spelling.
     *
     * @param character candidate character
     * @return whether it is an ASCII letter or digit
     */
    private static boolean isShortCharacter(final char character) {
        return character >= 'A' && character <= 'Z'
                || character >= 'a' && character <= 'z'
                || character >= '0' && character <= '9';
    }

    /**
     * Builds one option declaration through fluent validation.
     *
     * <p>A builder is mutable, confined to one thread, and terminal after {@link #build()}.
     *
     * @param <T> option value type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder<T> {

        /**
         * Canonical long spelling.
         */
        @NotNull
        private final String longName;

        /**
         * Raw-value parser.
         */
        @NotNull
        private final ValueParser<T> parser;

        /**
         * Whether this declaration is a flag.
         */
        private final boolean flag;

        /**
         * Alternate spellings in declaration order.
         */
        @NotNull
        private final List<String> aliases = new ArrayList<>();

        /**
         * Current implicitly added adjacent alias, if any.
         */
        @Nullable
        private String generatedAdjacentAlias;

        /**
         * Value placeholder.
         */
        @NotNull
        private String metavar = "value";

        /**
         * Help description.
         */
        @NotNull
        private String help = "";

        /**
         * Optional default value.
         */
        @Nullable
        private T defaultValue;

        /**
         * Repeated-occurrence policy.
         */
        @NotNull
        private Repetition repetition = Repetition.LAST_WINS;

        /**
         * Action-key tracking policy.
         */
        @NotNull
        private Tracking tracking = Tracking.AFFECTS_OUTPUT;

        /**
         * Help visibility.
         */
        @NotNull
        private HelpVisibility visibility = HelpVisibility.STANDARD;

        /**
         * Help section.
         */
        @NotNull
        private String group = "Options";

        /**
         * Adjacent short letter, or {@code -1}.
         */
        private int adjacentShort = -1;

        /**
         * Required state.
         */
        private boolean required;

        /**
         * Optional deterministic value form.
         */
        @Nullable
        private Function<? super T, String> canonical;

        /**
         * Terminal state.
         */
        private boolean built;

        /**
         * Creates a builder with declaration defaults.
         *
         * @param longName validated canonical spelling
         * @param parser raw-value parser
         * @param flag whether the declaration is a flag
         * @param defaultValue initial default, {@code false} for flags and {@code null} otherwise
         */
        private Builder(@NotNull final String longName,
                @NotNull final ValueParser<T> parser,
                final boolean flag,
                @Nullable final T defaultValue) {
            this.longName = longName;
            this.parser = parser;
            this.flag = flag;
            this.defaultValue = defaultValue;
        }

        /**
         * Adds an alternate short or long spelling.
         *
         * @param alias spelling matching {@code -[A-Za-z0-9]} or the long-option grammar
         * @return this builder
         * @throws NullPointerException if {@code alias} is {@code null}
         * @throws IllegalArgumentException if the alias is invalid, duplicates the long name, or was already added
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> alias(@NotNull final String alias) {
            this.ensureMutable();
            Objects.requireNonNull(alias, "alias");
            final boolean shortAlias = alias.length() == 2 && alias.charAt(0) == '-'
                    && isShortCharacter(alias.charAt(1));
            if (!shortAlias) {
                requireLongName(alias, "alias for " + this.longName);
            }
            if (alias.equals(this.longName) || this.aliases.contains(alias)) {
                throw new IllegalArgumentException("option " + this.longName + " has duplicate alias " + alias);
            }
            this.aliases.add(alias);
            return this;
        }

        /**
         * Declares a short spelling whose value may immediately follow its letter.
         *
         * <p>The active spelling is also an alias. A second call replaces the previous adjacent spelling.
         *
         * @param letter ASCII letter or digit
         * @return this builder
         * @throws IllegalArgumentException if {@code letter} is not an ASCII letter or digit
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> adjacentShort(final char letter) {
            this.ensureMutable();
            if (!isShortCharacter(letter)) {
                throw new IllegalArgumentException(
                        "option " + this.longName + " adjacent short form must be an ASCII letter or digit");
            }
            if (this.generatedAdjacentAlias != null) {
                this.aliases.remove(this.generatedAdjacentAlias);
            }
            final String alias = "-" + letter;
            if (!this.aliases.contains(alias)) {
                this.aliases.add(alias);
                this.generatedAdjacentAlias = alias;
            } else {
                this.generatedAdjacentAlias = null;
            }
            this.adjacentShort = letter;
            return this;
        }

        /**
         * Sets the lower-case help placeholder for a value.
         *
         * @param metavar 1 through 32 characters from {@code a-z0-9-}
         * @return this builder
         * @throws NullPointerException if {@code metavar} is {@code null}
         * @throws IllegalArgumentException if the placeholder violates its grammar or length
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> metavar(@NotNull final String metavar) {
            this.ensureMutable();
            Objects.requireNonNull(metavar, "metavar");
            if (metavar.isEmpty() || metavar.length() > 32) {
                throw new IllegalArgumentException(
                        "option " + this.longName + " metavar must contain 1..32 characters");
            }
            for (int index = 0; index < metavar.length(); index++) {
                final char character = metavar.charAt(index);
                if (!(character >= 'a' && character <= 'z'
                        || character >= '0' && character <= '9' || character == '-')) {
                    throw new IllegalArgumentException(
                            "option " + this.longName + " metavar must contain only a-z, 0-9, and '-'");
                }
            }
            this.metavar = metavar;
            return this;
        }

        /**
         * Sets the single-line help description.
         *
         * @param help help text, possibly empty
         * @return this builder
         * @throws NullPointerException if {@code help} is {@code null}
         * @throws IllegalArgumentException if {@code help} contains CR or LF
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> help(@NotNull final String help) {
            this.ensureMutable();
            Objects.requireNonNull(help, "help");
            requireSingleLine(help, "help");
            this.help = help;
            return this;
        }

        /**
         * Sets or clears the declaration default.
         *
         * @param value default value, or {@code null} to clear it
         * @return this builder
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> defaultValue(@Nullable final T value) {
            this.ensureMutable();
            this.defaultValue = value;
            return this;
        }

        /**
         * Sets the repeated-occurrence policy.
         *
         * @param repetition repetition policy
         * @return this builder
         * @throws NullPointerException if {@code repetition} is {@code null}
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> repetition(@NotNull final Repetition repetition) {
            this.ensureMutable();
            this.repetition = Objects.requireNonNull(repetition, "repetition");
            return this;
        }

        /**
         * Sets the action-key tracking policy.
         *
         * @param tracking tracking policy
         * @return this builder
         * @throws NullPointerException if {@code tracking} is {@code null}
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> tracking(@NotNull final Tracking tracking) {
            this.ensureMutable();
            this.tracking = Objects.requireNonNull(tracking, "tracking");
            return this;
        }

        /**
         * Sets the least-inclusive help visibility.
         *
         * @param visibility help visibility
         * @return this builder
         * @throws NullPointerException if {@code visibility} is {@code null}
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> visibility(@NotNull final HelpVisibility visibility) {
            this.ensureMutable();
            this.visibility = Objects.requireNonNull(visibility, "visibility");
            return this;
        }

        /**
         * Sets the non-empty single-line help section heading.
         *
         * @param group help section heading
         * @return this builder
         * @throws NullPointerException if {@code group} is {@code null}
         * @throws IllegalArgumentException if {@code group} is empty or contains CR or LF
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> group(@NotNull final String group) {
            this.ensureMutable();
            Objects.requireNonNull(group, "group");
            if (group.isEmpty()) {
                throw new IllegalArgumentException("option " + this.longName + " group must not be empty");
            }
            requireSingleLine(group, "group");
            this.group = group;
            return this;
        }

        /**
         * Marks the option as required for an ordinary successful parse.
         *
         * @return this builder
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("-> this")
        public Builder<T> required() {
            this.ensureMutable();
            this.required = true;
            return this;
        }

        /**
         * Supplies a deterministic canonical text form for action keys and default help text.
         *
         * <p>The function must be pure, deterministic, thread-safe when the built key is shared, and return non-null
         * text. Its result for a declared default must not contain CR or LF because help prints that result inline.
         *
         * @param form canonical-form function
         * @return this builder
         * @throws NullPointerException if {@code form} is {@code null}
         * @throws IllegalStateException if this builder has already built a key
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<T> canonical(@NotNull final Function<? super T, String> form) {
            this.ensureMutable();
            this.canonical = Objects.requireNonNull(form, "form");
            return this;
        }

        /**
         * Validates the combined declaration and freezes it as an immutable identity key.
         *
         * @return the new option key
         * @throws IllegalArgumentException if an adjacent form belongs to a flag, APPEND has a default, a required key
         *         has a default, a flag uses APPEND, or default help text contains CR or LF
         * @throws IllegalStateException if this builder has already built a key or a non-null default has no built-in
         *         or declared canonical form
         * @throws NullPointerException if a declared canonical form returns {@code null} for a non-null default
         */
        @NotNull
        @CheckReturnValue
        public OptionKey<T> build() {
            this.ensureMutable();
            if (this.flag && this.adjacentShort >= 0) {
                throw new IllegalArgumentException("flag " + this.longName + " cannot have an adjacent short value");
            }
            if (this.repetition == Repetition.APPEND && this.defaultValue != null) {
                throw new IllegalArgumentException("option " + this.longName + " cannot APPEND with a default value");
            }
            if (this.required && this.defaultValue != null) {
                throw new IllegalArgumentException("required option " + this.longName + " cannot have a default value");
            }
            if (this.flag && this.repetition == Repetition.APPEND) {
                throw new IllegalArgumentException("flag " + this.longName + " cannot use APPEND repetition");
            }
            final OptionKey<T> key = new OptionKey<>(this);
            if (this.defaultValue != null) {
                this.requireSingleLine(key.helpDefaultValue(this.defaultValue), "default help text");
            }
            this.built = true;
            return key;
        }

        /**
         * Rejects every mutation after the terminal build operation.
         *
         * @throws IllegalStateException if this builder has already built a key
         */
        private void ensureMutable() {
            if (this.built) {
                throw new IllegalStateException("option " + this.longName + " builder has already built a key");
            }
        }

        /**
         * Rejects CR and LF in a configured text field.
         *
         * @param value configured text
         * @param field field name used by an exception
         * @throws IllegalArgumentException if {@code value} contains CR or LF
         */
        private void requireSingleLine(@NotNull final String value, @NotNull final String field) {
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException(
                        "option " + this.longName + ' ' + field + " must be a single line");
            }
        }
    }
}
