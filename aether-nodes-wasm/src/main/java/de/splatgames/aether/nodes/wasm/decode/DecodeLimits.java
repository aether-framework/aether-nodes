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

package de.splatgames.aether.nodes.wasm.decode;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Configures resource limits enforced while decoding a WebAssembly binary.
 *
 * <p>The limits protect decoder work and retained state; they are independent of Web platform validation limits. The
 * module-byte limit is checked before the input is copied. Control depth counts open structured instructions without
 * the
 * implicit expression frame. Function locals count declared locals but not parameters. The custom-metadata limit bounds
 * interpreted {@code name}, {@code producers}, {@code sourceMappingURL} and {@code build_id} payloads only: oversized
 * payloads remain available as raw custom sections and produce {@code AN0758} or {@code AN0759}. Exceeding the other
 * limits produces {@code AN0762}.
 *
 * <p>Every {@code with*} method returns a fresh immutable value. Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmReader
 */
public final class DecodeLimits {

    /**
     * Default maximum module byte length: one gibibyte.
     */
    public static final long DEFAULT_MAX_MODULE_BYTES = 1_073_741_824L;

    /**
     * Default maximum number of simultaneously open structured control frames.
     */
    public static final int DEFAULT_MAX_CONTROL_DEPTH = 65_536;

    /**
     * Default maximum declared local count in one function.
     */
    public static final long DEFAULT_MAX_FUNCTION_LOCALS = 1_000_000L;

    /**
     * Default maximum interpreted name-section payload length: sixteen mebibytes.
     */
    public static final int DEFAULT_MAX_NAME_SECTION_BYTES = 16_777_216;

    /**
     * Shared default value.
     */
    @NotNull
    private static final DecodeLimits DEFAULTS = new DecodeLimits(
            DEFAULT_MAX_MODULE_BYTES,
            DEFAULT_MAX_CONTROL_DEPTH,
            DEFAULT_MAX_FUNCTION_LOCALS,
            DEFAULT_MAX_NAME_SECTION_BYTES);

    /**
     * Maximum accepted input length before copying.
     */
    private final long maxModuleBytes;

    /**
     * Maximum structured-control nesting depth.
     */
    private final int maxControlDepth;

    /**
     * Maximum declared local count in one function.
     */
    private final long maxFunctionLocals;

    /**
     * Maximum recognized custom-metadata payload interpreted structurally.
     */
    private final int maxNameSectionBytes;

    /**
     * Creates a validated immutable limit set.
     *
     * @param maxModuleBytes the non-negative input byte limit
     * @param maxControlDepth the control depth from one through one million
     * @param maxFunctionLocals the unsigned 32-bit local limit
     * @param maxNameSectionBytes the non-negative name payload limit
     */
    private DecodeLimits(final long maxModuleBytes, final int maxControlDepth, final long maxFunctionLocals,
                         final int maxNameSectionBytes) {
        this.maxModuleBytes = maxModuleBytes;
        this.maxControlDepth = maxControlDepth;
        this.maxFunctionLocals = maxFunctionLocals;
        this.maxNameSectionBytes = maxNameSectionBytes;
    }

    /**
     * Returns the shared decoder defaults.
     *
     * @return the immutable default limit set
     */
    @NotNull
    @Contract(pure = true)
    public static DecodeLimits defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the maximum input byte length checked before copying.
     *
     * @return the maximum input byte length checked before copying
     */
    @Contract(pure = true)
    public long maxModuleBytes() {
        return this.maxModuleBytes;
    }

    /**
     * Returns the maximum simultaneously open structured-control frames.
     *
     * @return the maximum simultaneously open structured-control frames
     */
    @Contract(pure = true)
    public int maxControlDepth() {
        return this.maxControlDepth;
    }

    /**
     * Returns the maximum declared local count in one function.
     *
     * @return the maximum declared local count in one function
     */
    @Contract(pure = true)
    public long maxFunctionLocals() {
        return this.maxFunctionLocals;
    }

