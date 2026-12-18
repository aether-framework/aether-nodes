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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Pairs one immutable logical line with its classification result.
 *
 * <p>Shape ranges use logical UTF-16 coordinates. {@link #text(TextRange)} slices the logical text, while
 * {@link #span(TextRange)} maps the same range through the line's offset map to a contiguous physical source span.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. The referenced logical line uses a benign race for its immutable text cache.
 *
 * @param line the classified logical line
 * @param shape the recognized shape whose ranges address {@code line}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineClassifier#classify(LogicalLine, LineProblemSink)
 */
public record ClassifiedLine(@NotNull LogicalLine line, @NotNull LineShape shape) {

    /**
     * Validates both required components.
     *
     * @throws NullPointerException if {@code line} or {@code shape} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ClassifiedLine {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(shape, "shape");
    }

    /**
     * Returns the logical text selected by one shape range.
     *
     * @param logicalRange the range in {@code [0, line.length()]}
     * @return the exact logical substring
     * @throws NullPointerException if {@code logicalRange} is {@code null}
     * @throws IndexOutOfBoundsException if the range lies outside the logical text
     */
    @Contract(pure = true)
    @NotNull
    public String text(@NotNull final TextRange logicalRange) {
        Objects.requireNonNull(logicalRange, "logicalRange");
        Objects.checkFromToIndex(logicalRange.start(), logicalRange.end(), this.line.length());
        return this.line.text().substring(logicalRange.start(), logicalRange.end());
    }

    /**
     * Maps one logical range through the line's offset map to physical source.
     *
     * <p>A range spanning an inserted joiner covers the removed physical text between its copied endpoints.
     *
     * @param logicalRange the range in {@code [0, line.length()]}
     * @return a valid contiguous span in the logical line's source unit
     * @throws NullPointerException if {@code logicalRange} is {@code null}
     * @throws IndexOutOfBoundsException if the range lies outside the logical text
     */
    @Contract(pure = true)
    @NotNull
    public Span span(@NotNull final TextRange logicalRange) {
        Objects.requireNonNull(logicalRange, "logicalRange");
        return this.line.toSourceSpan(logicalRange);
    }

    /**
     * Reports whether the shape is an entry.
     *
     * @return {@code true} for {@link LineShape.Entry}
     */
    @Contract(pure = true)
    public boolean isEntry() {
        return this.shape instanceof LineShape.Entry;
    }

    /**
     * Reports whether the shape is a section header.
     *
     * @return {@code true} for {@link LineShape.Section}
     */
    @Contract(pure = true)
    public boolean isSection() {
        return this.shape instanceof LineShape.Section;
    }
}
