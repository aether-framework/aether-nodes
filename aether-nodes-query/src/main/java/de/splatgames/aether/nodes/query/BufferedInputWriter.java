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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.InputDef;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Coalesces one update callback's input operations in first-pair-insertion order.
 *
 * <p>The linked map replaces values without moving an existing key, so the last set, remove or reload decides while
 * application remains deterministic. Sealing invalidates every public method before the engine inspects the buffer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BufferedInputWriter implements InputWriter {

    /**
     * Final operation for each touched pair in first-operation order.
     */
    @NotNull
    private final LinkedHashMap<InputKey, PendingInput> pending = new LinkedHashMap<>();

    /**
     * Whether callback code may still mutate the buffer.
     */
    private boolean open = true;

    /**
     * Creates an empty open writer.
     */
    BufferedInputWriter() {
    }

    /**
     * Buffers a low-durability value.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @param value the immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the callback already finished
     */
    @Override
    public <K, V> void set(@NotNull final InputDef<K, V> input, @NotNull final K key,
                           @NotNull final V value) {
        this.requireOpen();
        this.set(input, key, value, Durability.LOW);
    }

    /**
     * Buffers a value and explicit durability after validating arguments in declaration order.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @param value the immutable value
     * @param durability the requested durability
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the callback already finished
     */
    @Override
    @SuppressWarnings("EnumOrdinal") // Durability declaration order is the persisted vector-index contract.
    public <K, V> void set(@NotNull final InputDef<K, V> input, @NotNull final K key,
                           @NotNull final V value, @NotNull final Durability durability) {
        this.requireOpen();
        final InputDef<K, V> checkedInput = Objects.requireNonNull(input, "input");
        final K checkedKey = Objects.requireNonNull(key, "key");
        requireNonArrayKey(checkedKey);
        final V checkedValue = Objects.requireNonNull(value, "value");
        final Durability checkedDurability = Objects.requireNonNull(durability, "durability");
        this.pending.put(new InputKey(checkedInput, checkedKey),
                new PendingInput(checkedValue, checkedDurability.ordinal()));
    }

    /**
     * Buffers removal after validating arguments in declaration order.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the input definition
     * @param key the structural key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the callback already finished
     */
    @Override
    public <K, V> void remove(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireOpen();
        final InputDef<K, V> checkedInput = Objects.requireNonNull(input, "input");
        final K checkedKey = Objects.requireNonNull(key, "key");
        requireNonArrayKey(checkedKey);
        this.pending.put(new InputKey(checkedInput, checkedKey), PendingInput.REMOVE);
    }

    /**
     * Buffers return of one pair to its configured loader.
     *
     * @param <K> the key type
     * @param <V> the value type
     * @param input the loader-backed input definition
     * @param key the structural key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array or {@code input} has no loader
     * @throws IllegalStateException if the callback already finished
     */
    @Override
    public <K, V> void reload(@NotNull final InputDef<K, V> input, @NotNull final K key) {
        this.requireOpen();
        final InputDef<K, V> checkedInput = Objects.requireNonNull(input, "input");
        final K checkedKey = Objects.requireNonNull(key, "key");
        requireNonArrayKey(checkedKey);
        if (checkedInput.loader() == null) {
            throw new IllegalArgumentException("input \"" + checkedInput.name() + "\" has no loader");
        }
        this.pending.put(new InputKey(checkedInput, checkedKey), PendingInput.REMOVE);
    }

    /**
     * Invalidates callback access permanently.
     */
    void seal() {
        this.open = false;
    }

    /**
     * Returns the sealed deterministic operation sequence for writer application.
     *
     * @return a read-only view in first-pair-insertion order
     * @throws IllegalStateException if the callback remains active
     */
    @NotNull
    Map<InputKey, PendingInput> pending() {
        if (this.open) {
            throw new IllegalStateException("an input update buffer cannot be applied before its callback finishes");
        }
        return java.util.Collections.unmodifiableMap(this.pending);
    }

    /**
     * Rejects calls after the update callback has completed.
     *
     * @throws IllegalStateException if the writer is sealed
     */
    private void requireOpen() {
        if (!this.open) {
            throw new IllegalStateException("this input writer belongs to an update that already finished");
        }
    }

    /**
     * Rejects an array as a top-level structural input key.
     *
     * @param key the non-null candidate key
     * @throws IllegalArgumentException if {@code key} is an array
     */
    private static void requireNonArrayKey(@NotNull final Object key) {
        if (key.getClass().isArray()) {
            throw new IllegalArgumentException(
                    "an input key must not be an array: " + key.getClass().getTypeName());
        }
    }
}
