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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.decode.internal.BoundedText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one decoded custom section with its exact payload and stable standard-section slot.
 *
 * <p>The payload begins after the encoded custom-section name. {@link #placement()} identifies the last standard
 * section
 * preceding it, or the module boundary slots before all and after all standard sections. Payload arrays are copied on
 * construction and access. Equality is by object identity. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodedCustomSection {

    /**
     * Module-absolute section-id byte offset.
     */
    private final int offset;

    /**
     * Exact decoded custom-section name.
     */
    @NotNull
    private final String name;

    /**
     * Module-absolute first payload byte after the name.
     */
    private final int payloadOffset;

    /**
     * Exact custom payload bytes after the name.
     */
    private final byte @NotNull [] payload;

    /**
     * Canonical standard-section slot.
     */
    @NotNull
    private final CustomPlacement placement;

    /**
     * Creates one decoder-owned immutable custom section.
     *
     * @param offset the non-negative section-id byte offset
     * @param name the exact strict-UTF-8 name
     * @param payloadOffset the non-negative first payload byte offset
     * @param payload the exact payload after the name, copied before return
     * @param placement the stable standard-section slot
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if an offset is negative
     */
    @ApiStatus.Internal
    public DecodedCustomSection(final int offset, @NotNull final String name, final int payloadOffset,
                         @NotNull final byte @NotNull [] payload, @NotNull final CustomPlacement placement) {
        if (offset < 0 || payloadOffset < 0) {
            throw new IllegalArgumentException("custom-section offsets must be non-negative");
        }
        this.offset = offset;
        this.name = Objects.requireNonNull(name, "name");
        this.payloadOffset = payloadOffset;
        this.payload = Objects.requireNonNull(payload, "payload").clone();
        this.placement = Objects.requireNonNull(placement, "placement");
    }

    /**
     * Returns the module-absolute section-id byte offset.
     *
     * @return the module-absolute section-id byte offset
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the exact decoded custom-section name.
     *
     * @return the exact decoded custom-section name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the module-absolute first payload byte after the encoded name.
     *
     * @return the module-absolute first payload byte after the encoded name
     */
    @Contract(pure = true)
    public int payloadOffset() {
        return this.payloadOffset;
    }

    /**
     * Returns the number of payload bytes after the encoded name.
     *
     * @return the number of payload bytes after the encoded name
     */
    @Contract(pure = true)
    public int payloadSize() {
        return this.payload.length;
    }

    /**
     * Returns a fresh copy of the exact payload bytes after the encoded name.
     *
     * @return a fresh copy of the exact payload bytes after the encoded name
     */
    @Contract(value = "-> new", pure = true)
    public byte @NotNull [] payload() {
        return this.payload.clone();
    }

    /**
     * Returns the stable module-order slot relative to standard sections.
     *
     * @return the stable module-order slot relative to standard sections
     */
    @NotNull
    @Contract(pure = true)
    public CustomPlacement placement() {
        return this.placement;
    }

    /**
     * Returns the retained payload to the package-private encoder without copying.
     *
     * @return the immutable internally owned payload array
     */
    @ApiStatus.Internal
    public byte @NotNull [] payloadBytes() {
        return this.payload;
    }

    /**
     * Returns a bounded name, payload-size and placement summary.
     *
     * @return a bounded name, payload-size and placement summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedCustomSection[name=" + BoundedText.of(this.name) + ", payload=" + this.payload.length
                + ", placement=" + this.placement + ']';
    }
}
