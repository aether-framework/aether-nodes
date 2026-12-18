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

package de.splatgames.aether.nodes.runtime.frame;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Arrays;
import java.util.Objects;

/**
 * Describes the stable slot numbering of one compiled guest function.
 *
 * <p>A layout is created by {@link SlotScope#function(String)} or
 * {@link SlotScope#nestedFunction(String)}. Declarations append independently numbered object and primitive slots;
 * block scopes never reuse them. Resolving a declaration from a nested function permanently marks the declaring slot as
 * captured. Slot names and capture marks remain available for tooling after compilation.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A layout is confined to the compiling thread while its function scope is open. Closing that scope seals the layout.
 * A sealed layout is immutable and thread-safe and may be used to construct any number of {@link Frame} instances. The
 * seal is published through a volatile write after every slot name and capture mark has been written.
 *
 * <p>Layouts use identity equality. Their string representation includes only the function name, counts and seal state,
 * never the complete declaration list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SlotScope
 * @see Frame
 */
public final class FrameLayout {

    /**
     * Initial capacity of each independently grown slot space.
     */
    private static final int INITIAL_CAPACITY = 8;

    /**
     * Guest-visible function name used for diagnostics and bounded rendering.
     */
    @NotNull
    private final String functionName;

    /**
     * Declared object-slot names in allocation order.
     */
    @NotNull
    private String[] objectNames;

    /**
     * Declared primitive-slot names in allocation order.
     */
    @NotNull
    private String[] primitiveNames;

    /**
     * Capture marks corresponding to {@link #objectNames}.
     */
    @NotNull
    private boolean[] objectCaptured;

    /**
     * Capture marks corresponding to {@link #primitiveNames}.
     */
    @NotNull
    private boolean[] primitiveCaptured;

    /**
     * Number of initialized entries in {@link #objectNames}.
     */
    private int objectSlots;

    /**
     * Number of initialized entries in {@link #primitiveNames}.
     */
    private int primitiveSlots;

    /**
     * Publishes every preceding layout mutation when set.
     */
    private volatile boolean sealed;

    /**
     * Creates an empty mutable layout owned by one function scope.
     *
     * @param functionName the guest-visible function name
     * @throws NullPointerException if {@code functionName} is {@code null}
     */
    FrameLayout(@NotNull final String functionName) {
        this.functionName = Objects.requireNonNull(functionName, "functionName");
        this.objectNames = new String[INITIAL_CAPACITY];
        this.primitiveNames = new String[INITIAL_CAPACITY];
        this.objectCaptured = new boolean[INITIAL_CAPACITY];
        this.primitiveCaptured = new boolean[INITIAL_CAPACITY];
    }

    /**
     * Returns the guest-visible function name selected when the function scope was created.
     *
     * @return the non-null function name, including an empty name
     */
    @NotNull
    public String functionName() {
        this.observeSeal();
        return this.functionName;
    }

    /**
     * Returns the number of allocated object slots.
     *
     * @return a count from zero through {@link SlotScope#MAX_SLOTS}
     */
    @Range(from = 0, to = SlotScope.MAX_SLOTS)
    public int objectSlots() {
        this.observeSeal();
        return this.objectSlots;
    }

    /**
     * Returns the number of allocated primitive slots.
     *
     * @return a count from zero through {@link SlotScope#MAX_SLOTS}
     */
    @Range(from = 0, to = SlotScope.MAX_SLOTS)
    public int primitiveSlots() {
        this.observeSeal();
        return this.primitiveSlots;
    }

