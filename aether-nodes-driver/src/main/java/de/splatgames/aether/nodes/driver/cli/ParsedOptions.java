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

import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides immutable typed access to parsed option values, global occurrences, operands, and provenance.
 *
 * <p>Every key argument is checked by identity against {@link #optionSet()}. For non-appending keys, {@link #getAll}
 * returns only the effective value. For {@link Repetition#APPEND}, it returns every value in occurrence order and
 * {@link #get} returns the final one. Declaration defaults are effective values but never occurrences.
 *
 * <p>Implementations are immutable and thread-safe when their option values are. The interface is not implemented by
 * users.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface ParsedOptions {

    /**
     * Returns the declaration set that defines key identity and defaults.
     *
     * @return owning option set
     */
    @NotNull
    OptionSet optionSet();

    /**
     * Returns the effective value of a member key.
     *
     * @param <T> option value type
     * @param key member key
     * @return final given value or declaration default
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a member of {@link #optionSet()}
     * @throws IllegalStateException if the key has neither a given value nor a default
     */
    @NotNull
    <T> T get(@NotNull final OptionKey<T> key);

    /**
     * Finds the effective value of a member key.
     *
     * @param <T> option value type
     * @param key member key
     * @return final given value, declaration default, or {@code null} when absent
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a member of {@link #optionSet()}
     */
    @Nullable
    <T> T find(@NotNull final OptionKey<T> key);

    /**
     * Returns effective values of a member key according to its repetition policy.
     *
     * @param <T> option value type
     * @param key member key
     * @return every appended value, or a zero-or-one-element effective-value list
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a member of {@link #optionSet()}
     */
    @NotNull
    <T> @Unmodifiable List<T> getAll(@NotNull final OptionKey<T> key);

    /**
     * Returns the provenance of a member key's effective value.
     *
     * @param key member key
     * @return final given origin, or {@link ValueOrigin.Default} when no occurrence is given
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a member of {@link #optionSet()}
     */
    @NotNull
    ValueOrigin originOf(@NotNull final OptionKey<?> key);

    /**
     * Returns every successfully given value in global sequence order.
     *
     * @return immutable occurrence list; defaults are absent
     */
    @NotNull
    @Unmodifiable
    List<OptionValue<?>> occurrences();

    /**
     * Returns operands in encounter order.
     *
     * @return immutable operand text
     */
    @NotNull
    @Unmodifiable
    List<String> operands();

    /**
     * Returns origins parallel to {@link #operands()}.
     *
     * @return immutable operand origins
     */
    @NotNull
    @Unmodifiable
    List<ValueOrigin> operandOrigins();

    /**
     * Returns a copy with one programmatic value whose origin is {@link ValueOrigin.Api}.
     *
     * <p>Appending keys retain all earlier values. Other keys select the new value as effective without producing a
     * repetition diagnostic. Global occurrence order continues after the existing sequence.
     *
     * @param <T> option value type
     * @param key member key
     * @param value non-null typed value
     * @return immutable updated options
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not a member of {@link #optionSet()}
     */
    @NotNull
    @CheckReturnValue
    <T> ParsedOptions with(@NotNull final OptionKey<T> key, @NotNull final T value);

    /**
     * Writes every tracked key in long-name order, excluding provenance.
     *
     * <p>Defaults contribute exactly like equal explicit values. Unsupported value types require a canonical form on
     * the key. Canonical forms are resolved before any record is written, so such a failure leaves {@code writer}
     * unchanged and usable.
     *
     * @param writer action-key writer; it is required to be open only if this set has tracked keys
     * @throws NullPointerException if {@code writer} is {@code null}
     * @throws IllegalStateException if a tracked value has no canonical form or a tracked record is written to a
     *         finished writer
     */
    void writeTracked(@NotNull final KeyWriter writer);
}
