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

import de.splatgames.aether.nodes.source.text.LineMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Repositions one physical-line flyweight over a line map without allocating during reading.
 *
 * <p>Indentation is scanned lazily because no-continuation reading never asks for it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReaderLine implements PhysicalLine {

    /**
     * Complete immutable source text returned to every strategy callback.
     */
    @NotNull
    private final String text;

    /**
     * Source line map that alone recognizes physical terminators.
     */
    @NotNull
    private final LineMap lineMap;

    /**
     * Number of non-virtual physical lines available to the reader.
     */
    private final int physicalCount;

    /**
     * Current zero-based physical line, or {@code -1} before first positioning.
     */
    private int number = -1;

    /**
     * Current inclusive physical-line start.
     */
    private int start;

    /**
     * Current exclusive line-content end.
     */
    private int contentEnd;

    /**
     * Current exclusive consumed end including its terminator.
     */
    private int end;

    /**
     * Lazily scanned indentation end, or {@code -1} until requested after positioning.
     */
    private int indentEnd = -1;

    /**
     * Creates an unpositioned flyweight.
     *
     * @param text the complete immutable text described by {@code lineMap}
     * @param lineMap the text's line map
     * @param physicalCount the number of non-virtual physical lines
     */
    private ReaderLine(@NotNull final String text,
            @NotNull final LineMap lineMap,
            final int physicalCount
    ) {
        this.text = text;
        this.lineMap = lineMap;
        this.physicalCount = physicalCount;
    }

    /**
     * Creates an unpositioned reader flyweight.
     *
     * @param text the complete source-unit text
     * @param lineMap the line map built from the same text
     * @param physicalCount the number of lines excluding an empty virtual final line
     * @return a new unpositioned flyweight
     * @throws NullPointerException if {@code text} or {@code lineMap} is {@code null}
     * @throws IllegalArgumentException if {@code physicalCount} is negative or exceeds the line-map count
     */
    @Contract(value = "_, _, _ -> new", pure = true)
    @NotNull
    static ReaderLine create(@NotNull final String text,
            @NotNull final LineMap lineMap,
            final int physicalCount
    ) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(lineMap, "lineMap");
        if (physicalCount < 0 || physicalCount > lineMap.lineCount()) {
            throw new IllegalArgumentException(
                    "physicalCount outside [0, " + lineMap.lineCount() + "]: " + physicalCount);
        }
        return new ReaderLine(text, lineMap, physicalCount);
    }

    /**
     * Repositions the flyweight and invalidates its cached indentation boundary.
     *
     * @param lineNumber a non-virtual physical line index
     * @throws IndexOutOfBoundsException if {@code lineNumber} is outside {@code [0, physicalCount)}
     */
    void moveTo(final int lineNumber) {
        if (lineNumber < 0 || lineNumber >= this.physicalCount) {
            throw new IndexOutOfBoundsException(
                    "physical line " + lineNumber + " outside [0, " + this.physicalCount + ')');
        }
        this.number = lineNumber;
        this.start = this.lineMap.lineStart(lineNumber);
        this.contentEnd = this.lineMap.lineContentEnd(lineNumber);
        this.end = this.lineMap.lineEnd(lineNumber);
        this.indentEnd = -1;
    }

    /**
     * Returns the retained complete source text.
     *
     * @return the same string instance on every call
     */
    @Contract(pure = true)
    @NotNull
    @Override
    public String text() {
        return this.text;
    }

    /**
     * Returns the current zero-based physical line number.
     *
     * @return the index supplied to the most recent {@link #moveTo(int)}
     */
    @Contract(pure = true)
    @Override
    public int number() {
        return this.number;
    }

    /**
     * Returns the current inclusive line start.
     *
     * @return a UTF-16 source offset
     */
    @Contract(pure = true)
    @Override
    public int start() {
        return this.start;
    }

    /**
     * Scans and returns the current indentation end.
     *
     * @return the first offset that is neither space nor tab, or the content end
     */
    @Override
    public int indentEnd() {
        if (this.indentEnd >= 0) {
            return this.indentEnd;
        }
        int offset = this.start;
        while (offset < this.contentEnd) {
            final char current = this.text.charAt(offset);
            if (current != ' ' && current != '\t') {
                break;
            }
            offset++;
        }
        this.indentEnd = offset;
        return offset;
    }

    /**
     * Returns the number of leading spaces and tabs.
     *
     * @return {@link #indentEnd()} minus {@link #start()}
     */
    @Override
    public int indentWidth() {
        return this.indentEnd() - this.start;
    }

    /**
     * Returns the current content boundary before its terminator.
     *
     * @return the exclusive content end
     */
    @Contract(pure = true)
    @Override
    public int contentEnd() {
        return this.contentEnd;
    }

    /**
     * Returns the current consumed boundary including its terminator.
     *
     * @return the next line start or source length
     */
    @Contract(pure = true)
    @Override
    public int end() {
        return this.end;
    }

    /**
     * Reports whether the current content contains only spaces and tabs.
     *
     * @return {@code true} when indentation reaches the content end
     */
    @Override
    public boolean isBlank() {
        return this.indentEnd() == this.contentEnd;
    }

    /**
     * Reports whether the current line is the final non-virtual physical line.
     *
     * @return {@code true} when {@code number() + 1 == physicalCount}
     */
    @Contract(pure = true)
    @Override
    public boolean isLast() {
        return this.number + 1 == this.physicalCount;
    }

    /**
     * Returns a bounded line-number and content-range summary.
     *
     * @return the current physical line and its content bounds
     */
    @NotNull
    @Override
    public String toString() {
        return "PhysicalLine[" + this.number + ' ' + this.start + ".." + this.contentEnd + ']';
    }
}
