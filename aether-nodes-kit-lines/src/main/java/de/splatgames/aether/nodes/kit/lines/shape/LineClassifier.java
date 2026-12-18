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

import de.splatgames.aether.nodes.kit.lines.LineProblemKind;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Classifies a bounded string or complete logical line as blank, comment, section, entry or unrecognized text.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineClassifierShapes :
 * final LineClassifier classifier = LineClassifier.of(
 *         CommentSyntax.lineComments("#"),
 *         SectionSyntax.brackets(),
 *         EntrySyntax.delimiters("="));
 * final String commentText = "# generated";
 * final String sectionText = "[server]";
 * final String entryText = "host = example.org";
 * final LineShape.Comment comment = (LineShape.Comment) classifier.classify(
 *         commentText, 0, commentText.length(), LineProblemSink.ignoring());
 * final LineShape.Section section = (LineShape.Section) classifier.classify(
 *         sectionText, 0, sectionText.length(), LineProblemSink.ignoring());
 * final LineShape.Entry entry = (LineShape.Entry) classifier.classify(
 *         entryText, 0, entryText.length(), LineProblemSink.ignoring());
 * final String body = commentText.substring(comment.body().start(), comment.body().end());
 * final String name = sectionText.substring(section.name().start(), section.name().end());
 * final String key = entryText.substring(entry.key().start(), entry.key().end());
 * final TextRange valueRange = Objects.requireNonNull(entry.value());
 * final String value = entryText.substring(valueRange.start(), valueRange.end());
 * // body  -> "generated"
 * // name  -> "server"
 * // key   -> "host"
 * // value -> "example.org"
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Classification order</h2>
 * Blank lines are recognized first, followed by full-line comments, section headers and entries. The first applicable
 * rule decides the shape. Non-blank text that reaches the final rule is unrecognized; it reports {@code AN1013} when
 * sections or entries are configured. Rejected entry forms report their specific problem instead and do not also report
 * {@code AN1013}.
 *
 * <h2>Coordinates and whitespace</h2>
 * Every range uses UTF-16 coordinates in the classified input. Only U+0020 SPACE and U+0009 CHARACTER TABULATION are
 * blank for indentation and trimming. Trimming advances a start and retreats an end over those two characters; an
 * all-blank range becomes the empty range at its original end. Entry delimiters may extend through the untrimmed end,
 * so a declared delimiter that ends in a blank still forms an empty-valued entry. Inline-prefix scans stop at the
 * trimmed end, so trailing blanks do not become comments. An after-whitespace inline prefix accepts offset zero or a
 * preceding space, tab, LF or CR. The character before a bounded range start is deliberately visible to that rule.
 *
 * <h2>Malformed text</h2>
 * Unterminated sections and quoted values still produce structural shapes and synchronous problem callbacks. An
 * unterminated section whose opening token ends in blank has an empty name when no non-blank name text follows. A
 * closed qualifier in an unterminated section ends at its closing quote; only an unclosed qualifier extends to the
 * trimmed content end. A callback exception propagates unchanged. Classification never throws because line text is
 * malformed.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A supplied problem sink is called only on the calling thread.
 *
 * <h2>Performance</h2>
 * One classification costs the input-range length times the number and length of declared tokens. It is iterative and
 * allocates only the returned shape and its ranges. The input is already held by the caller, so no cancellation
 * overload is required.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineShape
 * @see LineProblemSink
 */
public final class LineClassifier {

    /**
     * Deterministic multiplier used by the structural hash.
     */
    private static final int HASH_MULTIPLIER = 0x9E3779B1;

    /**
     * Fixed marker for an absent syntax.
     */
    private static final int NULL_SYNTAX_HASH = 0x5bd1e995;

    /**
     * Optional full-line and trailing comment syntax.
     */
    @Nullable
    private final CommentSyntax comments;

    /**
     * Optional section-header syntax.
     */
    @Nullable
    private final SectionSyntax sections;

    /**
     * Optional entry syntax.
     */
    @Nullable
    private final EntrySyntax entries;

