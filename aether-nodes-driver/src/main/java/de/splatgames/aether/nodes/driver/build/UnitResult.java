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

package de.splatgames.aether.nodes.driver.build;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Carries the optional serialized interface produced by one compiled unit.
 *
 * <p>A {@code null} value means the unit has no interface for dependents. The engine discards the value when
 * compilation
 * reported an error or no {@link InterfaceCodec} is configured. Values are immutable and thread-safe.
 *
 * @param <I> language-specific interface type
 * @param interfaceValue optional interface value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UnitResult<I>(@Nullable I interfaceValue) {

    /**
     * Shared value used by {@link #none()}; identity is not part of the contract.
     */
    @NotNull
    private static final UnitResult<?> NONE = new UnitResult<>(null);

    /**
     * Creates a result carrying the supplied interface value.
     *
     * @param <I> language-specific interface type
     * @param interfaceValue optional interface value
     * @return a new result
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <I> UnitResult<I> of(@Nullable final I interfaceValue) {
        return new UnitResult<>(interfaceValue);
    }

    /**
     * Returns a result with no interface value.
     *
     * <p>The implementation may share an instance; callers compare results by value rather than identity.
     *
     * @param <I> language-specific interface type
     * @return a result whose interface value is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("unchecked")
    public static <I> UnitResult<I> none() {
        return (UnitResult<I>) NONE;
    }
}
