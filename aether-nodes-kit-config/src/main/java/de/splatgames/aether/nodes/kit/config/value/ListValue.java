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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents an ordered configuration list whose elements may carry source sites.
 *
 * <p>Structural equality includes element order and sites. {@link #sameAs(ConfigValue)} includes element order but
 * ignores
 * sites. Equality, sameness, and hashing walk arbitrarily deep configuration containers iteratively. The text form is
 * bounded and reports only the list size.
 *
 * <p>The input list is copied, the returned component list is unmodifiable, and the value is immutable and thread-safe.
 * Structural operations are linear in the number of nested values and have no cancellation overload because they
 * inspect
 * values already held by the caller.
 *
 * @param elements the ordered, non-null elements
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Element
 */
public record ListValue(@NotNull @Unmodifiable List<Element> elements) implements ConfigValue {

    /**
     * Validates, copies, and creates a list value.
     *
     * @throws NullPointerException if {@code elements} or one of its entries is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ListValue {
        Objects.requireNonNull(elements, "elements");
        int index = 0;
        for (final Element element : elements) {
            Objects.requireNonNull(element, "elements[" + index + "]");
            index++;
        }
        elements = List.copyOf(elements);
    }

    /**
     * Creates a list from values without element source sites.
     *
     * <p>The array is copied. Supplying no values creates an empty list.
     *
     * @param values the values in list order
     * @return a new list whose element sites are {@code null}
     * @throws NullPointerException if {@code values} or one of its elements is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static ListValue of(@NotNull final ConfigValue... values) {
        Objects.requireNonNull(values, "values");
        final List<Element> elements = new ArrayList<>(values.length);
        for (int index = 0; index < values.length; index++) {
            final ConfigValue value = Objects.requireNonNull(values[index], "values[" + index + "]");
            elements.add(new Element(value, null));
        }
        return new ListValue(elements);
    }

    /**
     * Returns the built-in list type name.
     *
     * @return {@code list}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "list";
    }

    /**
     * Compares nested content while ignoring element sites.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} is a list with element-wise site-independent content in the same order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        return ValueEquality.same(this, Objects.requireNonNull(other, "other"));
    }

    /**
     * Compares nested content and element sites without recursive Java calls.
     *
     * @param other the candidate value
     * @return {@code true} when {@code other} is a structurally equal list
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final ListValue list && ValueEquality.equal(this, list);
    }

    /**
     * Returns an order- and site-sensitive structural hash computed iteratively.
     *
     * @return the deterministic structural hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ValueEquality.hash(this);
    }

    /**
     * Returns a bounded rendering that does not traverse element values.
     *
     * @return text in the form {@code ListValue[size=2]}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ListValue[size=" + this.elements.size() + "]";
    }

    /**
     * Associates one configuration value with its optional source site in a list.
     *
     * <p>Values are immutable and thread-safe. Record equality includes both components and delegates nested value
     * equality to its iterative implementation.
     *
     * @param value the non-null element value
     * @param site the element source site, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ListValue
     */
    public record Element(@NotNull ConfigValue value, @Nullable Span site) {

        /**
         * Validates and creates a list element.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Element {
            Objects.requireNonNull(value, "value");
        }

        /**
         * Compares the value and source site carried by two elements.
         *
         * @param other the candidate value
         * @return {@code true} when value and site are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || other instanceof final Element element
                    && this.value.equals(element.value) && Objects.equals(this.site, element.site);
        }

        /**
         * Returns a deterministic hash that remains structural for arbitrarily nested values.
         *
         * @return the value and site hash
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return 31 * ValueEquality.hash(this.value) + Objects.hashCode(this.site);
        }
    }
}
