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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Implements parsed option access with identity lookup and separately ordered output lists.
 *
 * <p>The identity map is used only for lookup. Every externally observable iteration follows the option set's sorted
 * key list or an immutable encounter-order list. Instances are immutable and thread-safe when retained values are.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OptionValues implements ParsedOptions {

    /**
     * Declares membership, defaults, ordering, and tracking.
     */
    @NotNull
    private final OptionSet optionSet;

    /**
     * Looks up retained occurrences without supplying iteration order.
     */
    @NotNull
    private final IdentityHashMap<OptionKey<?>, List<OptionValue<?>>> values;

    /**
     * Retains every successfully given value in global sequence order.
     */
    @NotNull
    private final List<OptionValue<?>> occurrences;

    /**
     * Retains operand text in encounter order.
     */
    @NotNull
    private final List<String> operands;

    /**
     * Retains provenance parallel to operands.
     */
    @NotNull
    private final List<ValueOrigin> operandOrigins;

    /**
     * Copies one complete parsed state and rebuilds its identity lookup.
     *
     * @param optionSet declaring set
     * @param occurrences given values in sequence order
     * @param operands operand text
     * @param operandOrigins operand origins parallel to text
     * @throws NullPointerException if a component or list element is {@code null}
     * @throws IllegalArgumentException if operand list sizes differ or an occurrence sequence is inconsistent
     */
    OptionValues(@NotNull final OptionSet optionSet,
            @NotNull final List<OptionValue<?>> occurrences,
            @NotNull final List<String> operands,
            @NotNull final List<ValueOrigin> operandOrigins) {
        this.optionSet = Objects.requireNonNull(optionSet, "optionSet");
        this.occurrences = List.copyOf(Objects.requireNonNull(occurrences, "occurrences"));
        this.operands = List.copyOf(Objects.requireNonNull(operands, "operands"));
        this.operandOrigins = List.copyOf(Objects.requireNonNull(operandOrigins, "operandOrigins"));
        if (this.operands.size() != this.operandOrigins.size()) {
            throw new IllegalArgumentException("operand text and origin lists must have equal sizes");
        }
        final IdentityHashMap<OptionKey<?>, List<OptionValue<?>>> mutable = new IdentityHashMap<>();
        for (int index = 0; index < this.occurrences.size(); index++) {
            final OptionValue<?> occurrence = this.occurrences.get(index);
            if (occurrence.sequence() != index) {
                throw new IllegalArgumentException(
                        "option occurrence sequence " + occurrence.sequence() + " does not match index " + index);
            }
            if (!optionSet.contains(occurrence.key())) {
                throw new IllegalArgumentException("occurrence key is not in option set: " + occurrence.key());
            }
            mutable.computeIfAbsent(occurrence.key(), ignored -> new ArrayList<>()).add(occurrence);
        }
        this.values = new IdentityHashMap<>();
        for (final Map.Entry<OptionKey<?>, List<OptionValue<?>>> entry : mutable.entrySet()) {
            this.values.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
    }

    /**
     * Returns the declaration set that owns every retained key.
     *
     * @return owning option set
     */
    @NotNull
    @Override
    public OptionSet optionSet() {
        return this.optionSet;
    }

    /**
     * Returns an effective value or rejects absence.
     *
     * @param <T> option value type
     * @param key member key
     * @return effective value
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is foreign
     * @throws IllegalStateException if no value or default exists
     */
    @NotNull
    @Override
    public <T> T get(@NotNull final OptionKey<T> key) {
        final T value = this.find(key);
        if (value == null) {
            throw new IllegalStateException("option " + key.longName() + " has no value and no default");
        }
        return value;
    }

    /**
     * Finds the final given value or declaration default.
     *
     * @param <T> option value type
     * @param key member key
     * @return effective value or {@code null}
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is foreign
     */
    @Nullable
    @Override
    public <T> T find(@NotNull final OptionKey<T> key) {
        this.requireMember(key);
        final List<OptionValue<?>> retained = this.values.get(key);
        if (retained != null && !retained.isEmpty()) {
            @SuppressWarnings("unchecked") final T value = (T) retained.getLast().value();
            return value;
        }
        return key.defaultValue();
    }

    /**
     * Returns every appended value or the one effective non-appended value.
     *
     * @param <T> option value type
     * @param key member key
     * @return immutable effective-value list
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is foreign
     */
    @NotNull
    @Override
    public <T> @Unmodifiable List<T> getAll(@NotNull final OptionKey<T> key) {
        this.requireMember(key);
        final List<OptionValue<?>> retained = this.values.get(key);
        if (key.repetition() == Repetition.APPEND) {
            if (retained == null) {
                return List.of();
            }
            final List<T> result = new ArrayList<>(retained.size());
            for (final OptionValue<?> occurrence : retained) {
                @SuppressWarnings("unchecked") final T value = (T) occurrence.value();
                result.add(value);
            }
            return List.copyOf(result);
        }
        final T value = this.find(key);
        return value == null ? List.of() : List.of(value);
    }

    /**
     * Returns final given provenance or a default marker.
     *
     * @param key member key
     * @return effective origin
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is foreign
     */
    @NotNull
    @Override
    public ValueOrigin originOf(@NotNull final OptionKey<?> key) {
        this.requireMember(key);
        final List<OptionValue<?>> retained = this.values.get(key);
        return retained == null || retained.isEmpty()
                ? new ValueOrigin.Default() : retained.getLast().origin();
    }

    /**
     * Returns every retained occurrence in sequence order.
     *
     * @return immutable global occurrence list
     */
    @NotNull
    @Override
    public @Unmodifiable List<OptionValue<?>> occurrences() {
        return this.occurrences;
    }

    /**
     * Returns operand text in encounter order.
     *
     * @return immutable operands
     */
    @NotNull
    @Override
    public @Unmodifiable List<String> operands() {
        return this.operands;
    }

    /**
     * Returns provenance parallel to the operands.
     *
     * @return immutable operand origins
     */
    @NotNull
    @Override
    public @Unmodifiable List<ValueOrigin> operandOrigins() {
        return this.operandOrigins;
    }

    /**
     * Appends a programmatic occurrence that becomes effective for non-appending keys.
     *
     * @param <T> option value type
     * @param key member key
     * @param value non-null typed value
     * @return updated immutable options
     * @throws NullPointerException if {@code key} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code key} is foreign
     */
    @NotNull
    @Override
    public <T> ParsedOptions with(@NotNull final OptionKey<T> key, @NotNull final T value) {
        this.requireMember(key);
        Objects.requireNonNull(value, "value");
        final List<OptionValue<?>> updated = new ArrayList<>(this.occurrences);
        updated.add(new OptionValue<>(key, value, new ValueOrigin.Api(), updated.size()));
        return new OptionValues(this.optionSet, updated, this.operands, this.operandOrigins);
    }

    /**
     * Preflights and writes tracked values in canonical key order.
     *
     * <p>Canonical forms are resolved before any writer record is added, so a missing form leaves the writer unchanged
     * and usable.
     *
     * @param writer key writer; it need be open only when this set has tracked keys
     * @throws NullPointerException if {@code writer} is {@code null}
     * @throws IllegalStateException if a tracked value lacks a canonical form or a tracked record is written to a
     *         finished writer
     */
    @Override
    public void writeTracked(@NotNull final KeyWriter writer) {
        Objects.requireNonNull(writer, "writer");
        final Map<String, List<String>> tracked = new LinkedHashMap<>();
        for (final OptionKey<?> key : this.optionSet.keys()) {
            if (key.tracking() == Tracking.UNTRACKED) {
                continue;
            }
            final List<String> canonicalValues = new ArrayList<>();
            for (final Object value : this.getAllUnchecked(key)) {
                canonicalValues.add(key.canonicalValue(value));
            }
            tracked.put(key.longName(), List.copyOf(canonicalValues));
        }
        for (final Map.Entry<String, List<String>> entry : tracked.entrySet()) {
            final String field = "option " + entry.getKey();
            writer.put(field, (long) entry.getValue().size());
            for (final String value : entry.getValue()) {
                writer.put(field + " value", value);
            }
        }
    }

    /**
     * Returns a bounded count summary rather than dumping values or operands.
     *
     * @return retained occurrence and operand counts
     */
    @NotNull
    @Override
    public String toString() {
        return "ParsedOptions[" + this.occurrences.size() + " values, " + this.operands.size() + " operands]";
    }

    /**
     * Rejects a null or foreign identity key.
     *
     * @param key candidate key
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is not in the set
     */
    private void requireMember(@NotNull final OptionKey<?> key) {
        Objects.requireNonNull(key, "key");
        if (!this.optionSet.contains(key)) {
            throw new IllegalArgumentException("option key is not in this option set: " + key);
        }
    }

    /**
     * Bridges a wildcard key to its type-safe public effective-value operation.
     *
     * @param key member key
     * @return immutable effective values
     */
    @NotNull
    private List<?> getAllUnchecked(@NotNull final OptionKey<?> key) {
        return this.getAll(key);
    }
}
