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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds classified lines completed by a cancellable eager read and whether input ended normally.
 *
 * <p>A result is an operation outcome, not a structural value, and therefore retains identity equality. Its line list
 * is copied and unmodifiable. When {@link #isComplete()} is {@code false}, the list contains exactly the logical lines
 * fully read and classified before cancellation was observed; diagnostics already emitted remain in the caller's
 * collector.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The diagnostics collector used by the read is not retained.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineFormat#readAll(de.splatgames.aether.nodes.source.SourceUnit,
 *         de.splatgames.aether.nodes.diagnostic.report.Diagnostics,
 *         de.splatgames.aether.nodes.control.Cancellation)
 */
public final class LineReadResult {

    /**
     * Completed classified lines in input order.
     */
    @NotNull
    private final List<ClassifiedLine> lines;

    /**
     * Whether the reader reached ordinary end of input.
     */
    private final boolean complete;

    /**
     * Creates one outcome from a defensive list snapshot.
     *
     * @param lines the completed classified lines
     * @param complete whether input ended normally
     * @throws NullPointerException if {@code lines} or one of its elements is {@code null}
     */
    private LineReadResult(@NotNull final List<ClassifiedLine> lines, final boolean complete) {
        this.lines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        this.complete = complete;
    }

    /**
     * Creates one result for the line-format facade.
     *
     * @param lines the completed classified lines
     * @param complete whether input ended normally
     * @return a new immutable operation result
     * @throws NullPointerException if {@code lines} or one of its elements is {@code null}
     */
    @Contract("_, _ -> new")
    @NotNull
    static LineReadResult of(@NotNull final List<ClassifiedLine> lines, final boolean complete) {
        return new LineReadResult(lines, complete);
    }

    /**
     * Returns completed classified lines in input order.
     *
     * @return the unmodifiable defensive snapshot, possibly empty
     */
    @Contract(pure = true)
    @NotNull
    public @Unmodifiable List<ClassifiedLine> lines() {
        return this.lines;
    }

    /**
     * Reports whether the reader reached ordinary end of input.
     *
     * @return {@code true} after complete input, or {@code false} when cancellation stopped reading
     */
    @Contract(pure = true)
    public boolean isComplete() {
        return this.complete;
    }

    /**
     * Returns a bounded operation summary without rendering line content.
     *
     * @return the completed-line count and completion flag
     */
    @NotNull
    @Override
    public String toString() {
        return "LineReadResult[lines=" + this.lines.size() + ", complete=" + this.complete + ']';
    }
}
