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

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Gives recorded dependency arrays one element type for query and input slots.
 *
 * <p>Definitions remain erased here because each slot table is selected through the definition's dense index. Keys are
 * validated before slot construction and are immutable by caller contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
abstract sealed class EngineSlot permits QuerySlot, InputSlot {

    /**
     * Identity-addressed query or input definition.
     */
    @NotNull
    final Object definition;

    /**
     * Non-array structural key.
     */
    @NotNull
    final Object key;

    /**
     * Retains one validated definition-and-key pair.
     *
     * @param definition the query or input definition
     * @param key the non-array structural key
     * @throws NullPointerException if an argument is {@code null}
     */
    EngineSlot(@NotNull final Object definition, @NotNull final Object key) {
        this.definition = Objects.requireNonNull(definition, "definition");
        this.key = Objects.requireNonNull(key, "key");
    }
}