    /**
     * Creates one immutable classifier.
     *
     * @param comments the optional comment syntax
     * @param sections the optional section syntax
     * @param entries the optional entry syntax
     */
    private LineClassifier(@Nullable final CommentSyntax comments,
            @Nullable final SectionSyntax sections,
            @Nullable final EntrySyntax entries
    ) {
        this.comments = comments;
        this.sections = sections;
        this.entries = entries;
    }

    /**
     * Creates a classifier from any combination of comment, section and entry syntax.
     *
     * <p>Supplying {@code null} disables that shape. An all-null classifier recognizes only blank lines and otherwise
     * returns unrecognized text without reporting a problem.
     *
     * @param comments the comment syntax, or {@code null}
     * @param sections the section syntax, or {@code null}
     * @param entries the entry syntax, or {@code null}
     * @return a new immutable classifier
     */
    @Contract(value = "_, _, _ -> new", pure = true)
    @NotNull
    public static LineClassifier of(@Nullable final CommentSyntax comments,
            @Nullable final SectionSyntax sections,
            @Nullable final EntrySyntax entries
    ) {
        return new LineClassifier(comments, sections, entries);
    }

    /**
     * Returns the syntax used for full-line and trailing comments.
     *
     * @return the configured syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public CommentSyntax comments() {
        return this.comments;
    }

    /**
     * Returns the section-header syntax.
     *
     * @return the configured syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public SectionSyntax sections() {
        return this.sections;
    }

    /**
     * Returns the entry syntax.
     *
     * @return the configured syntax, or {@code null}
     */
    @Contract(pure = true)
    @Nullable
    public EntrySyntax entries() {
        return this.entries;
    }

