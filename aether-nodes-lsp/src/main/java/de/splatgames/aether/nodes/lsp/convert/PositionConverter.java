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
package de.splatgames.aether.nodes.lsp.convert;

import de.splatgames.aether.nodes.lsp.internal.ClientChannel;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Converts between LSP UTF-16 positions and offsets in one immutable source text.
 *
 * <p>Characters beyond a line clamp to its content end. Lines beyond the document clamp to the text end. A column
 * inside a surrogate pair snaps to the pair's first code unit. Values are immutable and thread-safe; line-map creation
 * is linear once and subsequent conversions are logarithmic in line count plus any unit snapping on one line.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=positionConversion :
 * final PositionConverter positions = PositionConverter.of(SourceText.of("example", "a𐐀b"));
 * final int offset = positions.toOffset(new LspPosition(0, 2));
 * final LspPosition position = positions.toPosition(3);
 * return offset + ":" + position.line() + ":" + position.character();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PositionConverter {

    /**
     * Source text whose line map defines all conversions.
     */
    @NotNull
    private final SourceText text;

    /**
     * Creates a converter for one immutable text.
     *
     * @param text immutable source text
     */
    private PositionConverter(@NotNull final SourceText text) {
        this.text = text;
    }

    /**
     * Creates a converter for one immutable text.
     *
     * @param text source text whose UTF-16 offsets are converted
     * @return a new converter
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static PositionConverter of(@NotNull final SourceText text) {
        return new PositionConverter(Objects.requireNonNull(text, "text"));
    }

    /**
     * Returns the source text defining the coordinate space.
     *
     * @return the exact text supplied at construction
     */
    @NotNull
    public SourceText text() {
        return this.text;
    }

    /**
     * Converts an in-bounds UTF-16 offset to an LSP position.
     *
     * @param offset offset in {@code [0, text.length()]}
     * @return corresponding zero-based line and UTF-16 character
     * @throws IndexOutOfBoundsException if {@code offset} is outside the text
     */
    @NotNull
    public LspPosition toPosition(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        final LineColumn position = this.text.lines().lineColumn(offset, ColumnUnit.UTF16);
        return new LspPosition(position.line(), position.column());
    }

    /**
     * Converts a non-negative LSP position to a clamped UTF-16 offset.
     *
     * @param position non-negative LSP position
     * @return an offset in {@code [0, text.length()]}
     * @throws NullPointerException if {@code position} is {@code null}
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    public int toOffset(@NotNull final LspPosition position) {
        Objects.requireNonNull(position, "position");
        return this.text.lines().offsetOf(position.line(), position.character(), ColumnUnit.UTF16);
    }

    /**
     * Converts an in-bounds source range to an LSP range.
     *
     * @param range source range in this text
     * @return corresponding LSP range
     * @throws NullPointerException if {@code range} is {@code null}
     * @throws IndexOutOfBoundsException if the range ends beyond the text
     */
    @NotNull
    public LspRange toRange(@NotNull final TextRange range) {
        Objects.requireNonNull(range, "range");
        if (range.end() > this.text.length()) {
            throw new IndexOutOfBoundsException("range end " + range.end() + " exceeds text length "
                    + this.text.length());
        }
        return new LspRange(this.toPosition(range.start()), this.toPosition(range.end()));
    }

    /**
     * Converts an LSP range to a clamped, non-reversed source range.
     *
     * <p>A reversed range becomes an empty range at its converted start.
     *
     * @param range LSP range
     * @return clamped source range
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @NotNull
    public TextRange toTextRange(@NotNull final LspRange range) {
        Objects.requireNonNull(range, "range");
        final int start = this.toOffset(range.start());
        final int convertedEnd = this.toOffset(range.end());
        return TextRange.of(start, Math.max(start, convertedEnd));
    }

    /**
     * Reports whether a position names a line beyond the legal end sentinel.
     *
     * <p>The position {@code (lineCount, 0)} is the start of the line following the final line and is legal. A
     * character beyond the content of an existing line is also legal and merely clamps to that line's content end.
     *
     * @param position LSP position to classify
     * @return {@code true} for a line beyond the document or a non-zero character on the end sentinel line
     * @throws NullPointerException if {@code position} is {@code null}
     */
    public boolean isPastEnd(@NotNull final LspPosition position) {
        Objects.requireNonNull(position, "position");
        final int lineCount = this.text.lines().lineCount();
        return position.line() > lineCount || position.line() == lineCount && position.character() > 0;
    }

    /**
     * Returns a bounded identity summary without rendering source contents.
     *
     * @return source name and UTF-16 length
     */
    @NotNull
    @Override
    public String toString() {
        return "PositionConverter[name=" + ClientChannel.bounded(this.text.name())
                + ", length=" + this.text.length() + ']';
    }
}
