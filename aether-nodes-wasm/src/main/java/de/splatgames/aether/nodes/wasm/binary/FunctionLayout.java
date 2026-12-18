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

package de.splatgames.aether.nodes.wasm.binary;

import de.splatgames.aether.nodes.wasm.internal.DebugNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one defined function body's position and source marks in a finished module.
 *
 * <p>The function index includes imported functions. {@code bodyStart} is the module offset of the first byte after the
 * body-size LEB, at the start of the locals vector. {@code bodyEnd} is one past the final {@code end} byte. Marks are
 * ordered by their body-relative offsets; equal offsets preserve their original order. Values are immutable and
 * thread-safe.
 *
 * @param functionIndex the function index including imports
 * @param debugName the arbitrary unescaped function debug name
 * @param bodyStart the module offset at the start of the locals vector
 * @param bodyEnd the module offset one past the final body byte
 * @param marks the source marks in non-decreasing body-offset order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OffsetMark
 */
public record FunctionLayout(@Range(from = 0, to = Integer.MAX_VALUE) int functionIndex,
        @NotNull String debugName,
        long bodyStart,
        long bodyEnd,
        @NotNull @Unmodifiable List<OffsetMark> marks) {

    /**
     * Validates offsets and snapshots the ordered marks by iteration.
     *
     * @throws NullPointerException if {@code debugName}, {@code marks} or a mark is {@code null}
     * @throws IllegalArgumentException if an index or offset is invalid or marks are not ordered within the body
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FunctionLayout {
        if (functionIndex < 0) {
            throw new IllegalArgumentException("function index must not be negative: " + functionIndex);
        }
        Objects.requireNonNull(debugName, "debugName");
        if (bodyStart < 0) {
            throw new IllegalArgumentException("body start must not be negative: " + bodyStart);
        }
        if (bodyEnd < bodyStart) {
            throw new IllegalArgumentException("body end " + bodyEnd + " is before body start " + bodyStart);
        }
        final List<OffsetMark> copy = List.copyOf(marks);
        final long bodySize = bodyEnd - bodyStart;
        int previous = -1;
        for (final OffsetMark mark : copy) {
            if (mark.bodyOffset() >= bodySize) {
                throw new IllegalArgumentException(
                        "mark at body offset " + mark.bodyOffset()
                                + " lies outside the body of " + bodySize + " bytes");
            }
            if (mark.bodyOffset() < previous) {
                throw new IllegalArgumentException(
                        "marks must be ordered by body offset: " + mark.bodyOffset() + " after " + previous);
            }
            previous = mark.bodyOffset();
        }
        marks = copy;
    }

    /**
     * Converts a body-relative mark to an absolute module offset.
     *
     * <p>The mark need not belong to {@link #marks()}.
     *
     * @param mark the body-relative mark to convert
     * @return {@code bodyStart + mark.bodyOffset()}
     * @throws NullPointerException if {@code mark} is {@code null}
     */
    @Contract(pure = true)
    public long moduleOffset(@NotNull final OffsetMark mark) {
        return this.bodyStart + Objects.requireNonNull(mark, "mark").bodyOffset();
    }

    /**
     * Converts a body-relative mark to an offset within the code-section payload.
     *
     * <p>The payload offset zero is the function-count LEB directly after the code section's size LEB.
     *
     * @param mark the body-relative mark to convert
     * @param codeSectionPayloadStart the module offset of the code-section payload
     * @return the mark offset relative to the code-section payload
     * @throws NullPointerException if {@code mark} is {@code null}
     * @throws IllegalArgumentException if {@code codeSectionPayloadStart} is negative or beyond {@code bodyStart}
     */
    @Contract(pure = true)
    public long codeSectionOffset(@NotNull final OffsetMark mark,
            @Range(from = 0, to = Integer.MAX_VALUE) final int codeSectionPayloadStart) {
        if (codeSectionPayloadStart < 0) {
            throw new IllegalArgumentException(
                    "code section payload start must not be negative: " + codeSectionPayloadStart);
        }
        if (codeSectionPayloadStart > this.bodyStart) {
            throw new IllegalArgumentException(
                    "code section payload start " + codeSectionPayloadStart + " is after body start " + this.bodyStart);
        }
        return moduleOffset(mark) - codeSectionPayloadStart;
    }

    /**
     * Returns a bounded function-layout description without listing source marks.
     *
     * @return the function index, rendered name, half-open body range and mark count
     */
    @NotNull
    @Override
    public String toString() {
        return "FunctionLayout[function " + this.functionIndex + " " + DebugNames.render(this.debugName)
                + ", body " + this.bodyStart + ".." + this.bodyEnd + ", marks=" + this.marks.size() + "]";
    }
}
