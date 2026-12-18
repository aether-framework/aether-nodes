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

package de.splatgames.aether.nodes.wasm.handle;

import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies one symbolic WebAssembly memory by builder-local identity.
 *
 * <p>Only a module builder creates instances. Equality is identity-based. A builder identifier and cross-kind serial
 * keep hashes well distributed when handles from separate builders coexist. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmHandle
 */
public final class MemoryHandle implements WasmHandle {

    /**
     * Identifier distinct among builders whose handles can coexist.
     */
    private final long builderId;

    /**
     * Builder-local serial shared across every handle kind.
     */
    private final int serial;

    /**
     * Arbitrary unescaped name for diagnostics and bounded text.
     */
    @NotNull
    private final String debugName;

    /**
     * Static WebAssembly type recorded when the handle is declared.
     */
    @NotNull
    private final MemoryType type;

    /**
     * Creates a symbolic handle owned by the calling module builder.
     *
     * <p>The creating builder supplies an identifier distinct from every builder whose handles can coexist and numbers
     * every handle kind from one counter, making {@code serial} unique within that builder.
     *
     * @param builderId the identifier distinct among relevant builders
     * @param serial the builder-local identity serial
     * @param debugName the arbitrary debug name; an empty or duplicate name is accepted
     * @param type the declared WebAssembly type
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @ApiStatus.Internal
    public MemoryHandle(final long builderId, final int serial, @NotNull final String debugName,
                 @NotNull final MemoryType type) {
        this.builderId = builderId;
        this.serial = serial;
        this.debugName = Objects.requireNonNull(debugName, "debugName");
        this.type = Objects.requireNonNull(type, "type");
    }

    /**
     * Returns the arbitrary unescaped debug name.
     *
     * @return the supplied name; it may be empty or duplicate another handle's name
     */
    @NotNull
    @Override
    public String debugName() {
        return this.debugName;
    }

    /**
     * Returns the static WebAssembly type recorded at declaration.
     *
     * @return the immutable declared type
     */
    @NotNull
    public MemoryType type() {
        return this.type;
    }

    /**
     * Returns the builder identifier used for ownership checks and hash distribution.
     *
     * @return the identifier supplied by the creating builder
     */
    @ApiStatus.Internal
    public long builderId() {
        return this.builderId;
    }

    /**
     * Returns the builder-local serial used for deterministic hashing and layout bookkeeping.
     *
     * @return the serial assigned from the builder's cross-kind counter
     */
    @ApiStatus.Internal
    public int serial() {
        return this.serial;
    }

    /**
     * Preserves identity equality independently of names, types, builder identifiers and serial values.
     *
     * @param other the candidate object
     * @return {@code true} only for this same object
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return super.equals(other);
    }

    /**
     * Returns a deterministic hash of the builder identifier and builder-local serial.
     *
     * @return {@code 31 * Long.hashCode(builderId) + serial * 0x9E3779B9}
     */
    @Override
    public int hashCode() {
        return 31 * Long.hashCode(this.builderId) + this.serial * 0x9E3779B9;
    }

    /**
     * Returns a bounded WebAssembly-text-style symbolic reference.
     *
     * @return {@code "memory $"} followed by the escaped and truncated debug name
     */
    @NotNull
    @Override
    public String toString() {
        return "memory " + DebugNames.render(this.debugName);
    }
}
