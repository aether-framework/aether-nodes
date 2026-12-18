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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Stores one guest-function activation in separate reference and 64-bit primitive slot spaces.
 *
 * <p>A frame is created only from a sealed {@link FrameLayout}. Object slots start as {@code null}; primitive slots
 * and the return-long register start as zero. Double access preserves raw NaN payloads and signed zero. The
 * completion-label register starts at {@link #NO_LABEL}, while the return-value register starts as {@code null}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=frameActivation :
 * final SlotScope scope = SlotScope.function("f");
 * scope.declare("number", null, SlotKind.PRIMITIVE);
 * scope.declare("value", null, SlotKind.OBJECT);
 * scope.close();
 * final Frame frame = new Frame(scope.layout(), null);
 * frame.setLong(0, 7L);
 * return frame.getLong(0) + " " + frame.get(0) + " " + frame.completionLabel();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Parent chain</h2>
 * A nested closure links its frame to the immediately enclosing function frame. {@link #parent(int)} follows this
 * display chain iteratively, using the depth produced by {@link VariableRef.Captured}. The constructor deliberately
 * does not validate a parent against the layout: a flat-closure language may pass {@code null} and use another capture
 * model.
 *
 * <h2>Contract</h2>
 * Slot accessors are a compiled-code hot path. They perform only the JVM array bounds check, so an invalid index
 * throws {@link ArrayIndexOutOfBoundsException}. A compiler validates slot numbers while building code. Register
 * setters perform no validation; completion labels are validated by the code factory that produces them.
 *
 * <h2>Thread safety</h2>
 * A frame is mutable and confined to one evaluation thread. Instances use identity equality. The bounded string form
 * contains only the function name and slot counts, never guest values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FrameLayout
 * @see VariableRef.Captured
 */
public final class Frame {

    /**
     * Selects the innermost loop when stored in the completion-label register.
     */
    public static final int NO_LABEL = -1;

    /**
     * Shared storage for layouts without object slots.
     */
    @NotNull
    private static final Object[] EMPTY_OBJECTS = new Object[0];

    /**
     * Shared storage for layouts without primitive slots.
     */
    @NotNull
    private static final long[] EMPTY_PRIMITIVES = new long[0];

    /**
     * Sealed layout that defines both slot-array lengths.
     */
    @NotNull
    private final FrameLayout layout;

    /**
     * Immediately enclosing function frame, or {@code null}.
     */
    @Nullable
    private final Frame parent;

    /**
     * Reference-slot storage.
     */
    @NotNull
    private final Object[] objects;

    /**
     * Primitive-slot storage.
     */
    @NotNull
    private final long[] primitives;

    /**
     * Object return register, including {@code null}.
     */
    @Nullable
    private Object returnValue;

    /**
     * Primitive return register.
     */
    private long returnLong;

    /**
     * Break or continue target label.
     */
    private int completionLabel = NO_LABEL;

    /**
     * Allocates an activation frame from a completed layout.
     *
     * @param layout the sealed function layout
     * @param parent the immediately enclosing function frame, or {@code null}
     * @throws NullPointerException if {@code layout} is {@code null}
     * @throws IllegalStateException if {@code layout} is not sealed
     */
    public Frame(@NotNull final FrameLayout layout, @Nullable final Frame parent) {
        this.layout = Objects.requireNonNull(layout, "layout");
        if (!layout.isSealed()) {
            throw new IllegalStateException("layout of " + layout.functionName() + " is not sealed");
        }
        this.parent = parent;
        final int objectSlots = layout.objectSlots();
        final int primitiveSlots = layout.primitiveSlots();
        this.objects = objectSlots == 0 ? EMPTY_OBJECTS : new Object[objectSlots];
        this.primitives = primitiveSlots == 0 ? EMPTY_PRIMITIVES : new long[primitiveSlots];
    }

    /**
     * Returns the immutable layout defining this frame's slot arrays.
     *
     * @return the sealed function layout
     */
    @NotNull
    public FrameLayout layout() {
        return this.layout;
    }

    /**
     * Returns the immediately enclosing function frame when one was supplied.
     *
     * @return the direct parent, or {@code null} for an unlinked frame
     */
    @Nullable
    public Frame parent() {
        return this.parent;
    }

    /**
     * Follows a positive number of enclosing function-frame links iteratively.
     *
     * @param depth the number of parent links to follow
     * @return the frame at exactly {@code depth} links
     * @throws IllegalArgumentException if {@code depth} is outside {@code 1..65535} or the parent chain is shorter than
     *         {@code depth}
     */
    @NotNull
    public Frame parent(@Range(from = 1, to = SlotScope.MAX_FUNCTION_DEPTH) final int depth) {
        if (depth < 1 || depth > SlotScope.MAX_FUNCTION_DEPTH) {
            throw new IllegalArgumentException("depth must be in 1..65535: " + depth);
        }
        Frame current = this;
        for (int followed = 0; followed < depth; followed++) {
            if (current.parent == null) {
                throw new IllegalArgumentException("frame of " + this.layout.functionName() + " has " + followed
                        + " enclosing frames, depth " + depth + " requested");
            }
            current = current.parent;
        }
        return current;
    }

    /**
     * Reads an object slot.
     *
     * @param slot the zero-based object-slot index
     * @return the stored reference, including {@code null}
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's object-slot range
     */
    @Nullable
    public Object get(final int slot) {
        return this.objects[slot];
    }

    /**
     * Writes an object slot.
     *
     * @param slot the zero-based object-slot index
     * @param value the reference to store, including {@code null}
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's object-slot range
     */
    public void set(final int slot, @Nullable final Object value) {
        this.objects[slot] = value;
    }

    /**
     * Reads a primitive slot as a {@code long}.
     *
     * @param slot the zero-based primitive-slot index
     * @return the stored 64-bit value
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's primitive-slot range
     */
    public long getLong(final int slot) {
        return this.primitives[slot];
    }

    /**
     * Writes a primitive slot as a {@code long}.
     *
     * @param slot the zero-based primitive-slot index
     * @param value the 64-bit value to store
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's primitive-slot range
     */
    public void setLong(final int slot, final long value) {
        this.primitives[slot] = value;
    }

    /**
     * Reads a primitive slot as a {@code double} from its raw bits.
     *
     * @param slot the zero-based primitive-slot index
     * @return the floating-point value represented by the stored raw bits
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's primitive-slot range
     */
    public double getDouble(final int slot) {
        return Double.longBitsToDouble(this.primitives[slot]);
    }

    /**
     * Writes a {@code double} to a primitive slot using its raw bits.
     *
     * <p>NaN payloads and the sign of zero are retained exactly.
     *
     * @param slot the zero-based primitive-slot index
     * @param value the floating-point value to store
     * @throws ArrayIndexOutOfBoundsException if {@code slot} is outside the layout's primitive-slot range
     */
    public void setDouble(final int slot, final double value) {
        this.primitives[slot] = Double.doubleToRawLongBits(value);
    }

    /**
     * Returns the object return register.
     *
     * @return the stored return reference, including {@code null}
     */
    @Nullable
    public Object returnValue() {
        return this.returnValue;
    }

    /**
     * Replaces the object return register.
     *
     * @param value the return reference, including {@code null}
     */
    public void returnValue(@Nullable final Object value) {
        this.returnValue = value;
    }

    /**
     * Returns the primitive return register.
     *
     * @return the stored 64-bit return value
     */
    public long returnLong() {
        return this.returnLong;
    }

    /**
     * Replaces the primitive return register.
     *
     * @param value the 64-bit return value
     */
    public void returnLong(final long value) {
        this.returnLong = value;
    }

    /**
     * Returns the break or continue target register.
     *
     * @return {@link #NO_LABEL} for the innermost loop or a non-negative language-defined label
     */
    public int completionLabel() {
        return this.completionLabel;
    }

    /**
     * Replaces the break or continue target register without validation.
     *
     * @param label the language-defined label value
     */
    public void completionLabel(final int label) {
        this.completionLabel = label;
    }

    /**
     * Returns a bounded description without guest values.
     *
     * @return the function name and both slot counts
     */
    @NotNull
    @Override
    public String toString() {
        return "Frame[" + this.layout.functionName() + ", objectSlots=" + this.objects.length + ", primitiveSlots="
                + this.primitives.length + "]";
    }
}
