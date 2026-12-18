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

package de.splatgames.aether.nodes.source.text;

/**
 * Selects the unit used to measure a zero-based column from the start of a line.
 *
 * <p>The constant set and its declaration order are closed forever: no constant is ever added. An offset in the middle
 * of a surrogate pair snaps to the pair's start for every unit except {@link #UTF16}. A grapheme column additionally
 * snaps an offset in the middle of an extended grapheme cluster to that cluster's start.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=columnUnits :
 * final SourceText text = SourceText.of("emoji.txt", "a\uD83D\uDE00b");
 * final LineMap lines = text.lines();
 * final int offset = text.length();
 * final int[] columns = {
 *         lines.column(offset, ColumnUnit.UTF16),
 *         lines.column(offset, ColumnUnit.CODE_POINT),
 *         lines.column(offset, ColumnUnit.UTF8),
 *         lines.column(offset, ColumnUnit.GRAPHEME)
 * };
 * // {4, 3, 6, 3}
 * return columns;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineMap#column(int, ColumnUnit)
 * @see PositionEncoding
 */
public enum ColumnUnit {

    /**
     * Counts UTF-16 code units from the line start without snapping.
     *
     * <p>The value is the offset minus the line start after terminator clamping. It is the native unit of
     * {@link String} and the default position encoding of the Language Server Protocol.
     */
    UTF16,

    /**
     * Counts Unicode code points from the line start.
     *
     * <p>A valid surrogate pair counts as one code point and a lone surrogate counts as one. The unit is equivalent to
     * the Language Server Protocol's {@code utf-32} position encoding.
     */
    CODE_POINT,

    /**
     * Counts bytes in the UTF-8 representation from the line start.
     *
     * <p>ASCII code points use one byte, code points below U+0800 use two, other Basic Multilingual Plane code points
     * use three, and supplementary code points use four. A lone surrogate counts as three bytes, matching the UTF-8
     * length of U+FFFD that a protocol consumer observes in its place.
     */
    UTF8,

    /**
     * Counts extended grapheme clusters from the line start.
     *
     * <p>Segmentation follows the running JDK's {@link java.util.regex.Pattern} {@code \X} implementation. Java 25 uses
     * Unicode 16.0 grapheme rules; a later JDK may segment sequences introduced or changed by a later Unicode version
     * differently.
     */
    GRAPHEME
}
