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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Stores a bounded innermost-first snapshot of guest call frames.
 *
 * <p>At most 1,024 frames are retained. Longer traces keep the 512 innermost and 512 outermost frames and record how
 * many middle frames were elided. Frame order is stable. Instances are immutable and thread-safe.
 *
 * <p>Conversion to diagnostic frames allocates a new unmodifiable list and preserves both order and locations. String
 * formatting shows at most sixteen entries and therefore remains bounded independently of guest depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#captureStackTrace()
 */
public final class GuestStackTrace {

    /**
     * Largest number of retained guest frames.
     */
    public static final int MAX_FRAMES = 1_024;

    /**
     * Largest number of frame entries rendered by {@link #toString()}.
     */
    private static final int MAX_STRING_FRAMES = 16;

    /**
     * Reusable frame-description template; the renderer adds its own {@code in} prefix.
     */
    @NotNull
    private static final MessageTemplate FUNCTION = MessageTemplate.of("{function}");

    /**
     * Shared empty immutable trace.
     */
    @NotNull
    private static final GuestStackTrace EMPTY = new GuestStackTrace(List.of(), 0);

    /**
     * Retained frames in innermost-first order.
     */
    @NotNull
    private final List<GuestFrame> frames;

    /**
     * Number of middle frames excluded from {@link #frames}.
     */
    private final int elidedFrames;

    /**
     * Stores an already validated immutable frame snapshot.
     *
     * @param frames retained frames in innermost-first order
     * @param elidedFrames number of omitted middle frames
     */
    private GuestStackTrace(@NotNull final List<GuestFrame> frames, final int elidedFrames) {
        this.frames = frames;
        this.elidedFrames = elidedFrames;
    }

    /**
     * Returns the shared trace with no frames or elision.
     *
     * @return the shared empty value
     */
    @NotNull
    @Contract(pure = true)
    public static GuestStackTrace empty() {
        return EMPTY;
    }

    /**
     * Creates a trace from retained frames and an elided middle-frame count.
     *
     * @param frames at most 1,024 innermost-first frames
     * @param elidedFrames the non-negative number omitted between the retained halves
     * @return a new immutable trace, except that an entirely empty trace uses the shared value
     * @throws NullPointerException if {@code frames} or an element is {@code null}
     * @throws IllegalArgumentException if more than 1,024 frames are supplied, the elided count is negative, or a
     *         positive elided count does not accompany exactly 1,024 retained frames
     */
    @NotNull
    static GuestStackTrace of(@NotNull final List<GuestFrame> frames, final int elidedFrames) {
        Objects.requireNonNull(frames, "frames");
        if (frames.size() > MAX_FRAMES) {
            throw new IllegalArgumentException("frames must contain at most 1024 entries: " + frames.size());
        }
        if (elidedFrames < 0) {
            throw new IllegalArgumentException("elidedFrames must not be negative: " + elidedFrames);
        }
        if (elidedFrames > 0 && frames.size() != MAX_FRAMES) {
            throw new IllegalArgumentException("an elided trace must retain exactly 1024 frames: " + frames.size());
        }
        final List<GuestFrame> copy = List.copyOf(frames);
        if (copy.isEmpty() && elidedFrames == 0) {
            return EMPTY;
        }
        return new GuestStackTrace(copy, elidedFrames);
    }

    /**
     * Returns retained frames in innermost-first order.
     *
     * <p>For an elided trace the first 512 entries are innermost and the final 512 entries are outermost.
     *
     * @return the unmodifiable retained-frame snapshot
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<GuestFrame> frames() {
        return this.frames;
    }

    /**
     * Returns the number of omitted middle frames.
     *
     * @return zero for a complete trace, otherwise the positive omitted count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int elidedFrames() {
        return this.elidedFrames;
    }

    /**
     * Converts every retained frame to a diagnostic trace frame.
     *
     * <p>The returned descriptions bind function names as code. No synthetic marker represents elision; an evaluation
     * abort adds a separate explanatory note when necessary.
     *
     * @return a new unmodifiable list in the same innermost-first order
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<TraceFrame> toTraceFrames() {
        final List<TraceFrame> result = new ArrayList<>(this.frames.size());
        for (int index = 0; index < this.frames.size(); index++) {
            final GuestFrame frame = this.frames.get(index);
            result.add(new TraceFrame(
                    FUNCTION.bind(Arg.code("function", frame.functionName())), frame.location()));
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Compares retained frames and the omitted count structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both trace snapshots describe the same frames and elision
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final GuestStackTrace trace
                && this.elidedFrames == trace.elidedFrames
                && this.frames.equals(trace.frames));
    }

    /**
     * Returns the structural frame and elision hash.
     *
     * @return the deterministic trace hash
     */
    @Override
    public int hashCode() {
        return 31 * this.frames.hashCode() + this.elidedFrames;
    }

    /**
     * Returns a bounded innermost-first frame summary.
     *
     * @return a representation containing at most sixteen frame entries
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("GuestStackTrace[");
        final int shown = Math.min(MAX_STRING_FRAMES, this.frames.size());
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            final GuestFrame frame = this.frames.get(index);
            result.append(frame.functionName());
            if (frame.location() != null) {
                result.append(" at ").append(frame.location());
            }
        }
        final long remaining = (long) this.frames.size() - shown + this.elidedFrames;
        if (remaining > 0L) {
            if (shown > 0) {
                result.append(", ");
            }
            result.append("... ").append(remaining).append(" more");
        }
        return result.append(']').toString();
    }

}
