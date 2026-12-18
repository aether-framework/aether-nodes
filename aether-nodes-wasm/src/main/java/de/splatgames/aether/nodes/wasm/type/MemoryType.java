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

package de.splatgames.aether.nodes.wasm.type;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents the address width and page limits of a WebAssembly memory.
 *
 * <p>Semantic page caps are checked by builders and validators rather than by this value. Instances are immutable and
 * thread-safe.
 *
 * @param limits the unsigned memory page limits
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Limits
 */
public record MemoryType(@NotNull Limits limits) {

    /**
     * Rejects absent limits without applying semantic page validation.
     *
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MemoryType {
        Objects.requireNonNull(limits, "limits");
    }

    /**
     * Compares the structural memory limits.
     *
     * @param other the candidate value
     * @return {@code true} for another memory type with equal limits
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof MemoryType memory && limits().equals(memory.limits());
    }

    /**
     * Returns the deterministic limits hash.
     *
     * @return {@link Limits#hashCode()}
     */
    @Override
    public int hashCode() {
        return limits().hashCode();
    }

    /**
     * Returns the WebAssembly text-format memory type.
     *
     * @return text in the form {@code (memory i32 1 2)}
     */
    @NotNull
    @Override
    public String toString() {
        return "(memory " + limits() + ')';
    }
}
