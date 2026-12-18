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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.internal.ValueText;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Provides immutable built-in schema types for scalar values, ranges, choices, lists, tables, and alternatives.
 *
 * <h2>Contract</h2>
 * Built-ins never coerce values. In particular, a string containing digits is not an integer and an integer is not a
 * floating-point value. {@link #any()} accepts every known value and all flattened descendants. Unknown and deferred
 * values are handled by validation before any built-in check runs.
 *
 * <p>Range bounds are inclusive. Choice matching is exact unless {@link #oneOfIgnoringCase(String...)} is used; that
 * factory folds only ASCII {@code A}-{@code Z}. List size bounds are inclusive, and element checks continue after a
 * size error so one run can report both problems. {@link #anyOf(ValueType...)} tries alternatives in declaration order,
 * discards diagnostics from rejected alternatives, and retains warnings and informational diagnostics from the first
 * error-free accepted alternative.
 *
 * <p>Descriptions are precomputed, one-line, and bounded to 1,024 UTF-16 code units. Choice and alternative lists show
 * at most 16 items followed by an omitted count; a longer combined description ends with {@code ...}. Built-in
 * composition deeper than 64 schema nodes is rejected during construction.
 *
 * <h2>Thread safety</h2>
 * Built-in types are immutable and thread-safe. Arrays are copied before validation and no caller-owned collection is
 * retained. User value types embedded in lists or alternatives must satisfy {@link ValueType}'s thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueType
 * @see TableSchema
 */
public final class ValueTypes {

    /**
     * Maximum number of alternatives or choices rendered in one description.
     */
    private static final int MAX_DESCRIBED_ITEMS = 16;

    /**
     * Maximum UTF-16 code units retained in one built-in description.
     */
    private static final int MAX_DESCRIPTION_LENGTH = 1_024;

    /**
     * Ellipsis marking a description truncated at {@link #MAX_DESCRIPTION_LENGTH}.
     */
    @NotNull
    private static final String DESCRIPTION_ELLIPSIS = "...";

    /**
     * Prevents instantiation of the factory container.
     */
    private ValueTypes() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the shared type accepting every known value and every flattened descendant path.
     *
     * @return the shared {@code any value} type
     */
    @Contract(pure = true)
    @NotNull
    public static ValueType any() {
        return BuiltinType.AnyType.INSTANCE;
    }

    /**
     * Returns the shared type accepting only string values.
     *
     * @return the shared {@code string} type
     */
    @Contract(pure = true)
    @NotNull
    public static ValueType string() {
        return BuiltinType.ScalarType.STRING;
    }

    /**
     * Returns the shared type accepting only Boolean values.
     *
     * @return the shared {@code boolean} type
     */
    @Contract(pure = true)
    @NotNull
    public static ValueType bool() {
        return BuiltinType.ScalarType.BOOLEAN;
    }

    /**
     * Returns the shared type accepting every integer value.
     *
     * @return the shared {@code integer} type
     */
    @Contract(pure = true)
    @NotNull
    public static ValueType integer() {
        return BuiltinType.ScalarType.INTEGER;
    }

    /**
     * Creates a type accepting integers in one inclusive signed range.
     *
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     * @return a new bounded integer type
     * @throws IllegalArgumentException if {@code minimum} is greater than {@code maximum}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static ValueType integer(final long minimum, final long maximum) {
        if (minimum > maximum) {
            throw new IllegalArgumentException(
                    "minimum " + minimum + " is greater than maximum " + maximum);
        }
        return new BuiltinType.IntegerRangeType(minimum, maximum);
    }

    /**
     * Returns the shared type accepting only floating-point values.
     *
     * <p>Integer values are not widened; use {@code anyOf(integer(), floating())} to accept both numeric kinds.
     *
     * @return the shared {@code float} type
     */
    @Contract(pure = true)
    @NotNull
    public static ValueType floating() {
        return BuiltinType.ScalarType.FLOAT;
    }

    /**
     * Creates a type accepting one of the supplied exact strings.
     *
     * <p>An empty string is a legal choice. Duplicate choices are rejected.
     *
     * @param choices one or more exact string choices in suggestion order
     * @return a new finite-choice type
     * @throws NullPointerException if {@code choices} or an element is {@code null}
     * @throws IllegalArgumentException if no choice is supplied or an exact duplicate occurs
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ValueType oneOf(@NotNull final String... choices) {
        return choiceType(choices, false);
    }

    /**
     * Creates a type accepting one of the supplied strings after ASCII-only lower-casing.
     *
     * <p>The original spelling is retained in descriptions and suggestions. Choices that become equal after mapping
     * ASCII {@code A}-{@code Z} to lower case are duplicates. No non-ASCII case folding or normalization is performed.
     *
     * @param choices one or more original string choices in suggestion order
     * @return a new ASCII-case-insensitive finite-choice type
     * @throws NullPointerException if {@code choices} or an element is {@code null}
     * @throws IllegalArgumentException if no choice is supplied or two choices have the same ASCII-folded form
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ValueType oneOfIgnoringCase(@NotNull final String... choices) {
        return choiceType(choices, true);
    }

    /**
     * Creates an unbounded-size list whose elements use one type.
     *
     * @param element element value type
     * @return a new list type
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws IllegalArgumentException if composition exceeds 64 levels
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ValueType list(@NotNull final ValueType element) {
        final ValueType checked = Objects.requireNonNull(element, "element");
        final String description = boundDescription("list of " + describe(checked, "element"));
        final int depth = 1 + depth(checked);
        TableSchema.requireDepth(depth);
        return new BuiltinType.ListType(checked, 0, Integer.MAX_VALUE, false, description, depth);
    }

    /**
     * Creates a list with inclusive element-count bounds and one element type.
     *
     * <p>Every element is checked even when the count falls outside the range.
     *
     * @param element element value type
     * @param minimumSize inclusive non-negative minimum size
     * @param maximumSize inclusive maximum size
     * @return a new bounded list type
     * @throws NullPointerException if {@code element} is {@code null}
     * @throws IllegalArgumentException if the minimum is negative, the maximum is smaller, or composition exceeds 64
     *         levels
     */
    @Contract(value = "_, _, _ -> new", pure = true)
    @NotNull
    public static ValueType list(@NotNull final ValueType element,
            final int minimumSize,
            final int maximumSize
    ) {
        final ValueType checked = Objects.requireNonNull(element, "element");
        if (minimumSize < 0) {
            throw new IllegalArgumentException("minimum list size must be non-negative, got " + minimumSize);
        }
        if (maximumSize < minimumSize) {
            throw new IllegalArgumentException(
                    "maximum list size " + maximumSize + " is smaller than minimum " + minimumSize);
        }
        final String description = boundDescription("list of " + describe(checked, "element")
                + " with " + minimumSize + ".." + maximumSize + " elements");
        final int depth = 1 + depth(checked);
        TableSchema.requireDepth(depth);
        return new BuiltinType.ListType(
                checked, minimumSize, maximumSize, true, description, depth);
    }

    /**
     * Creates a type accepting a table value validated by one nested schema.
     *
     * @param schema nested table schema
     * @return a new table type
     * @throws NullPointerException if {@code schema} is {@code null}
     * @throws IllegalArgumentException if composition exceeds 64 levels
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ValueType table(@NotNull final TableSchema schema) {
        final TableSchema checked = Objects.requireNonNull(schema, "schema");
        final int depth = 1 + checked.depth();
        TableSchema.requireDepth(depth);
        return new BuiltinType.TableType(checked, depth);
    }

    /**
     * Creates an ordered disjunction that accepts the first alternative returning true without an effective error.
     *
     * <p>Diagnostics from rejected alternatives are discarded. Diagnostics from the accepted alternative are retained,
     * including warnings and informational diagnostics. If none accepts, one {@code AN1042} mismatch uses the bounded
     * combined description.
     *
     * @param alternatives one or more alternatives in trial order
     * @return a new disjunction type
     * @throws NullPointerException if {@code alternatives} or an element is {@code null}
     * @throws IllegalArgumentException if no alternative is supplied or composition exceeds 64 levels
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ValueType anyOf(@NotNull final ValueType... alternatives) {
        Objects.requireNonNull(alternatives, "alternatives");
        final ValueType[] copy = alternatives.clone();
        if (copy.length == 0) {
            throw new IllegalArgumentException("at least one value type alternative is required");
        }
        final List<ValueType> types = new ArrayList<>(copy.length);
        final List<String> descriptions = new ArrayList<>(copy.length);
        int maximumDepth = 0;
        BuiltinType.Descent descent = null;
        for (int index = 0; index < copy.length; index++) {
            final ValueType type = Objects.requireNonNull(copy[index], "alternatives[" + index + "]");
            types.add(type);
            descriptions.add(describe(type, "alternatives[" + index + "]"));
            maximumDepth = Math.max(maximumDepth, depth(type));
            if (descent == null && type instanceof final BuiltinType builtin) {
                descent = builtin.descent();
            }
        }
        final int resultDepth = 1 + maximumDepth;
        TableSchema.requireDepth(resultDepth);
        return new BuiltinType.AnyOfType(
                List.copyOf(types), describeAlternatives(descriptions), resultDepth, descent);
    }

    /**
     * Copies, validates, and constructs one exact or ASCII-folded choice type.
     *
     * @param supplied caller-owned choice array
     * @param ignoringCase whether ASCII case is ignored
     * @return a new finite-choice type
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if empty or duplicate under the selected identity
     */
    @NotNull
    private static ValueType choiceType(@NotNull final String[] supplied, final boolean ignoringCase) {
        Objects.requireNonNull(supplied, "choices");
        final String[] copy = supplied.clone();
        if (copy.length == 0) {
            throw new IllegalArgumentException("at least one choice is required");
        }
        final List<String> choices = new ArrayList<>(copy.length);
        final Set<String> identities = new HashSet<>();
        for (int index = 0; index < copy.length; index++) {
            final String choice = Objects.requireNonNull(copy[index], "choices[" + index + "]");
            final String identity = ignoringCase ? KeyNormalizer.asciiLowerCase().normalize(choice) : choice;
            if (!identities.add(identity)) {
                throw new IllegalArgumentException("duplicate choice " + ValueText.describe(StringValue.of(choice)));
            }
            choices.add(choice);
        }
        final List<String> immutableChoices = List.copyOf(choices);
        return new BuiltinType.ChoiceType(
                immutableChoices,
                Set.copyOf(identities),
                ignoringCase,
                describeChoices(immutableChoices, ignoringCase));
    }

    /**
     * Returns a non-null type description and rejects embedded line terminators.
     *
     * @param type user or built-in type
     * @param name path used in a contract-violation message
     * @return the one-line description
     * @throws NullPointerException if the implementation returns {@code null}
     * @throws IllegalArgumentException if the implementation returns more than one line
     */
    @NotNull
    private static String describe(@NotNull final ValueType type, @NotNull final String name) {
        final String description = Objects.requireNonNull(type.describe(), name + ".describe()");
        if (description.indexOf('\n') >= 0 || description.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(name + " description must be one line");
        }
        return boundDescription(description);
    }

    /**
     * Returns framework depth, treating each user implementation as one node.
     *
     * @param type value type
     * @return a positive schema-node depth
     */
    private static int depth(@NotNull final ValueType type) {
        return type instanceof final BuiltinType builtin ? builtin.depth() : 1;
    }

    /**
     * Builds a bounded finite-choice description.
     *
     * @param choices original choices
     * @param ignoringCase whether to append the ASCII-case qualification
     * @return the cached one-line description
     */
    @NotNull
    private static String describeChoices(@NotNull final List<String> choices, final boolean ignoringCase) {
        final StringBuilder result = new StringBuilder("one of ");
        final int shown = Math.min(choices.size(), MAX_DESCRIBED_ITEMS);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(", ");
            }
            result.append(ValueText.describe(StringValue.of(choices.get(index))));
        }
        appendOmitted(result, choices.size() - shown);
        if (ignoringCase) {
            result.append(" (ignoring ASCII case)");
        }
        return boundDescription(result.toString());
    }

    /**
     * Builds a bounded disjunction description.
     *
     * @param descriptions alternative descriptions
     * @return the cached one-line description
     */
    @NotNull
    private static String describeAlternatives(@NotNull final List<String> descriptions) {
        final StringBuilder result = new StringBuilder();
        final int shown = Math.min(descriptions.size(), MAX_DESCRIBED_ITEMS);
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append(" or ");
            }
            result.append(descriptions.get(index));
        }
        appendOmitted(result, descriptions.size() - shown);
        return boundDescription(result.toString());
    }

    /**
     * Bounds one built-in description without splitting a surrogate pair.
     *
     * @param description complete one-line description
     * @return the original description when short enough, otherwise its bounded prefix and an ellipsis
     */
    @NotNull
    private static String boundDescription(@NotNull final String description) {
        if (description.length() <= MAX_DESCRIPTION_LENGTH) {
            return description;
        }
        int end = MAX_DESCRIPTION_LENGTH - DESCRIPTION_ELLIPSIS.length();
        if (Character.isHighSurrogate(description.charAt(end - 1))
                && Character.isLowSurrogate(description.charAt(end))) {
            end--;
        }
        return description.substring(0, end) + DESCRIPTION_ELLIPSIS;
    }

    /**
     * Appends the bounded-list omitted count when positive.
     *
     * @param result destination text
     * @param omitted number of omitted items
     */
    private static void appendOmitted(@NotNull final StringBuilder result, final int omitted) {
        if (omitted > 0) {
            result.append(", and ").append(omitted).append(" more");
        }
    }
}
