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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Computes logical token lines without treating newlines in splice trivia as terminators.
 *
 * <p>The helpers operate on one already-tokenized input unit. Significant indices exclude trivia and EOF and remain in
 * raw-token order. The line-start table is computed once per input frame, while individual recognized lines are created
 * only when their introducer is reached. Work is iterative and polls cancellation every 1,024 inspected tokens.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DirectiveLines {

    /**
     * Number of inspected items between cancellation polls.
     */
    private static final int POLL_MASK = 1023;

    /**
     * Prevents construction of the stateless helper.
     */
    private DirectiveLines() {
    }

    /**
     * Records one recognized directive line and the significant ordinals it consumes.
     *
     * @param line the directive callback value, or {@code null} for a null directive
     * @param firstOrdinal the introducer's significant ordinal
     * @param lastOrdinal the last significant ordinal on the logical line
     * @param nameOrdinal the directive-name ordinal, or {@code -1} for a null directive
     * @param firstArgumentOrdinal the first argument ordinal, possibly one past {@code lastOrdinal}
     * @param lineEnd the offset immediately before the physical line terminator, or the unit length
     * @param resume the offset immediately after the physical line terminator, or the unit length
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Recognized(@Nullable DirectiveLine line,
            int firstOrdinal,
            int lastOrdinal,
            int nameOrdinal,
            int firstArgumentOrdinal,
            int lineEnd,
            int resume) {

        /**
         * Validates ordinal and null-directive invariants.
         *
         * @throws IllegalArgumentException if the ordinal shape or null-directive marker is inconsistent
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Recognized {
            if (firstOrdinal < 0 || lastOrdinal < firstOrdinal) {
                throw new IllegalArgumentException("invalid directive ordinal range");
            }
            if (line == null ? nameOrdinal != -1 : nameOrdinal != firstOrdinal + 1) {
                throw new IllegalArgumentException("directive name ordinal is inconsistent");
            }
            if (firstArgumentOrdinal < firstOrdinal + 1 || firstArgumentOrdinal > lastOrdinal + 1) {
                throw new IllegalArgumentException("invalid first argument ordinal");
            }
            if (lineEnd < 0 || resume < lineEnd) {
                throw new IllegalArgumentException("invalid directive line boundary");
            }
            if (line != null && line.line().end() != lineEnd) {
                throw new IllegalArgumentException("directive line end is inconsistent");
            }
        }

        /**
         * Reports whether the line contains only its introducer.
         *
         * @return {@code true} when no directive name is present
         */
        @Contract(pure = true)
        public boolean isNullDirective() {
            return this.line == null;
        }
    }

    /**
     * Computes logical-line starts for significant tokens.
     *
     * <p>With no configured splice trivia, the lexer-derived newline flag is used directly. Otherwise trivia between
     * adjacent significant tokens is inspected and only a newline in a non-splice kind starts a logical line.
     *
     * @param tokens one immutable unit token buffer
     * @param significant raw indices of non-trivia, non-EOF tokens
     * @param spliceTrivia trivia kinds whose newlines are ignored
     * @param cancellation effective cancellation signal
     * @return a fresh table parallel to {@code significant}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the splice set belongs to another registry
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static boolean[] logicalLineStarts(@NotNull final TokenBuffer tokens,
            @NotNull final int @NotNull [] significant,
            @NotNull final KindSet spliceTrivia,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(significant, "significant");
        Objects.requireNonNull(spliceTrivia, "spliceTrivia");
        Objects.requireNonNull(cancellation, "cancellation");
        if (spliceTrivia.registry() != tokens.vocabulary().registry()) {
            throw new IllegalArgumentException("splice trivia belongs to another registry");
        }
        final boolean[] starts = new boolean[significant.length];
        if (starts.length == 0) {
            return starts;
        }
        starts[0] = true;
        if (spliceTrivia.isEmpty()) {
            for (int ordinal = 1; ordinal < significant.length; ordinal++) {
                poll(cancellation, ordinal);
                starts[ordinal] = (tokens.flags(significant[ordinal]) & TokenFlags.PRECEDED_BY_NEWLINE) != 0;
            }
            return starts;
        }
        for (int ordinal = 1; ordinal < significant.length; ordinal++) {
            poll(cancellation, ordinal);
            final int current = significant[ordinal];
            if ((tokens.flags(current) & TokenFlags.PRECEDED_BY_NEWLINE) == 0) {
                continue;
            }
            final int previous = significant[ordinal - 1];
            starts[ordinal] = containsTerminator(tokens, previous + 1, current, spliceTrivia, cancellation);
        }
        return starts;
    }

    /**
     * Recognizes the logical line beginning at one introducer ordinal.
     *
     * @param tokens one immutable input unit
     * @param significant raw indices of significant non-EOF tokens
     * @param lineStarts logical starts returned by {@link #logicalLineStarts}
     * @param ordinal candidate introducer ordinal
     * @param syntax configured directive syntax
     * @param cancellation effective cancellation signal
     * @return the recognized line, or {@code null} when the candidate is not a directive start
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code ordinal} is outside the significant table
     * @throws IllegalArgumentException if table lengths differ
     */
    @Nullable
    public static Recognized recognize(@NotNull final TokenBuffer tokens,
            @NotNull final int @NotNull [] significant,
            @NotNull final boolean @NotNull [] lineStarts,
            final int ordinal,
            @NotNull final TokenDirectiveSyntax syntax,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(significant, "significant");
        Objects.requireNonNull(lineStarts, "lineStarts");
        Objects.requireNonNull(syntax, "syntax");
        Objects.requireNonNull(cancellation, "cancellation");
        if (significant.length != lineStarts.length) {
            throw new IllegalArgumentException("significant and line-start tables differ in length");
        }
        Objects.checkIndex(ordinal, significant.length);
        if (!lineStarts[ordinal] || tokens.kind(significant[ordinal]) != syntax.introducer()) {
            return null;
        }

        int next = ordinal + 1;
        while (next < significant.length && !lineStarts[next]) {
            poll(cancellation, next);
            next++;
        }
        final int last = next - 1;
        final int lineStart = physicalLineStart(tokens, significant, ordinal, syntax.spliceTrivia(), cancellation);
        final LineEnd end = physicalLineEnd(tokens, significant, last, syntax.spliceTrivia(), cancellation);
        if (last == ordinal) {
            return new Recognized(null, ordinal, last, -1, ordinal + 1, end.end(), end.resume());
        }

        final int nameRaw = significant[ordinal + 1];
        final int firstArgument = Math.min(ordinal + 2, last + 1);
        final int argumentStart = firstArgument <= last ? tokens.start(significant[firstArgument]) : end.end();
        final int argumentEnd = firstArgument <= last ? tokens.end(significant[last]) : end.end();
        final SourceUnit unit = tokens.unit();
        final DirectiveLine line = DirectiveLine.of(
                unit,
                unit.span(lineStart, end.end()),
                unit.span(tokens.start(nameRaw), tokens.end(nameRaw)),
                unit.span(argumentStart, argumentEnd));
        return new Recognized(line, ordinal, last, ordinal + 1, firstArgument, end.end(), end.resume());
    }

    /**
     * Finds whether the raw trivia range contains a non-spliced line terminator.
     *
     * @param tokens token buffer
     * @param from inclusive raw index
     * @param to exclusive raw index
     * @param spliceTrivia ignored trivia kinds
     * @param cancellation cancellation signal
     * @return whether a qualifying terminator occurs
     */
    private static boolean containsTerminator(@NotNull final TokenBuffer tokens,
            final int from,
            final int to,
            @NotNull final KindSet spliceTrivia,
            @NotNull final Cancellation cancellation) {
        for (int raw = from; raw < to; raw++) {
            poll(cancellation, raw);
            if (!spliceTrivia.contains(tokens.kind(raw)) && hasTerminator(tokens.text(raw))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Computes the physical line start before one logical introducer.
     *
     * @param tokens token buffer
     * @param significant significant raw indices
     * @param ordinal introducer ordinal
     * @param spliceTrivia ignored trivia kinds
     * @param cancellation cancellation signal
     * @return physical line-start offset
     */
    private static int physicalLineStart(@NotNull final TokenBuffer tokens,
            @NotNull final int @NotNull [] significant,
            final int ordinal,
            @NotNull final KindSet spliceTrivia,
            @NotNull final Cancellation cancellation) {
        final int firstRaw = ordinal == 0 ? 0 : significant[ordinal - 1] + 1;
        int result = ordinal == 0 ? 0 : tokens.end(significant[ordinal - 1]);
        for (int raw = firstRaw; raw < significant[ordinal]; raw++) {
            poll(cancellation, raw);
            if (spliceTrivia.contains(tokens.kind(raw))) {
                continue;
            }
            final String text = tokens.text(raw);
            for (int offset = 0; offset < text.length(); offset++) {
                final char character = text.charAt(offset);
                if (character == '\r') {
                    if (offset + 1 < text.length() && text.charAt(offset + 1) == '\n') {
                        offset++;
                    }
                    result = tokens.start(raw) + offset + 1;
                } else if (character == '\n') {
                    result = tokens.start(raw) + offset + 1;
                }
            }
        }
        return result;
    }

    /**
     * Computes the first non-spliced terminator after a logical line's final significant token.
     *
     * @param tokens token buffer
     * @param significant significant raw indices
     * @param last final significant ordinal
     * @param spliceTrivia ignored trivia kinds
     * @param cancellation cancellation signal
     * @return line-end and resume offsets
     */
    @NotNull
    private static LineEnd physicalLineEnd(@NotNull final TokenBuffer tokens,
            @NotNull final int @NotNull [] significant,
            final int last,
            @NotNull final KindSet spliceTrivia,
            @NotNull final Cancellation cancellation) {
        final int rawLimit = last + 1 < significant.length ? significant[last + 1] : tokens.size() - 1;
        for (int raw = significant[last] + 1; raw < rawLimit; raw++) {
            poll(cancellation, raw);
            if (spliceTrivia.contains(tokens.kind(raw))) {
                continue;
            }
            final String text = tokens.text(raw);
            for (int offset = 0; offset < text.length(); offset++) {
                final char character = text.charAt(offset);
                if (character == '\r') {
                    final int end = tokens.start(raw) + offset;
                    final int width = end + 1 < tokens.source().length()
                            && tokens.source().charAt(end + 1) == '\n' ? 2 : 1;
                    return new LineEnd(end, end + width);
                }
                if (character == '\n') {
                    final int end = tokens.start(raw) + offset;
                    return new LineEnd(end, end + 1);
                }
            }
        }
        final int length = tokens.source().length();
        return new LineEnd(length, length);
    }

    /**
     * Reports whether text contains CR or LF.
     *
     * @param text trivia spelling
     * @return whether a line terminator occurs
     */
    @Contract(pure = true)
    private static boolean hasTerminator(@NotNull final String text) {
        return text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
    }

    /**
     * Polls at a bounded interval.
     *
     * @param cancellation cancellation signal
     * @param operation inspected-item counter
     */
    private static void poll(@NotNull final Cancellation cancellation, final int operation) {
        if ((operation & POLL_MASK) == 0) {
            cancellation.checkCancelled();
        }
    }

    /**
     * Stores one physical line terminator boundary.
     *
     * @param end offset before the terminator
     * @param resume offset after the terminator
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LineEnd(int end, int resume) {
    }
}