    /**
     * Returns the maximum recognized custom-metadata payload interpreted structurally.
     *
     * @return byte limit shared by name and provenance sections
     */
    @Contract(pure = true)
    public int maxNameSectionBytes() {
        return this.maxNameSectionBytes;
    }

    /**
     * Returns a copy with a different module-byte limit.
     *
     * @param bytes the new limit from zero through {@link Long#MAX_VALUE}
     * @return a fresh immutable limit set
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DecodeLimits withMaxModuleBytes(@Range(from = 0, to = Long.MAX_VALUE) final long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("maximum module bytes must be between 0 and " + Long.MAX_VALUE + ": "
                    + bytes);
        }
        return new DecodeLimits(bytes, this.maxControlDepth, this.maxFunctionLocals, this.maxNameSectionBytes);
    }

    /**
     * Returns a copy with a different structured-control depth limit.
     *
     * @param depth the new limit from one through one million
     * @return a fresh immutable limit set
     * @throws IllegalArgumentException if {@code depth} is outside one through one million
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DecodeLimits withMaxControlDepth(@Range(from = 1, to = 1_000_000) final int depth) {
        if (depth < 1 || depth > 1_000_000) {
            throw new IllegalArgumentException("maximum control depth must be between 1 and 1000000: " + depth);
        }
        return new DecodeLimits(this.maxModuleBytes, depth, this.maxFunctionLocals, this.maxNameSectionBytes);
    }

    /**
     * Returns a copy with a different per-function declared-local limit.
     *
     * @param locals the new unsigned 32-bit limit
     * @return a fresh immutable limit set
     * @throws IllegalArgumentException if {@code locals} is outside zero through 4,294,967,295
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DecodeLimits withMaxFunctionLocals(
            @Range(from = 0, to = 4_294_967_295L) final long locals) {
        if (locals < 0 || locals > 0xFFFF_FFFFL) {
            throw new IllegalArgumentException(
                    "maximum function locals must be between 0 and 4294967295: " + locals);
        }
        return new DecodeLimits(this.maxModuleBytes, this.maxControlDepth, locals, this.maxNameSectionBytes);
    }

    /**
     * Returns a copy with a different interpreted name-section byte limit.
     *
     * @param bytes the new non-negative payload limit
     * @return a fresh immutable limit set
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DecodeLimits withMaxNameSectionBytes(@Range(from = 0, to = Integer.MAX_VALUE) final int bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException(
                    "maximum name section bytes must be between 0 and " + Integer.MAX_VALUE + ": " + bytes);
        }
        return new DecodeLimits(this.maxModuleBytes, this.maxControlDepth, this.maxFunctionLocals, bytes);
    }

    /**
     * Compares every configured resource bound.
     *
     * @param other the candidate value
     * @return {@code true} for another limit set with equal values
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof DecodeLimits limits
                && this.maxModuleBytes == limits.maxModuleBytes
                && this.maxControlDepth == limits.maxControlDepth
                && this.maxFunctionLocals == limits.maxFunctionLocals
                && this.maxNameSectionBytes == limits.maxNameSectionBytes;
    }

    /**
     * Returns a deterministic hash over all four resource bounds.
     *
     * @return the component hash
     */
    @Override
    public int hashCode() {
        int hash = Long.hashCode(this.maxModuleBytes);
        hash = 31 * hash + this.maxControlDepth;
        hash = 31 * hash + Long.hashCode(this.maxFunctionLocals);
        return 31 * hash + this.maxNameSectionBytes;
    }

    /**
     * Returns every configured bound in a stable compact form.
     *
     * @return text beginning with {@code DecodeLimits[}
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodeLimits[moduleBytes=" + this.maxModuleBytes
                + ", controlDepth=" + this.maxControlDepth
                + ", functionLocals=" + this.maxFunctionLocals
                + ", nameSectionBytes=" + this.maxNameSectionBytes + ']';
    }
}
