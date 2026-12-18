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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Loads an optional input value from a stable outside-world snapshot.
 *
 * <p>A loader runs untracked and at most once at a time per key in one evaluator, including when it returns
 * {@code null} for an absent value. Concurrent readers of that key wait and share the loaded value or absence. A
 * non-cancellation thrown value is handed to every current reader unchanged, leaves the slot unloaded and is converted
 * by an enclosing query execution when one exists; a later read retries the loader. A cancelled loader lets an
 * uncancelled reader retry the load under its own task, while a reader with a cancelled token throws that token's
 * cancellation. A loader must not call back into the same evaluator. Resource-backed implementations normally read
 * through a stable {@code ResourceResolver} snapshot.
 *
 * <h2>Thread safety</h2>
 * One loader may be invoked concurrently for distinct keys and by different evaluators. Implementations must safely
 * read their captured snapshot and coordinate any mutable state they share.
 *
 * @param <K> the structural input key type
 * @param <V> the input value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InputDef
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface InputLoader<K, V> {

    /**
     * Loads one value without recording nested dependencies.
     *
     * @param key the non-null structural key
     * @return the loaded value, or {@code null} when absent
     */
    @Nullable
    V load(@NotNull final K key);
}
