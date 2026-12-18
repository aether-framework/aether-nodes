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

package de.splatgames.aether.nodes.wasm.internal.module;

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.TypeHandleAccess;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implements decoder-only access to the package-private type-handle constructor and identity fields.
 *
 * <p>Negative owner identifiers are allocated in descending order so no decoded handle can pass a module builder's
 * positive ownership check.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeHandleMinter implements TypeHandleAccess.Accessor {

    /**
     * Next negative owner identifier, allocated atomically in descending order.
     */
    @NotNull
    private static final AtomicLong NEXT_OWNER = new AtomicLong(-1);

    /**
     * Creates the stateless accessor installed by {@link WasmFeatures}.
     */
    public TypeHandleMinter() {
    }

    /**
     * Allocates without wrapping through {@link Long#MIN_VALUE}.
     *
     * @return a fresh negative owner identifier
     * @throws IllegalStateException if every negative identifier has been allocated
     */
    @Override
    public long newOwner() {
        while (true) {
            final long current = NEXT_OWNER.get();
            if (current == Long.MIN_VALUE) {
                throw new IllegalStateException("decoded type-handle owner identifiers are exhausted");
            }
            if (NEXT_OWNER.compareAndSet(current, current - 1)) {
                return current;
            }
        }
    }

    /**
     * Creates one handle only for a decoder-owned negative identifier.
     *
     * @param owner the negative decoded-module owner
     * @param serial the owner-local type-index serial
     * @param debugName the decimal type-index debug name
     * @return a new immutable type handle
     * @throws NullPointerException if {@code debugName} is {@code null}
     * @throws IllegalArgumentException if {@code owner} is not negative
     */
    @NotNull
    @Override
    public TypeHandle mint(final long owner, final int serial, @NotNull final String debugName) {
        Objects.requireNonNull(debugName, "debugName");
        if (owner >= 0) {
            throw new IllegalArgumentException("decoded type-handle owner must be negative: " + owner);
        }
        return new TypeHandle(owner, serial, debugName);
    }

    /**
     * Reads the package-private owner identity.
     *
     * @param handle the non-null symbolic handle
     * @return the handle's owner identifier
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @Override
    public long owner(@NotNull final TypeHandle handle) {
        return Objects.requireNonNull(handle, "handle").builderId();
    }

    /**
     * Reads the package-private owner-local serial.
     *
     * @param handle the non-null symbolic handle
     * @return the handle's serial
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @Override
    public int serial(@NotNull final TypeHandle handle) {
        return Objects.requireNonNull(handle, "handle").serial();
    }
}
