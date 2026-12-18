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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Carries the editable display location and bounded origin frames resolved for one source span.
 *
 * <p>The original span is retained unchanged. The optional display span identifies a root or included unit where a
 * renderer can show the location; it is null when the unit is unknown, a synthetic lineage has no cause, or the walk
 * reaches its 256-step bound before finding editable text. Offsets of an unrelocated malformed span are not clamped, so
 * a renderer can still report the invalid range.
 *
 * <p>Frames follow provenance traversal order, with each relocation segment ordered innermost first. Expansion and
 * synthetic frames for the original span precede the editable unit's include frames; an included frame in turn
 * precedes any expansion or synthetic frames needed to relocate its directive. At most 256 frames are retained.
 * Filtered frame lists are computed once, and every accessor is constant time.
 *
 * <h2>Thread safety</h2>
 * Instances and all returned lists are immutable and thread-safe. Equality is structural. Hashing walks at most 256
 * frames on each call; the bounded debug string never dumps frame contents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Provenance#resolve(Span, de.splatgames.aether.nodes.source.SourceMap)
 * @see OriginFrame
 */
@Debug.Renderer(text = "toString()")
public final class ResolvedSpan {

    /**
     * Span passed to provenance resolution, retained unchanged.
     */
    @NotNull
    private final Span original;

    /**
     * Editable display span, or {@code null} when no editable location was reached.
     */
    @Nullable
    private final Span display;

    /**
     * Complete innermost-first frame sequence.
     */
    @NotNull
    private final List<OriginFrame> frames;

    /**
     * Expansion-only frame view computed once.
     */
    @NotNull
    private final List<OriginFrame> expansionFrames;

    /**
     * Include-only frame view computed once.
     */
    @NotNull
    private final List<OriginFrame> includeFrames;

    /**
     * Whether the provenance step bound stopped the walk.
     */
    private final boolean truncated;

    /**
     * Copies resolution results and precomputes filtered frame lists.
     *
     * @param original the unchanged input span
     * @param display the editable display span, or {@code null}
     * @param frames the complete innermost-first frame sequence
     * @param truncated whether the 256-step bound stopped resolution
     * @throws NullPointerException if {@code original}, {@code frames} or a frame is {@code null}
     */
    ResolvedSpan(@NotNull final Span original, @Nullable final Span display,
                 @NotNull final List<OriginFrame> frames, final boolean truncated) {
        this.original = Objects.requireNonNull(original, "original");
        this.display = display;
        this.frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        this.expansionFrames = filter(this.frames, OriginKind.EXPANDED);
        this.includeFrames = filter(this.frames, OriginKind.INCLUDED);
        this.truncated = truncated;
    }

    /**
     * Returns the exact span passed to provenance resolution.
     *
     * @return the unchanged original span
     */
    @NotNull
    @Contract(pure = true)
    public Span original() {
        return this.original;
    }

    /**
     * Returns the location in editable source selected for display.
     *
     * @return a span in a live root or included unit, or {@code null} when no editable location was reached
     */
    @Nullable
    @Contract(pure = true)
    public Span display() {
        return this.display;
    }

    /**
     * Reports whether resolution selected a different source span.
     *
     * @return {@code true} when {@link #display()} is non-null and differs from {@link #original()}
     */
    @Contract(pure = true)
    public boolean relocated() {
        return this.display != null && !this.display.equals(this.original);
    }

    /**
     * Returns every origin frame in provenance traversal order.
     *
     * <p>Each relocation segment is innermost first. An included frame precedes any expansion or synthetic frames
     * needed to relocate that include directive.
     *
     * @return an unmodifiable list in traversal order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<OriginFrame> frames() {
        return this.frames;
    }

    /**
     * Returns frames whose kind is exactly {@link OriginKind#EXPANDED}.
     *
     * @return an unmodifiable filtered list in original frame order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<OriginFrame> expansionFrames() {
        return this.expansionFrames;
    }

    /**
     * Returns frames whose kind is exactly {@link OriginKind#INCLUDED}.
     *
     * @return an unmodifiable filtered list in original frame order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<OriginFrame> includeFrames() {
        return this.includeFrames;
    }

    /**
     * Reports whether the iterative walk stopped at its 256-step bound.
     *
     * <p>A display location found before include-chain traversal remains available when a later include step reaches
     * the bound.
     *
     * @return {@code true} when the depth guard stopped resolution
     */
    @Contract(pure = true)
    public boolean truncated() {
        return this.truncated;
    }

    /**
     * Compares original location, display location, frame order and truncation structurally.
     *
     * @param other the candidate value
     * @return {@code true} when every retained part is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ResolvedSpan resolved
                && this.original.equals(resolved.original)
                && Objects.equals(this.display, resolved.display)
                && this.frames.equals(resolved.frames)
                && this.truncated == resolved.truncated);
    }

    /**
     * Hashes original location, display location, at most 256 frames and truncation.
     *
     * @return a structural hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.original, this.display, this.frames, this.truncated);
    }

    /**
     * Returns a bounded location-and-count summary without frame contents.
     *
     * @return text such as {@code #4:2..3 -> #0:8..9 (2 frames)}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final String destination = this.display == null ? "none" : this.display.toString();
        final String suffix = this.truncated ? ", truncated" : "";
        return this.original + " -> " + destination + " (" + this.frames.size() + " frames" + suffix + ")";
    }

    /**
     * Selects one exact origin kind while reusing the complete list when possible.
     *
     * @param frames the immutable complete frame sequence
     * @param kind the exact kind to retain
     * @return the original list, an immutable filtered copy or the shared empty list
     */
    @NotNull
    private static List<OriginFrame> filter(@NotNull final List<OriginFrame> frames,
                                            @NotNull final OriginKind kind) {
        if (frames.isEmpty()) {
            return List.of();
        }
        final List<OriginFrame> selected = new ArrayList<>();
        for (final OriginFrame frame : frames) {
            if (frame.kind() == kind) {
                selected.add(frame);
            }
        }
        if (selected.isEmpty()) {
            return List.of();
        }
        if (selected.size() == frames.size()) {
            return frames;
        }
        return List.copyOf(selected);
    }
}
