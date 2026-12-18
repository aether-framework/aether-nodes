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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents a persistent non-empty stack of lexer-mode record frames.
 *
 * <p>Push operations allocate one cell and share the complete parent chain. Equality, frame materialization and display
 * are iterative, so deeply nested modes do not consume the Java call stack. The hash is computed when a cell is created
 * and cached; consequently the frame record's hash function runs during {@link #of(LexMode)}, {@link #push(LexMode)} or
 * {@link #replaceTop(LexMode)}, not on later stack lookups.
 *
 * <h2>Thread safety</h2>
 * Stacks are immutable and thread-safe when their record frames honor the {@link LexMode} contract. Stack depth is not
 * capped here; the lexer driver that accepts input owns the configured mode-depth limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModeTable
 */
public final class ModeStack {

    /**
     * Maximum number of bottom frames included in the summary.
     */
    private static final int DISPLAY_FRAMES = 16;

    /**
     * Maximum UTF-16 length of the summary.
     */
    private static final int DISPLAY_LIMIT = 512;

    /**
     * Frame at the top of this cell.
     */
    @NotNull
    private final LexMode mode;

    /**
     * Shared stack below the frame, or {@code null} for the base cell.
     */
    @Nullable
    private final ModeStack parent;

    /**
     * Number of frames from the base through this cell.
     */
    private final int depth;

    /**
     * Structural hash cached at construction.
     */
    private final int hash;

    /**
     * Creates one persistent stack cell after the mode has been validated.
     *
     * @param mode the record frame at the top
     * @param parent the shared parent, or {@code null} for the base
     */
    private ModeStack(@NotNull final LexMode mode, @Nullable final ModeStack parent) {
        this.mode = mode;
        this.parent = parent;
        this.depth = parent == null ? 1 : parent.depth + 1;
        this.hash = parent == null ? mode.hashCode() : 31 * parent.hash + mode.hashCode();
    }

    /**
     * Creates a stack containing one base frame.
     *
     * @param base the base record frame
     * @return a new base stack
     * @throws NullPointerException if {@code base} is {@code null}
     * @throws IllegalArgumentException if the implementation class of {@code base} is not a record
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static ModeStack of(@NotNull final LexMode base) {
        Objects.requireNonNull(base, "base");
        requireRecord(base);
        return new ModeStack(base, null);
    }

    /**
     * Returns the active top frame.
     *
     * @return the frame held by this cell
     */
    @NotNull
    @Contract(pure = true)
    public LexMode top() {
        return this.mode;
    }

    /**
     * Returns the number of frames including the base.
     *
     * @return a positive stack depth
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Reports whether the stack contains only its base frame.
     *
     * @return {@code true} exactly when {@link #depth()} is one
     */
    @Contract(pure = true)
    public boolean isBase() {
        return this.depth == 1;
    }

    /**
     * Adds one active record frame while sharing the current stack as its parent.
     *
     * @param mode the record frame to add
     * @return a new stack whose parent is this stack
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalArgumentException if the implementation class of {@code mode} is not a record
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ModeStack push(@NotNull final LexMode mode) {
        requireRecord(mode);
        return new ModeStack(mode, this);
    }

    /**
     * Removes the top frame from a non-base stack.
     *
     * @return the shared parent stack
     * @throws IllegalStateException if this stack contains only its base frame
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public ModeStack pop() {
        if (this.parent == null) {
            throw new IllegalStateException("cannot pop the base mode");
        }
        return this.parent;
    }

    /**
     * Replaces the active frame while retaining the parent chain.
     *
     * <p>Replacing the sole base frame is legal and produces another base stack.
     *
     * @param mode the replacement record frame
     * @return a new stack at the same depth
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalArgumentException if the implementation class of {@code mode} is not a record
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public ModeStack replaceTop(@NotNull final LexMode mode) {
        requireRecord(mode);
        return new ModeStack(mode, this.parent);
    }

    /**
     * Materializes the frames in bottom-to-top order.
     *
     * @return a new unmodifiable list whose first element is the base frame
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<LexMode> frames() {
        final LexMode[] values = new LexMode[this.depth];
        ModeStack cursor = this;
        while (cursor != null) {
            values[cursor.depth - 1] = cursor.mode;
            cursor = cursor.parent;
        }
        return List.of(values);
    }

    /**
     * Compares frame values from top to base without recursion.
     *
     * @param other the candidate value
     * @return {@code true} for equal depths and equal frames in every position
     */
    @Override
    @Contract(pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final ModeStack stack)
                || this.depth != stack.depth || this.hash != stack.hash) {
            return false;
        }
        ModeStack left = this;
        ModeStack right = stack;
        while (left != null) {
            if (!left.mode.equals(Objects.requireNonNull(right).mode)) {
                return false;
            }
            left = left.parent;
            right = right.parent;
        }
        return true;
    }

    /**
     * Returns the structural hash computed when the top cell was created.
     *
     * @return the bottom-to-top list-style frame hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a bounded bottom-to-top summary.
     *
     * <p>At most sixteen frames are rendered. Deeper stacks append an omitted-count marker, and the complete summary is
     * capped at 512 UTF-16 code units without splitting a surrogate pair.
     *
     * @return a bounded list-style frame summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final LexMode[] shown = new LexMode[Math.min(this.depth, DISPLAY_FRAMES)];
        ModeStack cursor = this;
        while (cursor != null) {
            if (cursor.depth <= shown.length) {
                shown[cursor.depth - 1] = cursor.mode;
            }
            cursor = cursor.parent;
        }
        final List<String> parts = new ArrayList<>(shown.length + 1);
        for (final LexMode frame : shown) {
            parts.add(String.valueOf(frame));
        }
        if (this.depth > DISPLAY_FRAMES) {
            parts.add("... (+" + (this.depth - DISPLAY_FRAMES) + " more)");
        }
        return cap("[" + String.join(", ", parts) + "]");
    }

    /**
     * Rejects a null or non-record mode at the operation that introduces it.
     *
     * @param mode the mode to validate
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalArgumentException if its implementation class is not a record
     */
    private static void requireRecord(@NotNull final LexMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (!mode.getClass().isRecord()) {
            throw new IllegalArgumentException("lex mode must be a record: " + mode.getClass().getName());
        }
    }

    /**
     * Caps a summary without leaving half of a surrogate pair.
     *
     * @param value the complete summary
     * @return the original or a capped summary ending in three dots
     */
    @NotNull
    private static String cap(@NotNull final String value) {
        if (value.length() <= DISPLAY_LIMIT) {
            return value;
        }
        int end = DISPLAY_LIMIT - 3;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
