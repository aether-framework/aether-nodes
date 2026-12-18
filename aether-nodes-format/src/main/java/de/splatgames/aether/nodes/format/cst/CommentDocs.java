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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.comment.PlacedComment;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.CommentMarker;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts placed comments and raw layout facts into printer documents.
 *
 * <p>One retained trailing line terminator is removed from comment text because placement layout recreates that
 * physical break with the configured printer separator. Other embedded terminators remain literal lines, so block
 * comment continuation columns remain unchanged. Every emitted text is annotated with the exact placement identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CommentDocs {

    /**
     * Prevents construction of the stateless document builder.
     */
    private CommentDocs() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds leading comments followed by their source-derived separators.
     *
     * @param comments leading placements in document order
     * @param maximumBlankLines inclusive cap in {@code [0, 100]}
     * @param cadence cancellation cadence advanced for every placement
     * @return the combined comment document, or an empty document
     * @throws NullPointerException if {@code comments} or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximumBlankLines} is outside {@code [0, 100]}
     */
    @NotNull
    static Doc leading(@NotNull final List<PlacedComment> comments, final int maximumBlankLines,
                       @NotNull final CancellationCadence cadence) {
        validate(comments, maximumBlankLines, cadence);
        final ArrayList<Doc> parts = new ArrayList<>();
        for (final PlacedComment comment : comments) {
            cadence.step();
            parts.add(emit(Objects.requireNonNull(comment, "comment")));
            if (comment.lineBreakAfter()) {
                parts.add(Docs.hardLine());
                parts.add(blanks(comment.blankLinesAfter(), maximumBlankLines));
            } else {
                parts.add(Docs.text(" "));
            }
        }
        return combine(parts);
    }

    /**
     * Builds trailing comments as suffixes where a source line boundary requires one.
     *
     * @param comments trailing placements in document order
     * @param maximumBlankLines inclusive cap in {@code [0, 100]}
     * @param cadence cancellation cadence advanced for every placement
     * @return the combined trailing-comment document, or an empty document
     * @throws NullPointerException if {@code comments} or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximumBlankLines} is outside {@code [0, 100]}
     */
    @NotNull
    static Doc trailing(@NotNull final List<PlacedComment> comments, final int maximumBlankLines,
                        @NotNull final CancellationCadence cadence) {
        validate(comments, maximumBlankLines, cadence);
        final ArrayList<Doc> parts = new ArrayList<>();
        for (final PlacedComment candidate : comments) {
            cadence.step();
            final PlacedComment comment = Objects.requireNonNull(candidate, "comment");
            if (comment.lineBreakBefore()) {
                parts.add(Docs.lineSuffix(Docs.concat(
                        Docs.hardLine(),
                        blanks(comment.blankLinesBefore(), maximumBlankLines),
                        emit(comment))));
                parts.add(Docs.breakParent());
            } else if (comment.lineBreakAfter()) {
                parts.add(Docs.lineSuffix(Docs.concat(Docs.text(" "), emit(comment))));
                parts.add(Docs.breakParent());
            } else {
                parts.add(Docs.concat(Docs.text(" "), emit(comment)));
            }
        }
        return combine(parts);
    }

    /**
     * Builds comments placed directly inside an owner without a final line document.
     *
     * @param comments dangling placements in document order
     * @param maximumBlankLines inclusive cap in {@code [0, 100]}
     * @param cadence cancellation cadence advanced for every placement
     * @return the combined dangling-comment document, or an empty document
     * @throws NullPointerException if {@code comments} or an element is {@code null}
     * @throws IllegalArgumentException if {@code maximumBlankLines} is outside {@code [0, 100]}
     */
    @NotNull
    static Doc dangling(@NotNull final List<PlacedComment> comments, final int maximumBlankLines,
                        @NotNull final CancellationCadence cadence) {
        validate(comments, maximumBlankLines, cadence);
        if (comments.isEmpty()) {
            return Docs.empty();
        }
        final ArrayList<Doc> parts = new ArrayList<>();
        cadence.step();
        PlacedComment previous = Objects.requireNonNull(comments.getFirst(), "comment");
        parts.add(emit(previous));
        for (int index = 1; index < comments.size(); index++) {
            cadence.step();
            final PlacedComment comment = Objects.requireNonNull(comments.get(index), "comment");
            if (previous.lineBreakAfter() || comment.lineBreakBefore()) {
                parts.add(Docs.hardLine());
                parts.add(blanks(comment.blankLinesBefore(), maximumBlankLines));
            } else {
                parts.add(Docs.text(" "));
            }
            parts.add(emit(comment));
            previous = comment;
        }
        if (previous.lineBreakAfter()) {
            parts.add(Docs.breakParent());
        }
        return combine(parts);
    }

    /**
     * Annotates one comment's literal text after dropping one retained trailing terminator.
     *
     * @param comment placement to emit
     * @return an annotated comment document
     */
    @NotNull
    private static Doc emit(@NotNull final PlacedComment comment) {
        final String text = withoutOneTrailingTerminator(comment.text());
        return Docs.annotated(new CommentMarker(comment), Docs.literalText(text));
    }

    /**
     * Removes exactly one LF, CRLF or lone-CR terminator from the end.
     *
     * @param text raw comment text
     * @return text with at most one trailing terminator removed
     */
    @NotNull
    private static String withoutOneTrailingTerminator(@NotNull final String text) {
        if (text.endsWith("\r\n")) {
            return text.substring(0, text.length() - 2);
        }
        if (text.endsWith("\n") || text.endsWith("\r")) {
            return text.substring(0, text.length() - 1);
        }
        return text;
    }

    /**
     * Builds capped extra mandatory lines.
     *
     * @param count raw blank-line count
     * @param maximumBlankLines configured cap
     * @return an empty document or a concat of hard lines
     */
    @NotNull
    private static Doc blanks(final int count, final int maximumBlankLines) {
        final int kept = Math.min(count, maximumBlankLines);
        if (kept == 0) {
            return Docs.empty();
        }
        final Doc[] lines = new Doc[kept];
        java.util.Arrays.fill(lines, Docs.hardLine());
        return Docs.concat(lines);
    }

    /**
     * Returns an empty document for no parts and otherwise one concat.
     *
     * @param parts ordered document parts
     * @return combined document
     */
    @NotNull
    private static Doc combine(@NotNull final List<Doc> parts) {
        return parts.isEmpty() ? Docs.empty() : Docs.concat(parts);
    }

    /**
     * Checks the internal layout-call preconditions.
     *
     * @param comments placements to validate
     * @param maximumBlankLines configured cap
     * @param cadence cancellation cadence used by the caller
     * @throws NullPointerException if {@code comments} or {@code cadence} is {@code null}
     * @throws IllegalArgumentException if the cap is outside {@code [0, 100]}
     */
    private static void validate(@NotNull final List<PlacedComment> comments, final int maximumBlankLines,
                                 @NotNull final CancellationCadence cadence) {
        Objects.requireNonNull(comments, "comments");
        Objects.requireNonNull(cadence, "cadence");
        if (maximumBlankLines < 0 || maximumBlankLines > 100) {
            throw new IllegalArgumentException("maximumBlankLines must be in [0, 100]: " + maximumBlankLines);
        }
    }
}
