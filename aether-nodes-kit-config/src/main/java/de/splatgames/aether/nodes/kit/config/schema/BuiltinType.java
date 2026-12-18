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

import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.FloatValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Exposes framework-known depth and resolved-path descent for built-in value types.
 *
 * <p>The closed internal family lets schema construction and validation traverse built-in composition without treating
 * user implementations as framework structures. User value types always have framework depth one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface BuiltinType extends ValueType permits BuiltinType.AnyType, BuiltinType.ScalarType,
        BuiltinType.IntegerRangeType, BuiltinType.ChoiceType, BuiltinType.ListType, BuiltinType.TableType,
        BuiltinType.AnyOfType {

    /**
     * Returns the precomputed schema-node depth.
     *
     * @return a value from one through 64
     */
    int depth();

    /**
     * Returns how flattened resolved descendants pass through this type.
     *
     * @return any-value or table descent, or {@code null} for a scalar boundary
     */
    @Nullable
    Descent descent();

    /**
     * Accepts every known value and every flattened path below its key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class AnyType implements BuiltinType {

        /**
         * Shared stateless instance.
         */
        @NotNull
        static final AnyType INSTANCE = new AnyType();

        /**
         * Prevents additional instances.
         */
        private AnyType() {
        }

        /**
         * Returns the stable unconstrained description.
         *
         * @return {@code any value}
         */
        @Override
        @NotNull
        public String describe() {
            return "any value";
        }

        /**
         * Accepts every known value without reporting a diagnostic.
         *
         * @param value the known value
         * @param context the active context
         * @return always {@code true}
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            return true;
        }

        /**
         * Returns the scalar built-in depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }

        /**
         * Lets flattened descendants pass without further schema lookup.
         *
         * @return the shared any-value descent
         */
        @Override
        @NotNull
        public Descent descent() {
            return Descent.ANY;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return {@code any value}
         */
        @Override
        @NotNull
        public String toString() {
            return this.describe();
        }
    }

    /**
     * Implements the four exact scalar-kind checks as enum-backed singletons.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum ScalarType implements BuiltinType {
        /**
         * Accepts only string values.
         */
        STRING("string"),
        /**
         * Accepts only Boolean values.
         */
        BOOLEAN("boolean"),
        /**
         * Accepts only integer values.
         */
        INTEGER("integer"),
        /**
         * Accepts only floating-point values.
         */
        FLOAT("float");

        /**
         * Stable mismatch description.
         */
        @NotNull
        private final String description;

        /**
         * Creates one scalar singleton.
         *
         * @param description stable expected-kind text
         */
        ScalarType(@NotNull final String description) {
            this.description = description;
        }

        /**
         * Returns the scalar kind description.
         *
         * @return the stable one-word description
         */
        @Override
        @NotNull
        public String describe() {
            return this.description;
        }

        /**
         * Checks exact concrete value type without numeric widening.
         *
         * @param value the known value
         * @param context the active context
         * @return whether the concrete type matches
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            final boolean valid = switch (this) {
                case STRING -> value instanceof StringValue;
                case BOOLEAN -> value instanceof BooleanValue;
                case INTEGER -> value instanceof IntegerValue;
                case FLOAT -> value instanceof FloatValue;
            };
            if (!valid) {
                context.typeMismatch(this.description, value);
            }
            return valid;
        }

        /**
         * Returns the scalar built-in depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }

        /**
         * Stops flattened path descent at a scalar.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public Descent descent() {
            return null;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return the scalar description
         */
        @Override
        @NotNull
        public String toString() {
            return this.description;
        }
    }

    /**
     * Checks integer values against one inclusive signed range.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class IntegerRangeType implements BuiltinType {

        /**
         * Inclusive minimum.
         */
        private final long minimum;

        /**
         * Inclusive maximum.
         */
        private final long maximum;

        /**
         * Cached one-line description.
         */
        @NotNull
        private final String description;

        /**
         * Creates one validated range.
         *
         * @param minimum inclusive minimum
         * @param maximum inclusive maximum
         */
        IntegerRangeType(final long minimum, final long maximum) {
            this.minimum = minimum;
            this.maximum = maximum;
            this.description = "integer in " + minimum + ".." + maximum;
        }

        /**
         * Returns the inclusive-range description.
         *
         * @return text such as {@code integer in 1..65535}
         */
        @Override
        @NotNull
        public String describe() {
            return this.description;
        }

        /**
         * Checks integer kind and inclusive bounds.
         *
         * @param value the known value
         * @param context the active context
         * @return whether the value is an in-range integer
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            if (!(value instanceof final IntegerValue integer)) {
                context.typeMismatch(this.description, value);
                return false;
            }
            if (integer.value() < this.minimum || integer.value() > this.maximum) {
                ValidationContext.from(context).outOfRange(integer.value(), this.minimum, this.maximum);
                return false;
            }
            return true;
        }

        /**
         * Returns the scalar built-in depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }

        /**
         * Stops flattened path descent at an integer.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public Descent descent() {
            return null;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return the range description
         */
        @Override
        @NotNull
        public String toString() {
            return this.description;
        }
    }

    /**
     * Checks one exact or ASCII-case-insensitive finite string set.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ChoiceType implements BuiltinType {

        /**
         * Original choices in declaration order.
         */
        @NotNull
        private final List<String> choices;

        /**
         * Match identities with constant-time membership lookup.
         */
        @NotNull
        private final Set<String> identities;

        /**
         * Whether matching ignores ASCII case.
         */
        private final boolean ignoringCase;

        /**
         * Cached bounded description.
         */
        @NotNull
        private final String description;

        /**
         * Stores validated choices and description.
         *
         * @param choices original choices
         * @param identities exact or folded identities with constant-time membership lookup
         * @param ignoringCase whether ASCII case is ignored
         * @param description cached description
         */
        ChoiceType(@NotNull final List<String> choices,
                @NotNull final Set<String> identities,
                final boolean ignoringCase,
                @NotNull final String description
        ) {
            this.choices = choices;
            this.identities = identities;
            this.ignoringCase = ignoringCase;
            this.description = description;
        }

        /**
         * Returns the bounded finite-choice description.
         *
         * @return at most 16 rendered choices and an optional omitted count
         */
        @Override
        @NotNull
        public String describe() {
            return this.description;
        }

        /**
         * Checks string kind and finite-set membership.
         *
         * @param value the known value
         * @param context the active context
         * @return whether the string matches one choice
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            if (!(value instanceof final StringValue string)) {
                context.typeMismatch(this.description, value);
                return false;
            }
            final String identity = this.ignoringCase
                    ? KeyNormalizer.asciiLowerCase().normalize(string.value()) : string.value();
            if (this.identities.contains(identity)) {
                return true;
            }
            ValidationContext.from(context).notAChoice(string.value(), this.choices);
            return false;
        }

        /**
         * Returns the scalar built-in depth.
         *
         * @return {@code 1}
         */
        @Override
        public int depth() {
            return 1;
        }

        /**
         * Stops flattened path descent at a string.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public Descent descent() {
            return null;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return the bounded choice description
         */
        @Override
        @NotNull
        public String toString() {
            return this.description;
        }
    }

    /**
     * Checks list kind, optional size bounds, and every element through nested contexts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class ListType implements BuiltinType {

        /**
         * Element value type.
         */
        @NotNull
        private final ValueType element;

        /**
         * Inclusive minimum element count.
         */
        private final int minimumSize;

        /**
         * Inclusive maximum element count.
         */
        private final int maximumSize;

        /**
         * Whether a size range is part of the contract.
         */
        private final boolean bounded;

        /**
         * Cached one-line description.
         */
        @NotNull
        private final String description;

        /**
         * Precomputed composition depth.
         */
        private final int depth;

        /**
         * Creates one validated list type.
         *
         * @param element element type
         * @param minimumSize inclusive minimum
         * @param maximumSize inclusive maximum
         * @param bounded whether bounds are reported and described
         * @param description cached description
         * @param depth precomputed depth
         */
        ListType(@NotNull final ValueType element,
                final int minimumSize,
                final int maximumSize,
                final boolean bounded,
                @NotNull final String description,
                final int depth
        ) {
            this.element = element;
            this.minimumSize = minimumSize;
            this.maximumSize = maximumSize;
            this.bounded = bounded;
            this.description = description;
            this.depth = depth;
        }

        /**
         * Returns the composed element type for static schema traversal.
         *
         * @return the element type
         */
        @NotNull
        ValueType element() {
            return this.element;
        }

        /**
         * Returns the list and element description.
         *
         * @return the cached one-line description
         */
        @Override
        @NotNull
        public String describe() {
            return this.description;
        }

        /**
         * Checks list kind, size, and all elements even when the size is invalid.
         *
         * @param value the known value
         * @param context the active context
         * @return whether size and every element are valid
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            if (!(value instanceof final ListValue list)) {
                context.typeMismatch(this.description, value);
                return false;
            }
            boolean valid = true;
            final int size = list.elements().size();
            if (this.bounded && (size < this.minimumSize || size > this.maximumSize)) {
                ValidationContext.from(context).listSize(size, this.minimumSize, this.maximumSize);
                valid = false;
            }
            for (int index = 0; index < size; index++) {
                final ListValue.Element nested = list.elements().get(index);
                final Span nestedSpan = nested.site() == null ? context.valueSpan() : nested.site();
                final boolean nestedSpanTrusted = nested.site() != null && !nested.site().equals(context.valueSpan());
                valid &= ValidationContext.from(context).checkNested(
                        this.element, nested.value(), context.pathText() + "[" + index + "]", nestedSpan,
                        nestedSpanTrusted);
            }
            return valid;
        }

        /**
         * Returns one plus the element type's depth.
         *
         * @return a value from two through 64
         */
        @Override
        public int depth() {
            return this.depth;
        }

        /**
         * Stops flattened resolved-path descent because list elements are contained in one value.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public Descent descent() {
            return null;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return the list description
         */
        @Override
        @NotNull
        public String toString() {
            return this.description;
        }
    }

    /**
     * Checks one table value against a nested table schema.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class TableType implements BuiltinType {

        /**
         * Nested table schema.
         */
        @NotNull
        private final TableSchema schema;

        /**
         * Precomputed composition depth.
         */
        private final int depth;

        /**
         * Precomputed table descent.
         */
        @NotNull
        private final Descent descent;

        /**
         * Creates one nested-table type.
         *
         * @param schema nested schema
         * @param depth precomputed depth
         */
        TableType(@NotNull final TableSchema schema, final int depth) {
            this.schema = schema;
            this.depth = depth;
            this.descent = Descent.table(schema);
        }

        /**
         * Returns the nested table schema for static traversal.
         *
         * @return the nested schema
         */
        @NotNull
        TableSchema schema() {
            return this.schema;
        }

        /**
         * Returns the stable table description.
         *
         * @return {@code table}
         */
        @Override
        @NotNull
        public String describe() {
            return "table";
        }

        /**
         * Checks table kind and validates the contained entries iteratively.
         *
         * @param value the known value
         * @param context the active framework context
         * @return whether the table contains no effective validation error
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code context} was not created by a configuration schema
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            if (!(value instanceof final TableValue table)) {
                context.typeMismatch("table", value);
                return false;
            }
            return ValidationContext.from(context).checkTable(table, this.schema);
        }

        /**
         * Returns one plus the nested table schema's depth.
         *
         * @return a value from two through 64
         */
        @Override
        public int depth() {
            return this.depth;
        }

        /**
         * Descends flattened paths through the nested table schema.
         *
         * @return the precomputed table descent
         */
        @Override
        @NotNull
        public Descent descent() {
            return this.descent;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return {@code table}
         */
        @Override
        @NotNull
        public String toString() {
            return this.describe();
        }
    }

    /**
     * Tries alternatives in declaration order with speculative diagnostic isolation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class AnyOfType implements BuiltinType {

        /**
         * Alternatives in declaration order.
         */
        @NotNull
        private final List<ValueType> alternatives;

        /**
         * Cached bounded description.
         */
        @NotNull
        private final String description;

        /**
         * Precomputed composition depth.
         */
        private final int depth;

        /**
         * First alternative descent, or {@code null}.
         */
        @Nullable
        private final Descent descent;

        /**
         * Stores validated alternatives and their precomputed metadata.
         *
         * @param alternatives alternatives in order
         * @param description cached description
         * @param depth precomputed depth
         * @param descent first available descent, or {@code null}
         */
        AnyOfType(@NotNull final List<ValueType> alternatives,
                @NotNull final String description,
                final int depth,
                @Nullable final Descent descent
        ) {
            this.alternatives = alternatives;
            this.description = description;
            this.depth = depth;
            this.descent = descent;
        }

        /**
         * Returns alternatives in declaration order for static traversal.
         *
         * @return the immutable alternative list
         */
        @NotNull
        List<ValueType> alternatives() {
            return this.alternatives;
        }

        /**
         * Returns the bounded disjunction description.
         *
         * @return at most 16 alternative descriptions and an optional omitted count
         */
        @Override
        @NotNull
        public String describe() {
            return this.description;
        }

        /**
         * Commits the first successful error-free alternative and discards every failed alternative's diagnostics.
         *
         * @param value the known value
         * @param context the active context
         * @return whether an alternative accepted without an effective error
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(context, "context");
            final ValidationContext internal = ValidationContext.from(context);
            for (final ValueType alternative : this.alternatives) {
                try (Speculation speculation = context.diagnostics().speculate()) {
                    final boolean accepted = internal.checkAlternative(
                            alternative, value, context.pathText(), context.valueSpan(), speculation);
                    if (accepted && !speculation.hasErrors()) {
                        speculation.commit();
                        return true;
                    }
                }
            }
            context.typeMismatch(this.description, value);
            return false;
        }

        /**
         * Returns one plus the greatest alternative depth.
         *
         * @return a value from two through 64
         */
        @Override
        public int depth() {
            return this.depth;
        }

        /**
         * Returns the first alternative that permits flattened descent.
         *
         * @return any-value or table descent, or {@code null}
         */
        @Override
        @Nullable
        public Descent descent() {
            return this.descent;
        }

        /**
         * Returns the same text as {@link #describe()}.
         *
         * @return the disjunction description
         */
        @Override
        @NotNull
        public String toString() {
            return this.description;
        }
    }

    /**
     * Describes how flattened resolved paths pass through one declared value type.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class Descent {

        /**
         * Shared unconstrained descent.
         */
        @NotNull
        static final Descent ANY = new Descent(null);

        /**
         * Nested table schema, or {@code null} for unconstrained descent.
         */
        @Nullable
        private final TableSchema table;

        /**
         * Creates one descent description.
         *
         * @param table nested schema, or {@code null} for unconstrained descent
         */
        private Descent(@Nullable final TableSchema table) {
            this.table = table;
        }

        /**
         * Creates table descent for one schema.
         *
         * @param table nested table schema
         * @return a new descent description
         */
        @NotNull
        static Descent table(@NotNull final TableSchema table) {
            return new Descent(table);
        }

        /**
         * Reports whether every descendant is accepted.
         *
         * @return {@code true} for unconstrained descent
         */
        boolean isAny() {
            return this.table == null;
        }

        /**
         * Returns the nested schema for table descent.
         *
         * @return the table schema, or {@code null} for unconstrained descent
         */
        @Nullable
        TableSchema table() {
            return this.table;
        }
    }
}
