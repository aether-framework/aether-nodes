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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds one lossless green syntax tree from parser events and their original raw-token buffer.
 *
 * <p>The sink reads raw trivia directly from the buffer and ignores replay trivia callbacks. Virtual trivia is not
 * representable, so every raw trivia token has non-empty spelling and becomes one {@link GreenTrivia}. Significant
 * token events may remap a kind or glue one through eight adjacent raw tokens. EOF must be the final token event, have
 * count one and sit directly inside the root. Parser-error callbacks use the inherited no-op because structural error
 * nodes and tokens already preserve malformed input.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildLosslessTree :
 * final TokenBuffer tokens = tokens("a + b");
 * final ParseEvents events = events(tokens);
 * final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
 * final SyntaxTree tree = events.replay(sink);
 * return SyntaxDump.indented(tree.root());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * Instances are single-use, confined to the replaying thread and not thread-safe. {@link #finish()} consumes the sink.
 * A cancellation request, invalid trivia-policy result or exception from a green-builder operation after this sink
 * changes its construction state also makes the sink unusable. Contract exceptions that fail before construction state
 * changes leave the sink usable. They indicate a broken event stream or API misuse, never malformed source input.
 *
 * <h2>Cancellation</h2>
 * A configured cancellation token is checked at most every {@value #CANCELLATION_INTERVAL} sink steps. Calls and each
 * raw token inspected by a call count as steps, so one event following a very large trivia run remains cancellable.
 * There is no check before the first callback. For replay-level cancellation before event zero, use
 * {@link de.splatgames.aether.nodes.parse.ParseEvents#replay(SyntaxSink, Cancellation)}.
 *
 * <h2>Performance</h2>
 * Building takes linear time in events plus raw tokens and uses explicit heap stacks through {@link GreenBuilder}; it
 * never recursively walks parser-shaped input. Token and trivia spellings are copied into immutable green values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxSink
 * @see TriviaPolicy
 */
public final class GreenTreeSink implements SyntaxSink<SyntaxTree> {

    /**
     * Maximum number of sink and raw-token steps between cooperative cancellation checks.
     */
    public static final int CANCELLATION_INTERVAL = 65_536;

    /**
     * Original contiguous raw-token storage.
     */
    @NotNull
    private final TokenBuffer tokens;

    /**
     * Stack-based green value builder.
     */
    @NotNull
    private final GreenBuilder builder;

    /**
     * Source attachment for the resulting tree, or {@code null} for a detached tree.
     */
    @Nullable
    private final SourceId unit;

    /**
     * Policy deciding each trailing and leading trivia split.
     */
    @NotNull
    private final TriviaPolicy triviaPolicy;

    /**
     * Cooperative cancellation source.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Reusable policy-facing trivia run.
     */
    @NotNull
    private final BufferTriviaRun run = new BufferTriviaRun();

    /**
     * Shared callback that accounts for each raw-token read performed by the reusable run.
     */
    @NotNull
    private final Runnable stepper = this::step;

    /**
     * Next raw significant index expected from an event.
     */
    private int next;

    /**
     * Leading trivia carried to the next token, or {@code null} before the first token event.
     */
    @Nullable
    private List<GreenTrivia> pendingLeading;

    /**
     * Number of currently open nodes.
     */
    private int depth;

    /**
     * Whether the required final EOF token event has been consumed.
     */
    private boolean eofSeen;

    /**
     * Whether the root node has been closed.
     */
    private boolean rootDone;

    /**
     * Whether finish or an abort has made every construction operation unusable.
     */
    private boolean finished;

    /**
     * Number of calls and raw-token inspections since construction.
     */
    private long steps;

    /**
     * Step count at which cancellation is next polled.
     */
    private long nextCheck = CANCELLATION_INTERVAL;

    /**
     * Creates one single-use sink from resolved builder settings.
     *
     * @param tokens the original raw-token buffer
     * @param cache the cache used by the green builder
     * @param unit the result attachment, or {@code null}
     * @param triviaPolicy the run-splitting policy
     * @param cancellation the cooperative cancellation source
     */
    private GreenTreeSink(@NotNull final TokenBuffer tokens, @NotNull final GreenCache cache,
                          @Nullable final SourceId unit, @NotNull final TriviaPolicy triviaPolicy,
                          @NotNull final Cancellation cancellation) {
        this.tokens = tokens;
        this.builder = GreenBuilder.create(cache);
        this.unit = unit;
        this.triviaPolicy = triviaPolicy;
        this.cancellation = cancellation;
    }

    /**
     * Creates reusable configuration for sinks over one whole-file token buffer.
     *
     * <p>The default source unit is {@code tokens.unit().id()}, the default policy is {@link TriviaPolicy#sameLine()},
     * each build gets a fresh {@link GreenCache}, and cancellation defaults to {@link Cancellation#NONE}.
     *
     * @param tokens the original contiguous whole-file token buffer
     * @return a new reusable builder
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if {@code tokens.startOffset()} is not zero
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final TokenBuffer tokens) {
        Objects.requireNonNull(tokens, "tokens");
        requireWholeFile(tokens);
        return new Builder(tokens);
    }

    /**
     * Opens one node at the current event position.
     *
     * @param kind the node kind
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is not a node kind
     * @throws IllegalStateException if the sink is unusable, the root is closed or EOF was already delivered
     * @throws CancelledException if configured cancellation is requested at a polling boundary
     */
    @Override
    public void startNode(@NotNull final SyntaxKind kind) {
        this.requireUsable();
        if (this.rootDone) {
            throw new IllegalStateException("the tree root is already closed");
        }
        if (this.eofSeen) {
            throw new IllegalStateException("no node may start after the end-of-file token");
        }
        this.builder.startNode(kind);
        this.depth++;
        this.step();
    }

    /**
     * Converts one significant token event and the following raw trivia into one green token.
     *
     * @param kind the recorded kind after parser remapping or gluing
     * @param firstIndex the first raw token index
     * @param count the number of adjacent raw significant tokens represented, from one through eight
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IndexOutOfBoundsException if {@code firstIndex} is outside the token buffer
     * @throws IllegalArgumentException if {@code count} is outside {@code [1, 8]} or the green kind is invalid
     * @throws IllegalStateException if the sink or event ordering is invalid, or the trivia policy returns an invalid
     *         split
     * @throws CancelledException if configured cancellation is requested at a polling boundary
     */
    @Override
    public void token(@NotNull final SyntaxKind kind,
                      @Range(from = 0, to = Integer.MAX_VALUE) final int firstIndex,
                      @Range(from = 1, to = 8) final int count) {
        this.requireUsable();
        if (this.rootDone) {
            throw new IllegalStateException("the tree root is already closed");
        }
        if (this.eofSeen) {
            throw new IllegalStateException("no token may follow the end-of-file token");
        }
        if (this.depth == 0) {
            throw new IllegalStateException("token outside any node; call startNode first");
        }
        Objects.requireNonNull(kind, "kind");
        Objects.checkIndex(firstIndex, this.tokens.size());
        if (count < 1 || count > 8) {
            throw new IllegalArgumentException("token count must be from 1 through 8, found " + count);
        }
        if (firstIndex < this.next) {
            throw new IllegalStateException("token at raw index " + firstIndex
                    + " precedes the next unconsumed raw index " + this.next);
        }

        this.step();
        final int eofIndex = this.tokens.size() - 1;
        if (firstIndex == eofIndex) {
            this.eof(kind, count, eofIndex);
            return;
        }
        if ((long) firstIndex + count > eofIndex) {
            throw new IllegalStateException("token range [" + firstIndex + ", " + ((long) firstIndex + count)
                    + ") reaches the end-of-file token at " + eofIndex);
        }

        if (this.pendingLeading == null) {
            this.pendingLeading = this.triviaPieces(this.next, firstIndex);
        } else if (firstIndex != this.next) {
            throw this.undelivered(this.next);
        }
        for (int index = firstIndex; index < firstIndex + count; index++) {
            if (this.tokens.isTrivia(index)) {
                throw new IllegalStateException("raw token " + index + " inside the glued token range is trivia");
            }
            this.step();
        }

        final String source = this.tokens.source().asString();
        final String text = source.substring(this.tokens.start(firstIndex), this.tokens.end(firstIndex + count - 1));
        int following = firstIndex + count;
        while (following < eofIndex && this.tokens.isTrivia(following)) {
            following++;
            this.step();
        }

        final List<GreenTrivia> leading = Objects.requireNonNull(this.pendingLeading);
        List<GreenTrivia> trailing = List.of();
        if (following > firstIndex + count) {
            try {
                this.run.reset(
                        this.tokens, firstIndex + count, following, kind, this.tokens.kind(following), this.stepper);
                final int split = this.triviaPolicy.trailingLength(this.run);
                this.validateSplit(split);
                trailing = this.splitTrivia(split);
            } catch (final RuntimeException | Error exception) {
                this.finished = true;
                throw exception;
            } finally {
                this.run.invalidate();
            }
        } else {
            this.pendingLeading = List.of();
        }
        try {
            this.builder.token(kind, text, leading, trailing);
        } catch (final RuntimeException | Error exception) {
            this.finished = true;
            throw exception;
        }
        this.next = following;
    }

    /**
     * Closes the innermost node and records closure of the root.
     *
     * @throws IllegalStateException if no node is open, the root lacks EOF or the sink is unusable
     * @throws CancelledException if configured cancellation is requested at a polling boundary
     */
    @Override
    public void finishNode() {
        this.requireUsable();
        if (this.depth == 0) {
            throw new IllegalStateException("finishNode without an open node");
        }
        if (this.depth == 1) {
            if (!this.eofSeen) {
                throw new IllegalStateException("the root node was closed without an end-of-file token event");
            }
            this.rootDone = true;
        }
        try {
            this.builder.finishNode();
        } catch (final RuntimeException | Error exception) {
            this.finished = true;
            throw exception;
        }
        this.depth--;
        this.step();
    }

    /**
     * Ignores replay trivia callbacks because raw trivia is read directly by index from the token buffer.
     *
     * @param index the ignored raw trivia index
     */
    @Override
    public void trivia(@Range(from = 0, to = Integer.MAX_VALUE) final int index) {
    }

    /**
     * Completes the root and returns an attached or detached immutable syntax tree.
     *
     * @return the newly bound syntax tree
     * @throws IllegalStateException if the root is not closed or the sink is already unusable
     */
    @NotNull
    @Override
    public SyntaxTree finish() {
        this.requireUsable();
        if (!this.rootDone) {
            throw new IllegalStateException("the tree root was not finished");
        }
        this.finished = true;
        final GreenNode root = this.builder.finish();
        return this.unit == null ? SyntaxTree.detached(root) : SyntaxTree.of(root, this.unit);
    }

    /**
     * Returns bounded lifecycle and event-position state without tree text.
     *
     * @return the finished marker or current depth, raw index and EOF state
     */
    @NotNull
    @Override
    public String toString() {
        if (this.finished) {
            return "GreenTreeSink finished";
        }
        return "GreenTreeSink[depth=" + this.depth + ", raw=" + this.next + "/" + this.tokens.size()
                + ", eof=" + this.eofSeen + "]";
    }

    /**
     * Handles the required final EOF event and all leading trivia of a trivia-only input.
     *
     * @param kind the recorded EOF kind
     * @param count the event raw-token count
     * @param eofIndex the final raw index
     * @throws IllegalStateException if the event does not satisfy the required EOF shape
     */
    private void eof(@NotNull final SyntaxKind kind, final int count, final int eofIndex) {
        if (count != 1) {
            throw new IllegalStateException(
                    "the end-of-file token event must cover exactly one raw token, found " + count);
        }
        if (!kind.isEof()) {
            throw new IllegalStateException(
                    "the last token event must carry an end-of-file kind, found " + kind.qualifiedName());
        }
        if (this.depth != 1) {
            throw new IllegalStateException(
                    "the end-of-file token must sit directly inside the root node, found depth " + this.depth);
        }
        if (this.pendingLeading == null) {
            this.pendingLeading = this.triviaPieces(this.next, eofIndex);
        } else if (this.next != eofIndex) {
            throw this.undelivered(this.next);
        }
        try {
            this.builder.token(kind, "", Objects.requireNonNull(this.pendingLeading), List.of());
        } catch (final RuntimeException | Error exception) {
            this.finished = true;
            throw exception;
        }
        this.pendingLeading = List.of();
        this.next = eofIndex + 1;
        this.eofSeen = true;
        this.step();
    }

    /**
     * Copies a raw interval into immutable trivia values while proving that every raw token is trivia.
     *
     * @param from the inclusive first raw index
     * @param to the exclusive following significant index
     * @return an immutable list preserving every raw trivia piece in source order
     * @throws IllegalStateException if the interval contains a significant token
     */
    @NotNull
    private List<GreenTrivia> triviaPieces(final int from, final int to) {
        if (from == to) {
            return List.of();
        }
        final List<GreenTrivia> pieces = new ArrayList<>(to - from);
        for (int index = from; index < to; index++) {
            if (!this.tokens.isTrivia(index)) {
                throw this.undelivered(index);
            }
            final String text = this.tokens.text(index);
            pieces.add(new GreenTrivia(this.tokens.kind(index), text));
            this.step();
        }
        return List.copyOf(pieces);
    }

    /**
     * Validates one policy split against the active run's length, CRLF units and piece boundaries.
     *
     * @param split the policy result
     * @throws IllegalStateException if the result violates the policy contract
     */
    private void validateSplit(final int split) {
        final int length = this.run.length();
        if (split < 0 || split > length) {
            throw new IllegalStateException("trivia policy returned " + split + ", which is outside 0.." + length
                    + " for a trivia run of " + this.run.pieceCount() + " piece(s)");
        }
        if (split > 0 && split < length
                && this.run.charAt(split - 1) == '\r' && this.run.charAt(split) == '\n') {
            throw new IllegalStateException("trivia policy returned " + split
                    + ", which separates a carriage return from its line feed");
        }
        if (split != 0 && split != length && !this.run.isPieceBoundary(split)
                && this.run.charAt(split - 1) != '\n' && this.run.charAt(split - 1) != '\r') {
            throw new IllegalStateException("trivia policy returned " + split
                    + ", which is inside a trivia piece and not immediately after a line terminator");
        }
    }

    /**
     * Converts the active run around a validated split and stores the leading suffix for the next token.
     *
     * @param split the valid UTF-16 split offset
     * @return immutable trailing trivia for the preceding token
     */
    @NotNull
    private List<GreenTrivia> splitTrivia(final int split) {
        final List<GreenTrivia> trailing = new ArrayList<>(this.run.pieceCount());
        final List<GreenTrivia> leading = new ArrayList<>(this.run.pieceCount());
        int start = 0;
        for (int piece = 0; piece < this.run.pieceCount(); piece++) {
            final SyntaxKind kind = this.run.kind(piece);
            this.step();
            final String text = this.run.text(piece).toString();
            final int end = start + text.length();
            if (end <= split) {
                trailing.add(new GreenTrivia(kind, text));
            } else if (start >= split) {
                leading.add(new GreenTrivia(kind, text));
            } else {
                final String prefix = text.substring(0, split - start);
                final String suffix = text.substring(split - start);
                if (!prefix.isEmpty()) {
                    trailing.add(new GreenTrivia(kind, prefix));
                }
                if (!suffix.isEmpty()) {
                    leading.add(new GreenTrivia(kind, suffix));
                }
            }
            start = end;
        }
        this.pendingLeading = List.copyOf(leading);
        return List.copyOf(trailing);
    }

    /**
     * Creates the standard exception for a significant raw token skipped by the event stream.
     *
     * @param index the first undelivered raw index
     * @return the exception naming the raw kind
     */
    @NotNull
    private IllegalStateException undelivered(final int index) {
        return new IllegalStateException("raw token " + index + " (" + this.tokens.kind(index)
                + ") was never delivered to the sink");
    }

    /**
     * Advances the cooperative step counter and polls at a bounded interval.
     *
     * @throws CancelledException if cancellation is requested at this boundary
     */
    private void step() {
        this.steps++;
        if (this.steps >= this.nextCheck) {
            try {
                this.cancellation.checkCancelled();
            } catch (final CancelledException exception) {
                this.finished = true;
                throw exception;
            }
            this.nextCheck = this.steps + CANCELLATION_INTERVAL;
        }
    }

    /**
     * Rejects construction operations after terminal completion or an abort.
     *
     * @throws IllegalStateException if the sink is unusable
     */
    private void requireUsable() {
        if (this.finished) {
            throw new IllegalStateException("green tree sink already finished");
        }
    }

    /**
     * Enforces the whole-file coordinate contract shared by the sink and verifier.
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
     * Configures reusable sink construction over one immutable token buffer.
     *
     * <p>Each {@link #build()} returns a new single-use sink. When no cache is configured, every build owns a fresh
     * cache. An explicitly configured cache is shared by every sink built from the same builder. The builder is
     * confined to one thread and not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see GreenTreeSink#builder(TokenBuffer)
     */
    public static final class Builder {

        /**
         * Immutable buffer shared by every constructed sink.
         */
        @NotNull
        private final TokenBuffer tokens;

        /**
         * Result source attachment, or {@code null} for detached trees.
         */
        @Nullable
        private SourceId unit;

        /**
         * Configured trivia-splitting policy.
         */
        @NotNull
        private TriviaPolicy triviaPolicy = TriviaPolicy.sameLine();

        /**
         * Whether a caller explicitly selected the trivia policy.
         */
        private boolean triviaPolicyConfigured;

        /**
         * Explicitly reusable green cache, or {@code null} for one fresh cache per build.
         */
        @Nullable
        private GreenCache cache;

        /**
         * Configured cancellation source.
         */
        @NotNull
        private Cancellation cancellation = Cancellation.NONE;

        /**
         * Whether a caller explicitly selected a cancellation source.
         */
        private boolean cancellationConfigured;

        /**
         * Applies defaults derived from one validated whole-file buffer.
         *
         * @param tokens the validated token buffer
         */
        private Builder(@NotNull final TokenBuffer tokens) {
            this.tokens = tokens;
            this.unit = tokens.unit().id();
        }

        /**
         * Sets the result source attachment.
         *
         * @param unit the source id, or {@code null} to create detached trees
         * @return this reusable builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder unit(@Nullable final SourceId unit) {
            this.unit = unit;
            return this;
        }

        /**
         * Sets the policy used to split every non-empty raw trivia run.
         *
         * @param policy the immutable or caller-confined policy
         * @return this reusable builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder triviaPolicy(@NotNull final TriviaPolicy policy) {
            this.triviaPolicy = Objects.requireNonNull(policy, "policy");
            this.triviaPolicyConfigured = true;
            return this;
        }

        /**
         * Sets an explicit caller-confined cache shared by every sink built from this builder.
         *
         * @param cache the reusable cache
         * @return this reusable builder
         * @throws NullPointerException if {@code cache} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder cache(@NotNull final GreenCache cache) {
            this.cache = Objects.requireNonNull(cache, "cache");
            return this;
        }

        /**
         * Sets cooperative cancellation checked by each constructed sink.
         *
         * @param cancellation the cancellation source
         * @return this reusable builder
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder cancellation(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
            this.cancellationConfigured = true;
            return this;
        }

        /**
         * Creates a new single-use sink from the current settings.
         *
         * @return a new sink with a fresh green builder
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public GreenTreeSink build() {
            final GreenCache selected = this.cache == null ? GreenCache.create() : this.cache;
            return new GreenTreeSink(
                    this.tokens, selected, this.unit, this.triviaPolicy, this.cancellation);
        }

        /**
         * Returns bounded configuration state without source text or implementation class names.
         *
         * @return a one-line token-count and option summary
         */
        @NotNull
        @Override
        public String toString() {
            return "GreenTreeSink.Builder[tokens=" + this.tokens.size()
                    + ", unit=" + (this.unit == null ? "detached" : "attached")
                    + ", policy=" + (this.triviaPolicyConfigured ? "configured" : "default")
                    + ", cache=" + (this.cache == null ? "fresh" : "shared")
                    + ", cancellation=" + (this.cancellationConfigured ? "configured" : "none") + "]";
        }
    }
}
