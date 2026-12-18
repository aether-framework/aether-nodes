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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.nodes.tree.internal.StringEscapes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Verifies lossless syntax-tree text, token boundaries and deterministic reparsing as problem values.
 *
 * <p>An empty returned list means that every selected check passed. Verification never turns a problem into a
 * diagnostic and never throws for a malformed tree. Exceptions are reserved for null arguments, a token buffer with
 * shifted coordinates, cancellation and exceptions propagated from a reparse function.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=verifyLossless :
 * final TokenBuffer tokens = tokens("a + b");
 * final SyntaxTree tree = events(tokens).replay(GreenTreeSink.builder(tokens).build());
 * final List<SyntaxProblem> problems = SyntaxVerifier.verify(tree, tokens);
 * return problems.size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Checks</h2>
 * {@link #verify(SyntaxTree, TokenBuffer)} compares exact text ({@code AN0301}), significant-token ranges
 * ({@code AN0302}) and boundaries that split a surrogate pair ({@code AN0304}). It reports at most the first failure
 * of each check and returns them in code order. {@link #verifyText(SyntaxTree, String)} performs only the exact-text
 * check. {@link #verifyReparse(SyntaxTree, Function)} compares the green tree with a fresh parse of its complete text
 * and reports at most one {@code AN0303} problem.
 *
 * <h2>Performance</h2>
 * Buffer-backed verification takes linear time in tree tokens, trivia pieces and raw tokens with constant auxiliary
 * storage. It never materializes complete tree text. Reparse verification necessarily materializes the text once,
 * invokes the supplied parser once and compares both green trees iteratively with storage proportional to depth.
 * Excerpts are bounded to 16 UTF-16 units for text differences and 32 units for reparse differences.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe when their immutable inputs and the caller-supplied parser support the
 * caller's concurrency model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxProblem
 * @see SyntaxCodes
 */
public final class SyntaxVerifier {

    /**
     * Number of visited values between cooperative cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Maximum text excerpt length for {@code AN0301}.
     */
    private static final int TEXT_EXCERPT_LIMIT = 16;

    /**
     * Maximum token or trivia text length rendered for {@code AN0303}.
     */
    private static final int REPARSE_EXCERPT_LIMIT = 32;

    /**
     * Prevents instantiation of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private SyntaxVerifier() {
        throw new AssertionError("no instances");
    }

    /**
     * Verifies exact text, raw-token boundaries and surrogate-pair boundaries without cancellation checks.
     *
     * @param tree the syntax tree to inspect
     * @param tokens the original whole-file raw-token buffer
     * @return a new unmodifiable problem list in code order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code tokens.startOffset()} is not zero
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static @Unmodifiable List<SyntaxProblem> verify(@NotNull final SyntaxTree tree,
            @NotNull final TokenBuffer tokens) {
        return verify(tree, tokens, Cancellation.NONE);
    }

    /**
     * Verifies exact text, raw-token boundaries and surrogate-pair boundaries with bounded cancellation polling.
     *
     * <p>The pass reports at most one problem for each of {@code AN0301}, {@code AN0302} and {@code AN0304}, in that
     * order. Glued tree tokens may cover adjacent significant raw tokens but may not swallow trivia.
     *
     * @param tree the syntax tree to inspect
     * @param tokens the original whole-file raw-token buffer
     * @param cancellation the source checked every 1,024 visited tree or raw values
     * @return a new unmodifiable problem list in code order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code tokens.startOffset()} is not zero
     * @throws CancelledException if cancellation is requested at a polling boundary
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static @Unmodifiable List<SyntaxProblem> verify(@NotNull final SyntaxTree tree,
            @NotNull final TokenBuffer tokens,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        requireWholeFile(tokens);

        final VerificationCounter counter = new VerificationCounter(cancellation);
        final String expected = tokens.source().asString();
        final TextCheck text = new TextCheck(expected, tokens.endOffset());
        final BoundaryCheck boundary = new BoundaryCheck(tokens, counter);
        final SurrogateCheck surrogate = new SurrogateCheck();

        for (final SyntaxToken token : tree.root().descendantTokens()) {
            counter.step();
            boundary.accept(token);
            for (final GreenTrivia trivia : token.green().leadingTrivia()) {
                counter.step();
                acceptChunk(trivia.text(), text, surrogate);
            }
            acceptChunk(token.green().tokenText(), text, surrogate);
            for (final GreenTrivia trivia : token.green().trailingTrivia()) {
                counter.step();
                acceptChunk(trivia.text(), text, surrogate);
            }
        }
        boundary.finish(text.position());

        final List<SyntaxProblem> problems = new ArrayList<>(3);
        final SyntaxProblem textProblem = text.problem();
        if (textProblem != null) {
            problems.add(textProblem);
        }
        final SyntaxProblem boundaryProblem = boundary.problem();
        if (boundaryProblem != null) {
            problems.add(boundaryProblem);
        }
        final SyntaxProblem surrogateProblem = surrogate.problem();
        if (surrogateProblem != null) {
            problems.add(surrogateProblem);
        }
        return Collections.unmodifiableList(problems);
    }

    /**
     * Verifies exact tree text against an application-supplied string without cancellation checks.
     *
     * <p>Token-boundary and surrogate-pair checks require a token buffer and are performed only by {@link #verify}.
     *
     * @param tree the syntax tree to inspect
     * @param expectedText the exact expected UTF-16 text
     * @return an empty list or one {@code AN0301} problem
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static @Unmodifiable List<SyntaxProblem> verifyText(@NotNull final SyntaxTree tree,
            @NotNull final String expectedText) {
        return verifyText(tree, expectedText, Cancellation.NONE);
    }

    /**
     * Verifies exact tree text against an application-supplied string with bounded cancellation polling.
     *
     * <p>Token-boundary and surrogate-pair checks require a token buffer and are performed only by {@link #verify}.
     *
     * @param tree the syntax tree to inspect
     * @param expectedText the exact expected UTF-16 text
     * @param cancellation the source checked every 1,024 visited tokens and trivia pieces
     * @return an empty list or one {@code AN0301} problem
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is requested at a polling boundary
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static @Unmodifiable List<SyntaxProblem> verifyText(@NotNull final SyntaxTree tree,
            @NotNull final String expectedText,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(expectedText, "expectedText");
        Objects.requireNonNull(cancellation, "cancellation");
        final VerificationCounter counter = new VerificationCounter(cancellation);
        final TextCheck text = new TextCheck(expectedText, expectedText.length());
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            counter.step();
            for (final GreenTrivia trivia : token.green().leadingTrivia()) {
                counter.step();
                text.accept(trivia.text());
            }
            text.accept(token.green().tokenText());
            for (final GreenTrivia trivia : token.green().trailingTrivia()) {
                counter.step();
                text.accept(trivia.text());
            }
        }
        return result(text.problem());
    }

    /**
     * Reparses complete tree text and compares green structure without cancellation checks.
     *
     * @param tree the edited syntax tree to inspect
     * @param parser the function producing a fresh tree from exact complete text
     * @return an empty list or one {@code AN0303} problem at the first preorder mismatch
     * @throws NullPointerException if an argument is {@code null} or the parser returns {@code null}
     * @throws RuntimeException if the parser throws; the same exception propagates unchanged
     */
    @NotNull
    @Contract("_, _ -> new")
    public static @Unmodifiable List<SyntaxProblem> verifyReparse(@NotNull final SyntaxTree tree,
            @NotNull final Function<? super String, ? extends SyntaxTree> parser) {
        return verifyReparse(tree, parser, Cancellation.NONE);
    }

    /**
     * Reparses complete tree text and compares green structure with bounded cancellation polling.
     *
     * <p>The method materializes {@link SyntaxTree#text()} once and invokes {@code parser} exactly once. Comparison is
     * iterative and deterministic: category, kind, token text, leading trivia, trailing trivia and child count are
     * compared in that order before children are visited from left to right. Mismatch paths use concise kind names,
     * while expected and found descriptions use qualified kind names to distinguish different namespaces.
     *
     * @param tree the edited syntax tree to inspect
     * @param parser the function producing a fresh tree from exact complete text
     * @param cancellation the source checked every 1,024 compared element pairs
     * @return an empty list or one {@code AN0303} problem at the first preorder mismatch
     * @throws NullPointerException if an argument is {@code null} or the parser returns {@code null}
     * @throws CancelledException if cancellation is requested at a polling boundary
     * @throws RuntimeException if the parser throws; the same exception propagates unchanged
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static @Unmodifiable List<SyntaxProblem> verifyReparse(@NotNull final SyntaxTree tree,
            @NotNull final Function<? super String, ? extends SyntaxTree> parser,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(parser, "parser");
        Objects.requireNonNull(cancellation, "cancellation");
        final String text = tree.text();
        final SyntaxTree fresh = Objects.requireNonNull(
                parser.apply(text), "parser returned null for the tree's text");
        final VerificationCounter counter = new VerificationCounter(cancellation);
        final ArrayDeque<NodeFrame> frames = new ArrayDeque<>();
        final GreenNode originalRoot = tree.green();
        final GreenNode freshRoot = fresh.green();

        counter.step();
        final Difference rootDifference = difference(originalRoot, freshRoot);
        if (rootDifference != null) {
            return result(reparseProblem(
                    originalRoot.kind().name(), originalRoot, 0, rootDifference));
        }
        if (originalRoot == freshRoot) {
            return result(null);
        }
        frames.addLast(new NodeFrame(originalRoot, freshRoot, -1, 0, 0));
        while (!frames.isEmpty()) {
            final NodeFrame frame = frames.peekLast();
            if (!frame.hasNext()) {
                frames.removeLast();
                continue;
            }
            final ChildPair pair = frame.next();
            counter.step();
            final Difference found = difference(pair.original(), pair.reparsed());
            if (found != null) {
                final String path = path(frames, pair.original(), pair.index());
                return result(reparseProblem(path, pair.original(), pair.originalOffset(), found));
            }
            if (pair.original() != pair.reparsed()
                    && pair.original() instanceof GreenNode originalNode
                    && pair.reparsed() instanceof GreenNode reparsedNode) {
                frames.addLast(new NodeFrame(
                        originalNode, reparsedNode, pair.index(), pair.originalOffset(), pair.reparsedOffset()));
            }
        }
        return result(null);
    }

    /**
     * Creates a fresh unmodifiable result around an optional single problem.
     *
     * @param problem the only problem, or {@code null} for success
     * @return a new unmodifiable result list
     */
    @NotNull
    private static @Unmodifiable List<SyntaxProblem> result(@Nullable final SyntaxProblem problem) {
        final List<SyntaxProblem> result = new ArrayList<>(1);
        if (problem != null) {
            result.add(problem);
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Sends one non-empty or empty text chunk to all active fused checks.
     *
     * @param chunk exact green text in document order
     * @param text the exact-text state
     * @param surrogate the surrogate-boundary state
     */
    private static void acceptChunk(@NotNull final String chunk, @NotNull final TextCheck text,
                                    @NotNull final SurrogateCheck surrogate) {
        surrogate.accept(chunk, text.position());
        text.accept(chunk);
    }

    /**
     * Creates a fully rendered immutable problem.
     *
     * @param code the invariant code
     * @param range the tree-coordinate range
     * @param arguments the complete template arguments
     * @return the completed problem value
     */
    @NotNull
    private static SyntaxProblem problem(@NotNull final SyntaxCodes code, @NotNull final TextRange range,
                                         @NotNull final Arg... arguments) {
        final String message = code.template().bind(arguments).toPlainString();
        return new SyntaxProblem(code, range, message);
    }

    /**
     * Creates one exact-text mismatch from bounded expected and found excerpts.
     *
     * @param offset the first differing tree coordinate
     * @param expected the escaped expected excerpt
     * @param found the escaped tree excerpt
     * @return the {@code AN0301} problem
     */
    @NotNull
    private static SyntaxProblem textProblem(final int offset, @NotNull final String expected,
                                             @NotNull final String found) {
        return problem(
                SyntaxCodes.LOSSLESS_MISMATCH,
                TextRange.empty(offset),
                Arg.number("offset", offset),
                Arg.code("expected", expected),
                Arg.code("found", found));
    }

    /**
     * Creates one token-boundary problem with explicitly rendered numeric ranges.
     *
     * @param index the raw buffer index, or the buffer size when absent
     * @param kind the relevant raw or tree token kind
     * @param treeRange the tree range spelling or {@code absent}
     * @param bufferRange the buffer range spelling or {@code absent}
     * @param range the tree-coordinate problem range
     * @return the {@code AN0302} problem
     */
    @NotNull
    private static SyntaxProblem boundaryProblem(final int index,
            @NotNull final SyntaxKind kind,
            @NotNull final String treeRange,
            @NotNull final String bufferRange,
            @NotNull final TextRange range) {
        return problem(
                SyntaxCodes.TOKEN_BOUNDARY_MISMATCH,
                range,
                Arg.number("index", index),
                Arg.symbol("kind", kind.qualifiedName()),
                Arg.code("treeRange", treeRange),
                Arg.code("bufferRange", bufferRange));
    }

    /**
     * Creates one deterministic reparse mismatch problem.
     *
     * @param path the root-based mismatch path
     * @param original the mismatching original green element
     * @param offset the original element's full start
     * @param difference the fixed-form expected and found descriptions
     * @return the {@code AN0303} problem
     */
    @NotNull
    private static SyntaxProblem reparseProblem(@NotNull final String path,
            @NotNull final GreenElement original,
            final int offset,
            @NotNull final Difference difference) {
        final int end = Math.addExact(offset, original.textLength());
        final TextRange range = difference.emptyAtEnd()
                ? TextRange.empty(end)
                : TextRange.of(offset, end);
        return problem(
                SyntaxCodes.REPARSE_MISMATCH,
                range,
                Arg.path("path", path),
                Arg.code("expected", difference.expected()),
                Arg.code("found", difference.found()));
    }

    /**
     * Returns the first fixed-form difference between two elements, or {@code null} when their local shape matches.
     *
     * @param original the original element
     * @param reparsed the fresh element
     * @return the local difference, or {@code null}
     */
    @Nullable
    private static Difference difference(@NotNull final GreenElement original,
                                         @NotNull final GreenElement reparsed) {
        if (original == reparsed) {
            return null;
        }
        if (original instanceof GreenNode originalNode) {
            if (!(reparsed instanceof GreenNode reparsedNode)) {
                return new Difference(describeCategory(original), describeCategory(reparsed));
            }
            if (originalNode.kind() != reparsedNode.kind()) {
                return new Difference(originalNode.kind().qualifiedName(), reparsedNode.kind().qualifiedName());
            }
            if (originalNode.childCount() != reparsedNode.childCount()) {
                return new Difference(
                        describeChildren(originalNode.kind(), originalNode.childCount()),
                        describeChildren(reparsedNode.kind(), reparsedNode.childCount()),
                        true);
            }
            return null;
        }
        final GreenToken originalToken = (GreenToken) original;
        if (!(reparsed instanceof GreenToken reparsedToken)) {
            return new Difference(describeCategory(original), describeCategory(reparsed));
        }
        if (originalToken.kind() != reparsedToken.kind()) {
            return new Difference(originalToken.kind().qualifiedName(), reparsedToken.kind().qualifiedName());
        }
        if (!originalToken.tokenText().equals(reparsedToken.tokenText())) {
            return new Difference(describeToken(originalToken), describeToken(reparsedToken));
        }
        final Difference leading = triviaDifference(
                "leading", originalToken.leadingTrivia(), reparsedToken.leadingTrivia());
        if (leading != null) {
            return leading;
        }
        return triviaDifference("trailing", originalToken.trailingTrivia(), reparsedToken.trailingTrivia());
    }

    /**
     * Compares one trivia side in count-then-piece order.
     *
     * @param side {@code leading} or {@code trailing}
     * @param original the original pieces
     * @param reparsed the fresh pieces
     * @return the first fixed-form difference, or {@code null}
     */
    @Nullable
    private static Difference triviaDifference(@NotNull final String side,
            @NotNull final List<GreenTrivia> original,
            @NotNull final List<GreenTrivia> reparsed) {
        if (original.size() != reparsed.size()) {
            return new Difference(
                    describeTriviaCount(side, original.size()),
                    describeTriviaCount(side, reparsed.size()));
        }
        for (int index = 0; index < original.size(); index++) {
            final GreenTrivia left = original.get(index);
            final GreenTrivia right = reparsed.get(index);
            if (left.kind() != right.kind() || !left.text().equals(right.text())) {
                return new Difference(
                        describeTrivia(side, index, left),
                        describeTrivia(side, index, right));
            }
        }
        return null;
    }

    /**
     * Describes an element category and kind.
     *
     * @param element the element to describe
     * @return {@code node QUALIFIED_KIND} or {@code token QUALIFIED_KIND}
     */
    @NotNull
    private static String describeCategory(@NotNull final GreenElement element) {
        return (element instanceof GreenNode ? "node " : "token ") + element.kind().qualifiedName();
    }

    /**
     * Describes one node's direct-child count with correct singular grammar.
     *
     * @param kind the node kind
     * @param count the direct-child count
     * @return a fixed-form qualified-kind and child-count description
     */
    @NotNull
    private static String describeChildren(@NotNull final SyntaxKind kind, final int count) {
        return kind.qualifiedName() + " with " + count + (count == 1 ? " child" : " children");
    }

    /**
     * Describes exact token text with bounded escaping.
     *
     * @param token the token to describe
     * @return a fixed-form qualified-kind and quoted-text description
     */
    @NotNull
    private static String describeToken(@NotNull final GreenToken token) {
        return token.kind().qualifiedName() + " \"" + boundedEscape(token.tokenText(), REPARSE_EXCERPT_LIMIT) + "\"";
    }

    /**
     * Describes one trivia-side piece count with correct singular grammar.
     *
     * @param side {@code leading} or {@code trailing}
     * @param count the piece count
     * @return a fixed-form count description
     */
    @NotNull
    private static String describeTriviaCount(@NotNull final String side, final int count) {
        return count + " " + side + (count == 1 ? " trivia piece" : " trivia pieces");
    }

    /**
     * Describes one trivia piece with bounded escaped text.
     *
     * @param side {@code leading} or {@code trailing}
     * @param index the zero-based piece index
     * @param trivia the piece to describe
     * @return a fixed-form qualified-kind piece description
     */
    @NotNull
    private static String describeTrivia(@NotNull final String side, final int index,
                                         @NotNull final GreenTrivia trivia) {
        return side + " trivia " + index + " " + trivia.kind().qualifiedName() + " \""
                + boundedEscape(trivia.text(), REPARSE_EXCERPT_LIMIT) + "\"";
    }

    /**
     * Escapes at most a fixed number of UTF-16 units and marks truncation.
     *
     * @param text the exact text
     * @param limit the positive UTF-16 limit
     * @return bounded deterministic escaped text
     */
    @NotNull
    private static String boundedEscape(@NotNull final String text, final int limit) {
        final int end = Math.min(text.length(), limit);
        final String escaped = StringEscapes.escape(text.substring(0, end));
        return end < text.length() ? escaped + "..." : escaped;
    }

    /**
     * Builds the root-to-element kind path only after a mismatch is found.
     *
     * @param frames matching ancestor frames from root through parent
     * @param element the mismatching original element
     * @param index the element's index in its parent
     * @return the deterministic path using concise kind names
     */
    @NotNull
    private static String path(@NotNull final ArrayDeque<NodeFrame> frames,
                               @NotNull final GreenElement element, final int index) {
        final StringBuilder result = new StringBuilder();
        boolean root = true;
        for (final NodeFrame frame : frames) {
            if (root) {
                result.append(frame.original().kind().name());
                root = false;
            } else {
                result.append('/').append(frame.original().kind().name())
                        .append('[').append(frame.indexInParent()).append(']');
            }
        }
        result.append('/').append(element.kind().name()).append('[').append(index).append(']');
        return result.toString();
    }

    /**
     * Renders one half-open range without relying on a record's debugger form.
     *
     * @param range the range to render
     * @return {@code start..end}
     */
    @NotNull
    private static String range(@NotNull final TextRange range) {
        return range.start() + ".." + range.end();
    }

    /**
     * Enforces the whole-file coordinate contract shared with the green-tree sink.
     *
     * @param tokens the candidate buffer
     * @throws IllegalArgumentException if the covered range does not begin at zero
     */
    private static void requireWholeFile(@NotNull final TokenBuffer tokens) {
        if (tokens.startOffset() != 0) {
            throw new IllegalArgumentException("a lossless tree needs a token buffer that starts at offset 0, found "
                    + "startOffset " + tokens.startOffset());
        }
    }

    /**
     * Tracks exact-text comparison and captures only the first bounded found excerpt.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextCheck {

        /**
         * Expected backing string, possibly longer than the compared prefix.
         */
        @NotNull
        private final String expected;

        /**
         * Exclusive expected prefix end.
         */
        private final int expectedLength;

        /**
         * First mismatch offset, or {@code -1} while text still matches.
         */
        private int mismatch = -1;

        /**
         * Bounded raw tree text beginning at the mismatch.
         */
        @NotNull
        private final StringBuilder found = new StringBuilder(TEXT_EXCERPT_LIMIT);

        /**
         * Current tree-text offset.
         */
        private int position;

        /**
         * Creates one forward exact-text state.
         *
         * @param expected the expected backing string
         * @param expectedLength the exclusive expected prefix end
         */
        TextCheck(@NotNull final String expected, final int expectedLength) {
            this.expected = expected;
            this.expectedLength = expectedLength;
        }

        /**
         * Compares one exact chunk and captures found text after the first mismatch.
         *
         * @param chunk the next tree-text chunk
         */
        void accept(@NotNull final String chunk) {
            int captureFrom = 0;
            if (this.mismatch < 0) {
                final int available = Math.max(0, this.expectedLength - this.position);
                final int comparable = Math.min(chunk.length(), available);
                int different = -1;
                for (int index = 0; index < comparable; index++) {
                    if (this.expected.charAt(this.position + index) != chunk.charAt(index)) {
                        different = index;
                        break;
                    }
                }
                if (different >= 0) {
                    this.mismatch = this.position + different;
                    captureFrom = different;
                } else if (comparable < chunk.length()) {
                    this.mismatch = this.position + comparable;
                    captureFrom = comparable;
                } else {
                    captureFrom = chunk.length();
                }
            }
            if (this.mismatch >= 0 && this.found.length() < TEXT_EXCERPT_LIMIT && captureFrom < chunk.length()) {
                final int remaining = TEXT_EXCERPT_LIMIT - this.found.length();
                final int end = Math.min(chunk.length(), captureFrom + remaining);
                this.found.append(chunk, captureFrom, end);
            }
            this.position = Math.addExact(this.position, chunk.length());
        }

        /**
         * Returns the current tree-text position before the next chunk.
         *
         * @return the non-negative UTF-16 offset
         */
        int position() {
            return this.position;
        }

        /**
         * Completes length comparison and returns the first exact-text problem.
         *
         * @return the problem, or {@code null} when text is identical
         */
        @Nullable
        SyntaxProblem problem() {
            if (this.mismatch < 0 && this.position != this.expectedLength) {
                this.mismatch = Math.min(this.position, this.expectedLength);
            }
            if (this.mismatch < 0) {
                return null;
            }
            final int expectedEnd = Math.min(this.expectedLength, this.mismatch + TEXT_EXCERPT_LIMIT);
            final String expectedExcerpt = StringEscapes.escape(
                    this.expected.substring(this.mismatch, expectedEnd));
            final String foundExcerpt = StringEscapes.escape(this.found);
            return textProblem(this.mismatch, expectedExcerpt, foundExcerpt);
        }
    }

    /**
     * Tracks the raw-token cursor for one first-failure token-boundary check.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BoundaryCheck {

        /**
         * Raw token buffer being matched.
         */
        @NotNull
        private final TokenBuffer tokens;

        /**
         * Shared cancellation counter for raw-token work.
         */
        @NotNull
        private final VerificationCounter counter;

        /**
         * Next raw index considered by the two-pointer walk.
         */
        private int cursor;

        /**
         * First mismatch, or {@code null} while the check remains active.
         */
        @Nullable
        private SyntaxProblem problem;

        /**
         * Creates one active boundary checker at raw index zero.
         *
         * @param tokens the original token buffer
         * @param counter the fused pass cancellation counter
         */
        BoundaryCheck(@NotNull final TokenBuffer tokens, @NotNull final VerificationCounter counter) {
            this.tokens = tokens;
            this.counter = counter;
        }

        /**
         * Matches one tree token against one or more adjacent significant raw tokens.
         *
         * @param token the next tree token in document order
         */
        void accept(@NotNull final SyntaxToken token) {
            if (this.problem != null) {
                return;
            }
            this.skipTrivia();
            if (this.cursor >= this.tokens.size()) {
                this.problem = boundaryProblem(
                        this.tokens.size(), token.kind(), range(token.range()), "absent", token.range());
                return;
            }
            final int first = this.cursor;
            int last = first;
            final TextRange treeRange = token.range();
            if (this.tokens.start(first) != treeRange.start()) {
                this.problem = this.problem(token, first, last);
                return;
            }
            while (this.tokens.end(last) < treeRange.end()) {
                final int candidate = last + 1;
                if (candidate >= this.tokens.size() || this.tokens.isTrivia(candidate)
                        || this.tokens.start(candidate) != this.tokens.end(last)) {
                    this.problem = this.problem(token, first, last);
                    return;
                }
                last = candidate;
                this.counter.step();
            }
            if (this.tokens.end(last) != treeRange.end()) {
                this.problem = this.problem(token, first, last);
                return;
            }
            this.cursor = last + 1;
            this.counter.step();
        }

        /**
         * Reports a significant raw token remaining after the tree-token walk.
         *
         * @param treeEnd the complete tree-text end used for an empty problem range
         */
        void finish(final int treeEnd) {
            if (this.problem != null) {
                return;
            }
            this.skipTrivia();
            if (this.cursor < this.tokens.size()) {
                final TextRange bufferRange = TextRange.of(
                        this.tokens.start(this.cursor), this.tokens.end(this.cursor));
                this.problem = boundaryProblem(
                        this.cursor,
                        this.tokens.kind(this.cursor),
                        "absent",
                        range(bufferRange),
                        TextRange.empty(treeEnd));
            }
        }

        /**
         * Returns the first boundary problem.
         *
         * @return the problem, or {@code null} when every boundary matched
         */
        @Nullable
        SyntaxProblem problem() {
            return this.problem;
        }

        /**
         * Skips raw trivia while keeping cancellation work bounded.
         */
        private void skipTrivia() {
            while (this.cursor < this.tokens.size() && this.tokens.isTrivia(this.cursor)) {
                this.cursor++;
                this.counter.step();
            }
        }

        /**
         * Creates a mismatch for the current tree token and matched raw prefix.
         *
         * @param token the tree token
         * @param first the first raw significant index
         * @param last the last matched raw significant index
         * @return the completed problem
         */
        @NotNull
        private SyntaxProblem problem(@NotNull final SyntaxToken token, final int first, final int last) {
            final TextRange bufferRange = TextRange.of(this.tokens.start(first), this.tokens.end(last));
            return boundaryProblem(
                    first,
                    this.tokens.kind(first),
                    range(token.range()),
                    range(bufferRange),
                    token.range());
        }
    }

    /**
     * Tracks adjacent non-empty chunks to detect a surrogate pair split by a green boundary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SurrogateCheck {

        /**
         * Last UTF-16 unit of the previous non-empty chunk.
         */
        private char previous;

        /**
         * Whether a preceding non-empty chunk exists.
         */
        private boolean hasPrevious;

        /**
         * First split-surrogate problem, or {@code null}.
         */
        @Nullable
        private SyntaxProblem problem;

        /**
         * Checks the boundary before one chunk and remembers its final unit.
         *
         * @param chunk the next exact tree-text chunk
         * @param offset the chunk's tree-text start
         */
        void accept(@NotNull final String chunk, final int offset) {
            if (chunk.isEmpty()) {
                return;
            }
            if (this.problem == null && this.hasPrevious && Character.isHighSurrogate(this.previous)
                    && Character.isLowSurrogate(chunk.charAt(0))) {
                this.problem = SyntaxVerifier.problem(
                        SyntaxCodes.SPLIT_SURROGATE,
                        TextRange.empty(offset),
                        Arg.number("offset", offset));
            }
            this.previous = chunk.charAt(chunk.length() - 1);
            this.hasPrevious = true;
        }

        /**
         * Returns the first surrogate-boundary problem.
         *
         * @return the problem, or {@code null}
         */
        @Nullable
        SyntaxProblem problem() {
            return this.problem;
        }
    }

    /**
     * Polls one cancellation source at a fixed visited-value interval.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class VerificationCounter {

        /**
         * Cancellation source delegated to at boundaries.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Number of values visited since construction.
         */
        private long visited;

        /**
         * Next visited count that triggers a poll.
         */
        private long nextCheck = CANCELLATION_INTERVAL;

        /**
         * Creates a counter without an eager cancellation check.
         *
         * @param cancellation the source to poll
         */
        VerificationCounter(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Records one visited value and polls when the next boundary is reached.
         *
         * @throws CancelledException if cancellation is requested
         */
        void step() {
            this.visited++;
            if (this.visited >= this.nextCheck) {
                this.cancellation.checkCancelled();
                this.nextCheck = this.visited + CANCELLATION_INTERVAL;
            }
        }
    }

    /**
     * Stores one matching node pair and iterative child offsets for preorder comparison.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NodeFrame {

        /**
         * Original node.
         */
        @NotNull
        private final GreenNode original;

        /**
         * Freshly reparsed node.
         */
        @NotNull
        private final GreenNode reparsed;

        /**
         * Original node index in its parent, or {@code -1} for the root.
         */
        private final int indexInParent;

        /**
         * Next child index to compare.
         */
        private int nextChild;

        /**
         * Full start of the next original child.
         */
        private int originalOffset;

        /**
         * Full start of the next reparsed child.
         */
        private int reparsedOffset;

        /**
         * Creates a frame over locally matching node shape.
         *
         * @param original the original node
         * @param reparsed the fresh node
         * @param indexInParent the original index in its parent
         * @param originalOffset the node's original full start
         * @param reparsedOffset the node's fresh full start
         */
        NodeFrame(@NotNull final GreenNode original, @NotNull final GreenNode reparsed,
                  final int indexInParent, final int originalOffset, final int reparsedOffset) {
            this.original = original;
            this.reparsed = reparsed;
            this.indexInParent = indexInParent;
            this.originalOffset = originalOffset;
            this.reparsedOffset = reparsedOffset;
        }

        /**
         * Returns the original node for path construction.
         *
         * @return the original node
         */
        @NotNull
        GreenNode original() {
            return this.original;
        }

        /**
         * Returns the original parent index for path construction.
         *
         * @return the index, or {@code -1} for the root
         */
        int indexInParent() {
            return this.indexInParent;
        }

        /**
         * Reports whether another paired child remains.
         *
         * @return {@code true} until every child has been returned
         */
        boolean hasNext() {
            return this.nextChild < this.original.childCount();
        }

        /**
         * Returns the next child pair and advances both independent full offsets.
         *
         * @return the next preorder child pair
         */
        @NotNull
        ChildPair next() {
            final int index = this.nextChild++;
            final GreenElement originalChild = this.original.child(index);
            final GreenElement reparsedChild = this.reparsed.child(index);
            final ChildPair result = new ChildPair(
                    originalChild, reparsedChild, index, this.originalOffset, this.reparsedOffset);
            this.originalOffset = Math.addExact(this.originalOffset, originalChild.textLength());
            this.reparsedOffset = Math.addExact(this.reparsedOffset, reparsedChild.textLength());
            return result;
        }
    }

    /**
     * Carries one child pair and both tree-local offsets without keying by either element.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChildPair {

        /**
         * Original child.
         */
        @NotNull
        private final GreenElement original;

        /**
         * Fresh child.
         */
        @NotNull
        private final GreenElement reparsed;

        /**
         * Child index in the locally equal-sized parents.
         */
        private final int index;

        /**
         * Original child's full start.
         */
        private final int originalOffset;

        /**
         * Fresh child's full start.
         */
        private final int reparsedOffset;

        /**
         * Creates one transient child-pair value.
         *
         * @param original the original child
         * @param reparsed the fresh child
         * @param index the child index
         * @param originalOffset the original full start
         * @param reparsedOffset the fresh full start
         */
        ChildPair(@NotNull final GreenElement original, @NotNull final GreenElement reparsed, final int index,
                  final int originalOffset, final int reparsedOffset) {
            this.original = original;
            this.reparsed = reparsed;
            this.index = index;
            this.originalOffset = originalOffset;
            this.reparsedOffset = reparsedOffset;
        }

        /**
         * Returns the original child.
         *
         * @return the original child
         */
        @NotNull
        GreenElement original() {
            return this.original;
        }

        /**
         * Returns the fresh child.
         *
         * @return the fresh child
         */
        @NotNull
        GreenElement reparsed() {
            return this.reparsed;
        }

        /**
         * Returns the common child index.
         *
         * @return the common child index
         */
        int index() {
            return this.index;
        }

        /**
         * Returns the original child's full start.
         *
         * @return the original full start
         */
        int originalOffset() {
            return this.originalOffset;
        }

        /**
         * Returns the fresh child's full start.
         *
         * @return the fresh full start
         */
        int reparsedOffset() {
            return this.reparsedOffset;
        }
    }

    /**
     * Carries fixed-form expected and found descriptions for one local reparse mismatch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Difference {

        /**
         * Original-tree description.
         */
        @NotNull
        private final String expected;

        /**
         * Fresh-tree description.
         */
        @NotNull
        private final String found;

        /**
         * Whether the mismatch denotes a missing child at the original parent's end.
         */
        private final boolean emptyAtEnd;

        /**
         * Creates one mismatch description pair spanning the original element.
         *
         * @param expected the original-tree description
         * @param found the fresh-tree description
         */
        Difference(@NotNull final String expected, @NotNull final String found) {
            this(expected, found, false);
        }

        /**
         * Creates one mismatch description pair with an explicit range shape.
         *
         * @param expected the original-tree description
         * @param found the fresh-tree description
         * @param emptyAtEnd whether the problem range is empty at the original element's end
         */
        Difference(@NotNull final String expected, @NotNull final String found, final boolean emptyAtEnd) {
            this.expected = expected;
            this.found = found;
            this.emptyAtEnd = emptyAtEnd;
        }

        /**
         * Returns the original-tree description.
         *
         * @return the original-tree description
         */
        @NotNull
        String expected() {
            return this.expected;
        }

        /**
         * Returns the fresh-tree description.
         *
         * @return the fresh-tree description
         */
        @NotNull
        String found() {
            return this.found;
        }

        /**
         * Reports whether the mismatch range is empty at the original element's end.
         *
         * @return {@code true} for a direct-child-count mismatch
         */
        boolean emptyAtEnd() {
            return this.emptyAtEnd;
        }
    }
}
