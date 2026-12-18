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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Bridges the decoder to package-private {@link TypeHandle} construction and identity state.
 *
 * <p>The owning WebAssembly package installs the first accessor during {@code WasmFeatures} initialization.
 * Installation is synchronized and first-wins; reads use one volatile snapshot. Decoder owner identifiers are negative,
 * keeping them disjoint from module-builder identifiers.
 *
 * <h2>Thread safety</h2>
 * Accessor publication and owner allocation are thread-safe. Minted handles are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeHandle
 */
@ApiStatus.Internal
public final class TypeHandleAccess {

    /**
     * Accessor installed by the owning WebAssembly package.
     */
    @Nullable
    private static volatile Accessor accessor;

    /**
     * Prevents construction of the internal bridge.
     */
    private TypeHandleAccess() {
        throw new AssertionError("no instances");
    }

    /**
     * Installs the first type-handle accessor and ignores later installations.
     *
     * @param candidate the accessor candidate
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    public static synchronized void install(@NotNull final Accessor candidate) {
        Objects.requireNonNull(candidate, "accessor");
        if (TypeHandleAccess.accessor == null) {
            TypeHandleAccess.accessor = candidate;
        }
    }

    /**
     * Allocates a fresh negative owner identifier for one decoded module.
     *
     * @return a negative identifier distinct from every earlier decoder owner
     * @throws IllegalStateException if all negative owner identifiers have been exhausted
     */
    public static long newOwner() {
        return installed().newOwner();
    }

    /**
     * Mints one decoder-owned symbolic type handle.
     *
     * @param owner the negative decoded-module owner identifier
     * @param serial the decoder-local serial
     * @param debugName the bounded type-index debug name
     * @return a new immutable handle
     * @throws NullPointerException if {@code debugName} is {@code null}
     * @throws IllegalArgumentException if {@code owner} is not negative
     * @throws IllegalStateException if the accessor was not installed
     */
    @NotNull
    public static TypeHandle mint(final long owner, final int serial, @NotNull final String debugName) {
        Objects.requireNonNull(debugName, "debugName");
        return installed().mint(owner, serial, debugName);
    }

    /**
     * Returns a type handle's owner identifier.
     *
     * @param handle the initialized symbolic handle
     * @return its builder or decoder owner identifier
     * @throws NullPointerException if {@code handle} is {@code null}
     * @throws IllegalStateException if the accessor was not installed
     */
    public static long owner(@NotNull final TypeHandle handle) {
        Objects.requireNonNull(handle, "handle");
        return installed().owner(handle);
    }

    /**
     * Returns a type handle's owner-local serial.
     *
     * @param handle the initialized symbolic handle
     * @return its owner-local serial
     * @throws NullPointerException if {@code handle} is {@code null}
     * @throws IllegalStateException if the accessor was not installed
     */
    public static int serial(@NotNull final TypeHandle handle) {
        Objects.requireNonNull(handle, "handle");
        return installed().serial(handle);
    }

    /**
     * Returns the published accessor or reports broken class initialization.
     *
     * @return the installed accessor
     * @throws IllegalStateException if no accessor has been installed
     */
    @NotNull
    private static Accessor installed() {
        final Accessor installed = TypeHandleAccess.accessor;
        if (installed == null) {
            throw new IllegalStateException("type handle access was not installed");
        }
        return installed;
    }

    /**
     * Defines package-private type-handle operations required by the binary decoder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public interface Accessor {

        /**
         * Allocates one decoder owner identifier.
         *
         * @return a fresh negative identifier
         * @throws IllegalStateException if identifiers are exhausted
         */
        long newOwner();

        /**
         * Creates one decoder-owned handle.
         *
         * @param owner the negative owner identifier
         * @param serial the owner-local serial
         * @param debugName the type-index debug name
         * @return a new immutable handle
         * @throws NullPointerException if {@code debugName} is {@code null}
         * @throws IllegalArgumentException if {@code owner} is not negative
         */
        @NotNull
        TypeHandle mint(final long owner, final int serial, @NotNull final String debugName);

        /**
         * Reads one handle's owner identifier.
         *
         * @param handle the symbolic handle
         * @return its owner identifier
         */
        long owner(@NotNull final TypeHandle handle);

        /**
         * Reads one handle's owner-local serial.
         *
         * @param handle the symbolic handle
         * @return its serial
         */
        int serial(@NotNull final TypeHandle handle);
    }
}
