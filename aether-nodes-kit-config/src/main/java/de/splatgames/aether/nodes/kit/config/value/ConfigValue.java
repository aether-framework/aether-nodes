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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents one value in the closed configuration value vocabulary.
 *
 * <p>The permitted set is frozen, so exhaustive switches over the ten concrete value types are safe. Equality is
 * structural and includes provenance sites. {@link #sameAs(ConfigValue)} compares configuration meaning instead: list
 * element sites and table key and value sites are ignored, and table entry order is ignored by both comparisons.
 * Concrete
 * types must match, so an integer is not the same as a numerically equal float. Neither comparison forces a deferred
 * value.
 *
 * <p>The following compiled example contrasts structural equality with site-independent sameness.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configSameAs :
 * final ListValue first = new ListValue(List.of(
 *         new ListValue.Element(IntegerValue.of(1), Span.of(0, 10, 11))));
 * final ListValue second = new ListValue(List.of(
 *         new ListValue.Element(IntegerValue.of(1), Span.of(1, 3, 4))));
 * // first.equals(second) -> false
 * // first.sameAs(second) -> true
 * }
 * <!-- @formatter:on -->
 *
 * <p>Values are immutable and thread-safe, subject to the payload contract of {@link OpaqueValue}. Structural
 * operations
 * over nested list and table values are iterative and linear in the number of values, with sorting of each table's keys
 * adding {@code O(k log k)} work for a table of {@code k} entries. These walks inspect values already held by the
 * caller
 * and therefore have no cancellation overload.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ListValue
 * @see TableValue
 */
public sealed interface ConfigValue permits NullValue, BooleanValue, IntegerValue, FloatValue, StringValue, ListValue,
        TableValue, UnknownValue, DeferredValue, OpaqueValue {

    /**
     * Returns the stable lower-case name used to describe the concrete value kind.
     *
     * @return the non-empty value type name
     */
    @Contract(pure = true)
    @NotNull
    String typeName();

    /**
     * Compares configuration meaning while ignoring provenance sites and table insertion order.
     *
     * @param other the value to compare with
     * @return {@code true} when both values have the same concrete type and site-independent content
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    boolean sameAs(@NotNull final ConfigValue other);
}
