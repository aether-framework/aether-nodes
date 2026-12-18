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

package de.splatgames.aether.nodes.kit.lines.lexing;

import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.lex.LexContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Supplies tracking-safe line and continuation scans for hand-written lossless lexers.
 *
 * <p>The helpers recognize only LF and CR as line-terminator characters. A CR immediately followed by LF is one
 * two-unit terminator; U+0085, U+2028 and U+2029 remain ordinary content. Indentation and trailing marker whitespace
 * consist only of space and tab.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineLexingLossless :
 * final BackslashContinuation continuation = Continuation.backslash();
 * final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
 *     if (context.atEnd()) {
 *         return Kind.EOF;
 *     }
 *     if (LineLexing.eatContinuation(context, continuation)) {
 *         return Kind.CONT;
 *     }
 *     if (LineLexing.eatTerminator(context)) {
 *         return Kind.NEWLINE;
 *     }
 *     final int current = context.peek();
 *     if (current == ' ' || current == '\t') {
 *         do {
 *             context.advance();
 *         } while (context.peek() == ' ' || context.peek() == '\t');
 *         return Kind.WS;
 *     }
 *     context.advance();
 *     if (current == '=') {
 *         return Kind.EQ;
 *     }
 *     return Character.isLetterOrDigit(current) ? Kind.IDENT : Kind.OTHER;
 * });
 * final SourceUnit physical = SourceUnit.standalone(SourceText.of("app.conf", "k = a\\\n  b\n"));
 * final TokenBuffer tokens = Tokenizer.tokenize(physical, KINDS.vocabulary(), lexer);
 * final List<Kind> kinds = new ArrayList<>();
 * for (int index = 0; index < tokens.size(); index++) {
 *     kinds.add(KINDS.require(tokens.kind(index)));
 * }
 * // kinds -> [IDENT, WS, EQ, WS, IDENT, CONT, WS, IDENT, NEWLINE, EOF]
 * // tokens.unit().text() -> "k = a\\\n  b\n"
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Consistency with logical-line reading</h2>
 * {@link #continuationLength(String, int, BackslashContinuation)} and
 * {@link #eatContinuation(LexContext, BackslashContinuation)} reproduce the marker decision made by
 * {@link BackslashContinuation#markerStart(de.splatgames.aether.nodes.kit.lines.PhysicalLine)}. A marker on the final
 * physical line excludes that line's terminator from its continuation token because logical-line reading retains the
 * terminator after reporting a dangling marker.
 *
 * <h2>Lookahead</h2>
 * The context-based helpers inspect forward text exclusively through {@link LexContext#peek(int)}. Consequently, a
 * restartable token buffer records the first non-whitespace character considered, whether a CR is followed by LF and
 * the character after a terminator that establishes the presence of another physical line. Run parity and comment-line
 * recognition use unchanged look-behind text before the current offset directly. A lexer that uses
 * {@link BackslashContinuation.Run#ODD} or disables marker recognition on comment lines is therefore not
 * translation-local and must not be used with incremental relexing. A lexing range's end acts as end of input.
 *
 * <h2>Thread safety</h2>
 * All operations are stateless and thread-safe. A supplied {@link LexContext} remains confined to its lexer invocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.lines.LogicalLineReader
 */
public final class LineLexing {

    /**
     * Prevents instantiation of the static utility class.
     *
     * @throws AssertionError always
     */
    private LineLexing() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the physical line-terminator length at an offset.
     *
     * <p>The result is {@code 2} for CRLF, {@code 1} for a lone CR or any LF, and {@code 0} for content or the end of
     * the text. An LF queried as the second unit of CRLF still returns {@code 1}; callers consume terminators from the
     * first unit and do not stop between CR and LF. The operation takes constant time.
     *
     * @param text the complete physical text
     * @param offset the UTF-16 offset to inspect, in {@code [0, text.length()]}
     * @return the terminator length, from zero through two
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside {@code [0, text.length()]}
     * @see #eatTerminator(LexContext)
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = 2) int terminatorLength(@NotNull final String text, final int offset) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(offset, text.length() + 1);
        if (offset == text.length()) {
            return 0;
        }
        final char current = text.charAt(offset);
        if (current == '\r') {
            return offset + 1 < text.length() && text.charAt(offset + 1) == '\n' ? 2 : 1;
        }
        return current == '\n' ? 1 : 0;
    }

    /**
     * Finds the first CR or LF at or after an offset.
     *
     * <p>The returned offset is {@code text.length()} when no terminator remains. U+0085, U+2028 and U+2029 are
     * content. The operation is linear in the distance to the result; invoking it at every token on one long line can
     * therefore make a lexer quadratic.
     *
     * @param text the complete physical text
     * @param offset the UTF-16 offset at which to begin, in {@code [0, text.length()]}
     * @return the next line-content end, or {@code text.length()}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside {@code [0, text.length()]}
     */
    @Contract(pure = true)
    public static int lineContentEnd(@NotNull final String text, final int offset) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(offset, text.length() + 1);
        int index = offset;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current == '\r' || current == '\n') {
                return index;
            }
            index++;
        }
        return text.length();
    }

    /**
     * Reports whether an offset starts a physical or virtual final line.
     *
     * <p>Offset zero is always a line start. An offset after LF is a line start, as is one after a lone CR. A position
     * between CR and LF is not a line start. The text end after a final terminator is the virtual final line start.
     * The operation takes constant time.
     *
     * @param text the complete physical text
     * @param offset the UTF-16 offset to classify, in {@code [0, text.length()]}
     * @return {@code true} when the offset is at a line start
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside {@code [0, text.length()]}
     */
    @Contract(pure = true)
    public static boolean atLineStart(@NotNull final String text, final int offset) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(offset, text.length() + 1);
        if (offset == 0) {
            return true;
        }
        final char previous = text.charAt(offset - 1);
        return previous == '\n'
                || (previous == '\r' && (offset == text.length() || text.charAt(offset) != '\n'));
    }

    /**
     * Counts the space and tab units at a physical line start.
     *
     * <p>Each tab counts as one UTF-16 unit, matching
     * {@link de.splatgames.aether.nodes.kit.lines.PhysicalLine#indentWidth()}. Scanning stops at content, a terminator
     * or the text end. The operation is linear in the indentation width.
     *
     * @param text the complete physical text
     * @param lineStart a physical or virtual final line start
     * @return the number of leading space and tab units
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code lineStart} is outside {@code [0, text.length()]}
     * @throws IllegalArgumentException if {@code lineStart} is not a line start
     */
    @Contract(pure = true)
    public static int indentWidth(@NotNull final String text, final int lineStart) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(lineStart, text.length() + 1);
        if (!atLineStart(text, lineStart)) {
            throw new IllegalArgumentException("lineStart " + lineStart + " is not at a physical line start");
        }
        int index = lineStart;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current != ' ' && current != '\t') {
                break;
            }
            index++;
        }
        return index - lineStart;
    }

    /**
     * Returns the marker extent removed by a backslash continuation strategy.
     *
     * <p>A positive result means that {@code offset} is the physical line's marker start. The extent contains the
     * backslash, permitted trailing space and tab, and the terminator only when another physical line follows. A
     * dangling marker on the final physical line therefore excludes its terminator. Comment-line suppression, run
     * parity and trailing-whitespace policy match {@link BackslashContinuation#markerStart}.
     *
     * <p>The operation normally takes constant time. A candidate followed by trailing whitespace and a terminator also
     * scans that whitespace, its backslash run and, when comment-line suppression applies, the containing line.
     *
     * @param text the complete physical text
     * @param offset the candidate marker offset, in {@code [0, text.length()]}
     * @param strategy the backslash strategy whose marker rules are applied
     * @return the continuation extent, or zero when no marker starts at {@code offset}
     * @throws NullPointerException if {@code text} or {@code strategy} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside {@code [0, text.length()]}
     * @see #eatContinuation(LexContext, BackslashContinuation)
     */
    @Contract(pure = true)
    public static int continuationLength(@NotNull final String text, final int offset,
                                         @NotNull final BackslashContinuation strategy) {
        Objects.requireNonNull(text, "text");
        Objects.checkIndex(offset, text.length() + 1);
        Objects.requireNonNull(strategy, "strategy");
        return scanContinuation(text, offset, text.length(), strategy, null);
    }

    /**
     * Consumes a backslash continuation from the current lexer offset when one is present.
     *
     * <p>The decision is identical to {@link #continuationLength(String, int, BackslashContinuation)}, with the
     * lexing range end acting as end of input. All forward observations use the context cursor so lookahead metadata
     * covers the decision. Backward parity and comment scans read unchanged text before the token and can cross the
     * range start. Using {@link BackslashContinuation.Run#ODD} or disabling marker recognition on comment lines makes
     * the enclosing lexer ineligible for incremental relexing. On failure no text is consumed, although the inspected
     * lookahead remains recorded.
     *
     * @param cx the active lexing context
     * @param strategy the backslash strategy whose marker rules are applied
     * @return {@code true} when a continuation was consumed
     * @throws NullPointerException if {@code cx} or {@code strategy} is {@code null}
     * @see BackslashContinuation#markerStart(de.splatgames.aether.nodes.kit.lines.PhysicalLine)
     */
    public static boolean eatContinuation(@NotNull final LexContext cx,
                                          @NotNull final BackslashContinuation strategy) {
        Objects.requireNonNull(cx, "cx");
        Objects.requireNonNull(strategy, "strategy");
        final int length = scanContinuation(cx.text(), cx.offset(), cx.rangeEnd(), strategy, cx);
        if (length == 0) {
            return false;
        }
        cx.advance(length);
        return true;
    }

    /**
     * Consumes one LF, CR or CRLF terminator from the current lexer offset.
     *
     * <p>The operation records the first unit through {@link LexContext#peek()}. A CR additionally inspects the next
     * unit through the cursor, consuming it when it is LF. Content is left untouched.
     *
     * @param cx the active lexing context
     * @return {@code true} when a terminator was consumed
     * @throws NullPointerException if {@code cx} is {@code null}
     * @see #terminatorLength(String, int)
     */
    public static boolean eatTerminator(@NotNull final LexContext cx) {
        Objects.requireNonNull(cx, "cx");
        final int current = cx.peek();
        if (current == '\n') {
            cx.advance();
            return true;
        }
        if (current == '\r') {
            cx.advance();
            cx.eat('\n');
            return true;
        }
        return false;
    }

    /**
     * Applies the shared forward marker scan to a string or a tracking lexer cursor.
     *
     * @param text the complete immutable input text
     * @param offset the candidate backslash offset
     * @param end the exclusive bound that acts as end of input
     * @param strategy the marker policy
     * @param context the tracking cursor, or {@code null} for a pure string scan
     * @return the continuation extent, or zero
     */
    private static int scanContinuation(@NotNull final String text, final int offset, final int end,
                                        @NotNull final BackslashContinuation strategy,
                                        @Nullable final LexContext context) {
        if (readForward(text, offset, end, offset, context) != '\\') {
            return 0;
        }

        int afterMarker = offset + 1;
        if (strategy.trailingWhitespace() == BackslashContinuation.TrailingWhitespace.MARKER_WITH_WARNING) {
            int current = readForward(text, offset, end, afterMarker, context);
            while (current == ' ' || current == '\t') {
                afterMarker++;
                current = readForward(text, offset, end, afterMarker, context);
            }
        }

        final int markerEndUnit = readForward(text, offset, end, afterMarker, context);
        if (markerEndUnit != -1 && markerEndUnit != '\r' && markerEndUnit != '\n') {
            return 0;
        }
        if (strategy.backslashRun() == BackslashContinuation.Run.ODD
                && backslashRunLength(text, offset) % 2 == 0) {
            return 0;
        }
        if (!strategy.markerOnCommentLines()) {
            final int lineStart = containingLineStart(text, offset);
            if (strategy.skippedComments().isCommentLine(text, lineStart, afterMarker)) {
                return 0;
            }
        }

        final int terminatorLength;
        if (markerEndUnit == '\r') {
            terminatorLength = readForward(text, offset, end, afterMarker + 1, context) == '\n' ? 2 : 1;
        } else if (markerEndUnit == '\n') {
            terminatorLength = 1;
        } else {
            terminatorLength = 0;
        }
        final int afterTerminator = afterMarker + terminatorLength;
        final boolean followingLine = readForward(text, offset, end, afterTerminator, context) != -1;
        final int whitespaceLength = afterMarker - offset - 1;
        return 1 + whitespaceLength + (followingLine ? terminatorLength : 0);
    }

    /**
     * Reads a forward position while preserving cursor lookahead accounting when requested.
     *
     * @param text the complete text used by pure scans
     * @param offset the cursor-relative origin
     * @param end the exclusive scan bound
     * @param position the absolute position to inspect
     * @param context the tracking cursor, or {@code null}
     * @return the UTF-16 unit, or {@code -1} at the bound
     */
    private static int readForward(@NotNull final String text, final int offset, final int end, final int position,
                                   @Nullable final LexContext context) {
        if (context != null) {
            return context.peek(position - offset);
        }
        return position < end ? text.charAt(position) : -1;
    }

    /**
     * Counts the contiguous backslash run ending at a candidate marker.
     *
     * @param text the complete physical text
     * @param offset the candidate marker offset
     * @return the positive run length
     */
    private static int backslashRunLength(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0 && text.charAt(start - 1) == '\\') {
            start--;
        }
        return offset - start + 1;
    }

    /**
     * Finds the start of the physical line containing an offset.
     *
     * @param text the complete physical text
     * @param offset an offset on the line
     * @return the line start
     */
    private static int containingLineStart(@NotNull final String text, final int offset) {
        int start = offset;
        while (start > 0) {
            final char previous = text.charAt(start - 1);
            if (previous == '\r' || previous == '\n') {
                break;
            }
            start--;
        }
        return start;
    }
}