    /**
     * Classifies one bounded range using the documented rule order.
     *
     * <p>The range may start in the middle of {@code text}. Shape and problem coordinates remain absolute offsets in
     * that complete string. Continued-bare-key rejection is not applied because a string range has no physical-piece
     * count.
     *
     * @param text the complete immutable input string
     * @param start the inclusive classification start
     * @param end the exclusive classification end
     * @param problems the synchronous problem recipient
     * @return the first applicable immutable shape
     * @throws NullPointerException if {@code text} or {@code problems} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text.length()} does not hold
     * @throws RuntimeException if {@code problems} deliberately throws
     */
    @NotNull
    public LineShape classify(@NotNull final String text,
            final int start,
            final int end,
            @NotNull final LineProblemSink problems
    ) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(problems, "problems");
        Objects.checkFromToIndex(start, end, text.length());
        return this.classifyRange(text, start, end, 1, problems);
    }

    /**
     * Classifies one complete logical line in logical coordinates.
     *
     * <p>The classified range is {@code [0, line.length()]}. A multi-piece bare key additionally reports {@code AN1010}
     * and becomes unrecognized when that entry policy is enabled.
     *
     * @param line the immutable logical line
     * @param problems the synchronous problem recipient
     * @return the first applicable immutable shape
     * @throws NullPointerException if {@code line} or {@code problems} is {@code null}
     * @throws RuntimeException if {@code problems} deliberately throws
     */
    @NotNull
    public LineShape classify(@NotNull final LogicalLine line, @NotNull final LineProblemSink problems) {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(problems, "problems");
        final String text = line.text();
        return this.classifyRange(text, 0, text.length(), line.pieceCount(), problems);
    }

    /**
     * Applies the common classifier with a known physical-piece count.
     *
     * @param text the complete input text
     * @param start the inclusive bounded start
     * @param end the exclusive bounded end
     * @param pieceCount the classified logical line's piece count, or one for an arbitrary range
     * @param problems the synchronous problem sink
     * @return the first applicable shape
     */
    @NotNull
    private LineShape classifyRange(@NotNull final String text,
            final int start,
            final int end,
            final int pieceCount,
            @NotNull final LineProblemSink problems
    ) {
        final int contentStart = skipBlanks(text, start, end);
        if (contentStart == end) {
            return new LineShape.Blank();
        }
        final int contentEnd = trimEnd(text, contentStart, end);

        if (this.comments != null) {
            final int prefixLength = this.comments.lineCommentPrefixLength(text, contentStart, end);
            if (prefixLength > 0) {
                return new LineShape.Comment(
                        TextRange.of(contentStart, contentStart + prefixLength),
                        trim(text, contentStart + prefixLength, end));
            }
        }

        if (this.sections != null
                && this.sections.open().length() <= end - contentStart
                && text.startsWith(this.sections.open(), contentStart)) {
            return this.classifySection(text, contentStart, end, contentEnd, problems);
        }

        if (this.entries != null) {
            return this.classifyEntry(text, contentStart, end, contentEnd, pieceCount, problems);
        }

        if (this.sections != null) {
            problems.problem(LineProblemKind.UNRECOGNIZED_LINE, contentStart, contentEnd);
        }
        return new LineShape.Unrecognized(TextRange.of(contentStart, contentEnd));
    }

    /**
     * Scans one section header after its opening token has matched.
     *
     * @param text the complete input text
     * @param contentStart the opening-token start
     * @param end the untrimmed classification end
     * @param contentEnd the trimmed content end
     * @param problems the synchronous problem sink
     * @return a closed or unterminated section shape
     */
    @NotNull
    private LineShape classifySection(@NotNull final String text,
            final int contentStart,
            final int end,
            final int contentEnd,
            @NotNull final LineProblemSink problems
    ) {
        final SectionSyntax syntax = Objects.requireNonNull(this.sections, "section syntax");
        final String close = syntax.close();
        final int openingEnd = contentStart + syntax.open().length();
        final int nameStart = Math.min(openingEnd, contentEnd);
        int qualifierOpen = -1;
        int qualifierClose = -1;
        int closeStart = -1;
        int offset = openingEnd;
        while (offset < end) {
            if (close.length() <= end - offset && text.startsWith(close, offset)) {
                closeStart = offset;
                break;
            }
            if (qualifierOpen < 0 && syntax.hasQualifier() && text.charAt(offset) == syntax.qualifierQuote()) {
                qualifierOpen = offset;
                int quoted = offset + 1;
                while (quoted < end) {
                    final char current = text.charAt(quoted);
                    if (current == syntax.qualifierEscape() && quoted + 1 < end) {
                        quoted += 2;
                    } else if (current == syntax.qualifierQuote()) {
                        qualifierClose = quoted;
                        offset = quoted + 1;
                        break;
                    } else {
                        quoted++;
                    }
                }
                if (qualifierClose < 0) {
                    break;
                }
                continue;
            }
            offset++;
        }

        if (closeStart < 0) {
            problems.problem(LineProblemKind.UNTERMINATED_SECTION, contentStart, contentEnd);
            final int nameEnd = qualifierOpen < 0 ? contentEnd : qualifierOpen;
            final TextRange qualifier = qualifierOpen < 0
                    ? null
                    : TextRange.of(qualifierOpen + 1, qualifierClose >= 0 ? qualifierClose : contentEnd);
            return new LineShape.Section(
                    TextRange.of(contentStart, contentEnd),
                    trim(text, nameStart, nameEnd),
                    qualifier,
                    false,
                    null);
        }

        final int closeEnd = closeStart + close.length();
        final TextRange name = trim(text, nameStart, qualifierOpen < 0 ? closeStart : qualifierOpen);
        if (name.length() == 0) {
            problems.problem(LineProblemKind.EMPTY_SECTION_NAME, contentStart, closeEnd);
        }
        final TextRange qualifier;
        if (qualifierOpen >= 0) {
            qualifier = TextRange.of(qualifierOpen + 1, qualifierClose);
            final TextRange afterQualifier = trim(text, qualifierClose + 1, closeStart);
            if (afterQualifier.length() > 0) {
                problems.problem(LineProblemKind.TEXT_AFTER_SECTION, afterQualifier.start(), afterQualifier.end());
            }
        } else {
            qualifier = null;
        }

        final int trailingStart = skipBlanks(text, closeEnd, end);
        final TextRange comment;
        if (trailingStart == end) {
            comment = null;
        } else if (syntax.trailing() == SectionSyntax.Trailing.COMMENT_ALLOWED
                && this.comments != null
                && (this.comments.lineCommentPrefixLength(text, trailingStart, end) > 0
                || this.comments.inlineCommentPrefixLength(text, trailingStart, end) > 0)) {
            comment = TextRange.of(trailingStart, contentEnd);
        } else {
            problems.problem(LineProblemKind.TEXT_AFTER_SECTION, trailingStart, contentEnd);
            comment = null;
        }
        return new LineShape.Section(
                TextRange.of(contentStart, closeEnd), name, qualifier, true, comment);
    }

    /**
     * Scans one entry, including key comments, the longest delimiter and a leading quoted value.
     *
     * @param text the complete input text
     * @param contentStart the first non-blank offset
     * @param end the untrimmed classification end
     * @param contentEnd the trimmed content end
     * @param pieceCount the logical line's physical-piece count
     * @param problems the synchronous problem sink
     * @return an entry, inline-only comment or rejected unrecognized shape
     */
    @NotNull
    private LineShape classifyEntry(@NotNull final String text,
            final int contentStart,
            final int end,
            final int contentEnd,
            final int pieceCount,
            @NotNull final LineProblemSink problems
    ) {
        final EntrySyntax syntax = Objects.requireNonNull(this.entries, "entry syntax");
        final CommentSyntax inline = syntax.inlineComments();
        int commentStart = end;
        int commentPrefixLength = 0;
        int delimiterStart = -1;
        String delimiter = null;
        for (int offset = contentStart; offset < end; offset++) {
            if (inline != null && offset < contentEnd) {
                final int prefixLength = inline.inlineCommentPrefixLength(text, offset, contentEnd);
                if (prefixLength > 0) {
                    commentStart = offset;
                    commentPrefixLength = prefixLength;
                    break;
                }
            }
            final String matching = longestDelimiter(text, offset, end, syntax.delimiterList());
            if (matching != null) {
                delimiterStart = offset;
                delimiter = matching;
                break;
            }
        }

        if (delimiter == null && commentStart == contentStart) {
            return new LineShape.Comment(
                    TextRange.of(contentStart, contentStart + commentPrefixLength),
                    trim(text, contentStart + commentPrefixLength, end));
        }

        if (delimiter == null) {
            final TextRange key = trim(text, contentStart, commentStart);
            if (syntax.bareKeys() == EntrySyntax.BareKeys.REJECT) {
                problems.problem(LineProblemKind.BARE_KEY, key.start(), key.end());
                return new LineShape.Unrecognized(TextRange.of(contentStart, contentEnd));
            }
            if (syntax.rejectsContinuedBareKeys() && pieceCount > 1) {
                problems.problem(LineProblemKind.CONTINUED_BARE_KEY, key.start(), key.end());
                return new LineShape.Unrecognized(TextRange.of(contentStart, contentEnd));
            }
            return new LineShape.Entry(
                    key,
                    null,
                    null,
                    commentStart < end ? TextRange.of(commentStart, contentEnd) : null);
        }

        final int delimiterEnd = delimiterStart + delimiter.length();
        final TextRange key = trim(text, contentStart, delimiterStart);
        if (key.length() == 0 && syntax.emptyKeys() == EntrySyntax.EmptyKeys.REJECT) {
            problems.problem(LineProblemKind.EMPTY_KEY, delimiterStart, delimiterEnd);
            return new LineShape.Unrecognized(TextRange.of(contentStart, contentEnd));
        }

        final int valueStart = skipBlanks(text, delimiterEnd, end);
        int scanFrom = delimiterEnd;
        commentStart = end;
        if (valueStart < contentEnd
                && inline != null
                && inline.inlineCommentPrefixLength(text, valueStart, contentEnd) > 0) {
            commentStart = valueStart;
        } else if (valueStart < contentEnd && syntax.quoteChars().indexOf(text.charAt(valueStart)) >= 0) {
            final char quote = text.charAt(valueStart);
            int quoted = valueStart + 1;
            boolean closed = false;
            while (quoted < end) {
                final char current = text.charAt(quoted);
                if (syntax.hasQuoteEscape() && current == syntax.quoteEscape() && quoted + 1 < end) {
                    quoted += 2;
                } else if (current == quote) {
                    scanFrom = quoted + 1;
                    closed = true;
                    break;
                } else {
                    quoted++;
                }
            }
            if (!closed) {
                problems.problem(LineProblemKind.UNTERMINATED_QUOTE, valueStart, contentEnd);
            } else if (inline != null && scanFrom < contentEnd) {
                final int inlineStart = inline.inlineCommentStart(text, scanFrom, contentEnd);
                if (inlineStart < contentEnd) {
                    commentStart = inlineStart;
                }
            }
        } else if (inline != null && scanFrom < contentEnd) {
            final int inlineStart = inline.inlineCommentStart(text, scanFrom, contentEnd);
            if (inlineStart < contentEnd) {
                commentStart = inlineStart;
            }
        }

        return new LineShape.Entry(
                key,
                TextRange.of(delimiterStart, delimiterEnd),
                trim(text, delimiterEnd, commentStart),
                commentStart < contentEnd ? TextRange.of(commentStart, contentEnd) : null);
    }

    /**
     * Finds the longest delimiter matching at one offset.
     *
     * @param text the complete input text
     * @param offset the candidate delimiter start
     * @param end the exclusive classification end
     * @param delimiters the ordered delimiter declarations
     * @return the longest matching delimiter, or {@code null}
     */
    @Nullable
    private static String longestDelimiter(@NotNull final String text,
            final int offset,
            final int end,
            @NotNull final List<String> delimiters
    ) {
        String longest = null;
        for (int index = 0; index < delimiters.size(); index++) {
            final String delimiter = delimiters.get(index);
            if ((longest == null || delimiter.length() > longest.length())
                    && delimiter.length() <= end - offset
                    && text.startsWith(delimiter, offset)) {
                longest = delimiter;
            }
        }
        return longest;
    }

    /**
     * Advances over spaces and tabs.
     *
     * @param text the complete input text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the first non-blank offset or {@code end}
     */
    private static int skipBlanks(@NotNull final String text, final int start, final int end) {
        int offset = start;
        while (offset < end && isBlank(text.charAt(offset))) {
            offset++;
        }
        return offset;
    }

    /**
     * Retreats over spaces and tabs without crossing a minimum offset.
     *
     * @param text the complete input text
     * @param start the minimum end offset
     * @param end the initial exclusive end
     * @return the trimmed exclusive end
     */
    private static int trimEnd(@NotNull final String text, final int start, final int end) {
        int offset = end;
        while (offset > start && isBlank(text.charAt(offset - 1))) {
            offset--;
        }
        return offset;
    }

    /**
     * Trims spaces and tabs from both sides of one valid range.
     *
     * @param text the complete input text
     * @param start the inclusive range start
     * @param end the exclusive range end
     * @return the trimmed range, with all-blank input collapsed at {@code end}
     */
    @NotNull
    private static TextRange trim(@NotNull final String text, final int start, final int end) {
        final int trimmedStart = skipBlanks(text, start, end);
        return TextRange.of(trimmedStart, trimEnd(text, trimmedStart, end));
    }

    /**
     * Reports whether one UTF-16 code unit is line-classification blank space.
     *
     * @param character the code unit
     * @return {@code true} only for U+0020 or U+0009
     */
    @Contract(pure = true)
    private static boolean isBlank(final char character) {
        return character == ' ' || character == '\t';
    }

    /**
     * Compares the three optional syntax values structurally.
     *
     * @param other the value to compare
     * @return {@code true} when every optional syntax is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof LineClassifier that
                && Objects.equals(this.comments, that.comments)
                && Objects.equals(this.sections, that.sections)
                && Objects.equals(this.entries, that.entries));
    }

    /**
     * Returns a deterministic mixed hash of the three optional syntaxes.
     *
     * @return the structural configuration hash
     */
    @Override
    public int hashCode() {
        int hash = 1;
        hash = hash * HASH_MULTIPLIER + (this.comments == null ? NULL_SYNTAX_HASH : this.comments.hashCode());
        hash = hash * HASH_MULTIPLIER + (this.sections == null ? NULL_SYNTAX_HASH : this.sections.hashCode());
        return hash * HASH_MULTIPLIER + (this.entries == null ? NULL_SYNTAX_HASH : this.entries.hashCode());
    }

    /**
     * Returns a bounded deterministic summary of the three optional syntaxes.
     *
     * @return the complete classifier configuration
     */
    @NotNull
    @Override
    public String toString() {
        return "LineClassifier[comments=" + (this.comments == null ? "none" : this.comments)
                + ", sections=" + (this.sections == null ? "none" : this.sections)
                + ", entries=" + (this.entries == null ? "none" : this.entries) + ']';
    }
}