    /**
     * Returns the number of slots allocated in one storage space.
     *
     * @param kind the storage space to inspect
     * @return a count from zero through {@link SlotScope#MAX_SLOTS}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Range(from = 0, to = SlotScope.MAX_SLOTS)
    public int slots(@NotNull final SlotKind kind) {
        this.observeSeal();
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case OBJECT -> this.objectSlots;
            case PRIMITIVE -> this.primitiveSlots;
        };
    }

    /**
     * Returns the declared name assigned to a slot.
     *
     * @param kind the slot's storage space
     * @param slot the zero-based slot number
     * @return the declaration name retained for the slot
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IndexOutOfBoundsException if {@code slot} is outside the allocated range for {@code kind}
     */
    @NotNull
    public String slotName(@NotNull final SlotKind kind, final int slot) {
        this.observeSeal();
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case OBJECT -> this.objectNames[Objects.checkIndex(slot, this.objectSlots)];
            case PRIMITIVE -> this.primitiveNames[Objects.checkIndex(slot, this.primitiveSlots)];
        };
    }

    /**
     * Reports whether resolving from a nested function captured a slot.
     *
     * @param kind the slot's storage space
     * @param slot the zero-based slot number
     * @return {@code true} once any nested function resolved the declaration
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IndexOutOfBoundsException if {@code slot} is outside the allocated range for {@code kind}
     */
    public boolean isCaptured(@NotNull final SlotKind kind, final int slot) {
        this.observeSeal();
        Objects.requireNonNull(kind, "kind");
        return switch (kind) {
            case OBJECT -> this.objectCaptured[Objects.checkIndex(slot, this.objectSlots)];
            case PRIMITIVE -> this.primitiveCaptured[Objects.checkIndex(slot, this.primitiveSlots)];
        };
    }

    /**
     * Reports whether the owning function scope has closed and published the complete layout.
     *
     * @return {@code true} after the layout has been sealed
     */
    public boolean isSealed() {
        return this.sealed;
    }

    /**
     * Appends a declaration to one storage space.
     *
     * @param kind the destination storage space
     * @param name the declaration name
     * @return the zero-based allocated slot number
     * @throws NullPointerException if {@code kind} or {@code name} is {@code null}
     * @throws IllegalStateException if the layout is sealed or the storage space is full
     */
    int add(@NotNull final SlotKind kind, @NotNull final String name) {
        this.requireMutable();
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
        return switch (kind) {
            case OBJECT -> this.addObject(name);
            case PRIMITIVE -> this.addPrimitive(name);
        };
    }

    /**
     * Marks an allocated slot as captured by a nested function.
     *
     * @param kind the slot's storage space
     * @param slot the allocated slot number
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IndexOutOfBoundsException if {@code slot} is outside the allocated range for {@code kind}
     * @throws IllegalStateException if the layout is sealed
     */
    void markCaptured(@NotNull final SlotKind kind, final int slot) {
        this.requireMutable();
        Objects.requireNonNull(kind, "kind");
        switch (kind) {
            case OBJECT -> this.objectCaptured[Objects.checkIndex(slot, this.objectSlots)] = true;
            case PRIMITIVE -> this.primitiveCaptured[Objects.checkIndex(slot, this.primitiveSlots)] = true;
        }
    }

    /**
     * Publishes the completed layout after its function scope has closed.
     *
     * @throws IllegalStateException if the layout is already sealed
     */
    void seal() {
        this.requireMutable();
        this.sealed = true;
    }

    /**
     * Returns a bounded description without declaration names or values.
     *
     * @return the function name, slot counts and seal state
     */
    @NotNull
    @Override
    public String toString() {
        final boolean sealedNow = this.sealed;
        return "FrameLayout[" + this.functionName + ", objectSlots=" + this.objectSlots + ", primitiveSlots="
                + this.primitiveSlots + ", " + (sealedNow ? "sealed" : "open") + "]";
    }

    /**
     * Performs the volatile read that safely observes a sealed layout before any other accessor data.
     */
    private void observeSeal() {
        if (this.sealed) {
            return;
        }
    }

    /**
     * Rejects mutations after the final volatile publication write.
     *
     * @throws IllegalStateException if the layout is sealed
     */
    private void requireMutable() {
        if (this.sealed) {
            throw new IllegalStateException("layout of " + this.functionName + " is sealed");
        }
    }

    /**
     * Appends one object-slot name after the caller has validated mutability.
     *
     * @param name the declaration name
     * @return the allocated slot number
     * @throws IllegalStateException if all object slots are allocated
     */
    private int addObject(@NotNull final String name) {
        if (this.objectSlots == SlotScope.MAX_SLOTS) {
            throw new IllegalStateException(
                    "function " + this.functionName + " exceeds " + SlotScope.MAX_SLOTS + " OBJECT slots");
        }
        if (this.objectSlots == this.objectNames.length) {
            final int capacity = Math.min(SlotScope.MAX_SLOTS, this.objectNames.length * 2);
            this.objectNames = Arrays.copyOf(this.objectNames, capacity);
            this.objectCaptured = Arrays.copyOf(this.objectCaptured, capacity);
        }
        final int slot = this.objectSlots++;
        this.objectNames[slot] = name;
        return slot;
    }

    /**
     * Appends one primitive-slot name after the caller has validated mutability.
     *
     * @param name the declaration name
     * @return the allocated slot number
     * @throws IllegalStateException if all primitive slots are allocated
     */
    private int addPrimitive(@NotNull final String name) {
        if (this.primitiveSlots == SlotScope.MAX_SLOTS) {
            throw new IllegalStateException(
                    "function " + this.functionName + " exceeds " + SlotScope.MAX_SLOTS + " PRIMITIVE slots");
        }
        if (this.primitiveSlots == this.primitiveNames.length) {
            final int capacity = Math.min(SlotScope.MAX_SLOTS, this.primitiveNames.length * 2);
            this.primitiveNames = Arrays.copyOf(this.primitiveNames, capacity);
            this.primitiveCaptured = Arrays.copyOf(this.primitiveCaptured, capacity);
        }
        final int slot = this.primitiveSlots++;
        this.primitiveNames[slot] = name;
        return slot;
    }
}
