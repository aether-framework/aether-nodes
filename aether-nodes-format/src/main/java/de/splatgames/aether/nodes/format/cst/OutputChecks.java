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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.format.FormatCodes;
import de.splatgames.aether.nodes.format.internal.CancellationCadence;
import de.splatgames.aether.nodes.format.internal.CommentExcerpt;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Iterator;
import java.util.Objects;

/**
 * Compares reparsed tokens and locates the first unstable output line.
 *
 * <p>Both checks are iterative, deterministic and poll cancellation at the formatter cadence. Token kinds compare by
 * their registered identity semantics and token text compares exactly, while trivia is deliberately ignored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutputChecks {

    /**
     * Description used when one side has no next token.
     */
    @NotNull
    private static final String END_OF_TOKENS = "end of the token sequence";

    /**
     * Prevents construction of the stateless verification container.
     */
    private OutputChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the first token-sequence mismatch between an input and reparsed tree.
     *
     * @param oldTree original input tree
     * @param newTree tree reparsed from formatted output
     * @param inputLength complete original input length used when the old sequence ends
     * @param cancellation token checked before and during comparison
     * @return one {@code AN0905} problem, or {@code null} when kind and text sequences match
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Nullable
    static SyntaxProblem tokensChanged(@NotNull final SyntaxTree oldTree, @NotNull final SyntaxTree newTree,
                                       final int inputLength, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(oldTree, "oldTree");
        Objects.requireNonNull(newTree, "newTree");
        Objects.requireNonNull(cancellation, "cancellation");
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final Iterator<SyntaxToken> oldTokens = oldTree.root().descendantTokens().iterator();
        final Iterator<SyntaxToken> newTokens = newTree.root().descendantTokens().iterator();
        while (oldTokens.hasNext() || newTokens.hasNext()) {
            cadence.step();
            final SyntaxToken oldToken = oldTokens.hasNext() ? oldTokens.next() : null;
            final SyntaxToken newToken = newTokens.hasNext() ? newTokens.next() : null;
            if (oldToken != null && newToken != null
                    && oldToken.kind().equals(newToken.kind()) && oldToken.text().equals(newToken.text())) {
                continue;
            }
            final int offset = oldToken == null ? inputLength : oldToken.range().start();
            final TextRange range = oldToken == null ? TextRange.empty(inputLength) : oldToken.range();
            final String expected = oldToken == null ? END_OF_TOKENS : describe(oldToken);
            final String found = newToken == null ? END_OF_TOKENS : describe(newToken);
            return new SyntaxProblem(
                    FormatCodes.TOKENS_CHANGED,
                    range,
                    FormatCodes.TOKENS_CHANGED.template()
                            .bind(
                                    Arg.number("offset", offset),
                                    Arg.text("expected", expected),
                                    Arg.text("found", found))
                            .toPlainString());
        }
        return null;
    }

    /**
     * Builds the instability problem for two known-different formatter outputs.
     *
     * @param text first formatted output
     * @param again output obtained by formatting the reparsed tree
     * @param inputLength complete original input length used by the problem range
     * @param cancellation token checked before and during the difference scan
     * @return one {@code AN0904} problem over the complete input
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if both texts are equal
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static SyntaxProblem notIdempotent(@NotNull final String text, @NotNull final String again,
                                       final int inputLength, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(again, "again");
        Objects.requireNonNull(cancellation, "cancellation");
        if (text.equals(again)) {
            throw new IllegalArgumentException("idempotence problem requires different texts");
        }
        final CancellationCadence cadence = new CancellationCadence(cancellation);
        cadence.start();
        final int limit = Math.min(text.length(), again.length());
        int difference = 0;
        while (difference < limit && text.charAt(difference) == again.charAt(difference)) {
            cadence.step();
            difference++;
        }
        int line = 1;
        int index = 0;
        while (index < difference) {
            cadence.step();
            final char unit = text.charAt(index);
            if (unit == '\r') {
                if (index + 1 < difference && text.charAt(index + 1) == '\n') {
                    cadence.step();
                    index += 2;
                    line++;
                    continue;
                }
                if (index + 1 == difference
                        && difference < text.length() && text.charAt(difference) == '\n') {
                    index++;
                    continue;
                }
                line++;
            } else if (unit == '\n') {
                line++;
            }
            index++;
        }
        return new SyntaxProblem(
                FormatCodes.NOT_IDEMPOTENT,
                TextRange.of(0, inputLength),
                FormatCodes.NOT_IDEMPOTENT.template().bind(Arg.number("line", line)).toPlainString());
    }

    /**
     * Returns a bounded token description for a verification diagnostic.
     *
     * @param token token to describe
     * @return display text alone when sufficient, otherwise display plus an escaped spelling
     */
    @NotNull
    private static String describe(@NotNull final SyntaxToken token) {
        final String display = token.kind().display();
        final String text = token.text();
        if (text.isEmpty() || display.equals("`" + text + "`")) {
            return display;
        }
        return display + " `" + CommentExcerpt.of(text) + "`";
    }
}
