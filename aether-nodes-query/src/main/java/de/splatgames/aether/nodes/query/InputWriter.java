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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Buffers deterministic input changes inside one incremental update callback.
 *
 * <p>An input writer is confined to the thread running its callback and remains valid only until that callback returns
 * or throws. The engine publishes no operation until normal callback completion. Retaining a writer and invoking it
 * afterwards throws {@link IllegalStateException}.
 *
 * <p>Operations for the same identity-addressed input definition and equal key replace one another. The last operation
 * decides the final state, while distinct pairs retain the order of their first operation. The final state is compared
 * with the state before the update: an equivalent value at the same durability and removal of an absent value are not
 * changes and do not advance the revision. Removing or reloading a loader-backed pair discards an explicitly set state,
 * loaded value, loaded absence or failed load; the next read invokes the loader. A pair that has never been loaded and
 * has not failed is already unloaded.
 *
 * <h2>Thread safety</h2>
 * Writers are confined to their update callback thread and are not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncrementalQueryEngine#update(java.util.function.Consumer)
 */
@ApiStatus.Experimental
@ApiStatus.NonExtendable
public interface InputWriter {

    /**
     * Buffers a value at {@link Durability#LOW}.
     *
     * @param <K> the structural input-key type
     * @param <V> the input-value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @param value the non-null immutable value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the update callback already finished
     */
    <K, V> void set(@NotNull final InputDef<K, V> input, @NotNull final K key, @NotNull final V value);

    /**
     * Buffers a value and its expected change frequency.
     *
     * @param <K> the structural input-key type
     * @param <V> the input-value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @param value the non-null immutable value
     * @param durability the non-null durability level
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the update callback already finished
     */
    <K, V> void set(@NotNull final InputDef<K, V> input, @NotNull final K key, @NotNull final V value,
                    @NotNull final Durability durability);

    /**
     * Buffers removal of one stored input pair.
     *
     * @param <K> the structural input-key type
     * @param <V> the input-value type
     * @param input the identity-addressed input definition
     * @param key the non-array structural key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array
     * @throws IllegalStateException if the update callback already finished
     */
    <K, V> void remove(@NotNull final InputDef<K, V> input, @NotNull final K key);

    /**
     * Returns one loader-backed pair to its loader without invoking the loader during the update.
     *
     * <p>The next read invokes the loader. Reloading a retained set value, loaded value, loaded absence or failed load
     * is a change; reloading a never-loaded pair that has not failed is not. For the same pair, a later set overrides
     * reload and a later reload overrides set.
     *
     * @param <K> the structural input-key type
     * @param <V> the input-value type
     * @param input the loader-backed input definition
     * @param key the non-array structural key
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code key} is an array or {@code input} has no loader
     * @throws IllegalStateException if the update callback already finished
     */
    <K, V> void reload(@NotNull final InputDef<K, V> input, @NotNull final K key);
}
