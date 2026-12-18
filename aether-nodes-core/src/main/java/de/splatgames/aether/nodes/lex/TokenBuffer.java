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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.UnmodifiableView;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Stores one source unit's lossless tokenization in compact parallel arrays.
 *
 * <p>Every buffer has one final EOF token, gap-free ordered token ranges over {@link #startOffset()} through
 * {@link #endOffset()}, and kinds from one {@link Vocabulary}. Trivia remains in the sequence as ordinary token kinds.
 * Kinds use unsigned 16-bit ids, ends derive from the following start, and {@link Token} views are allocated only when
 * requested. Optional mode-state and lookahead columns support restartable lexing without burdening ordinary buffers.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildTokenBuffer :
 * final SourceUnit unit = SourceUnit.standalone(SourceText.of("example.expr", "sum + 1"));
 * final TokenBuffer tokens = TokenBuffer.builder(unit, ExampleKind.KINDS.vocabulary())
 *         .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
 *         .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 3, 0)
 *         .add(ExampleKind.KINDS.kind(ExampleKind.PLUS), 4, 0)
 *         .add(ExampleKind.KINDS.kind(ExampleKind.WHITESPACE), 5, 0)
 *         .add(ExampleKind.KINDS.kind(ExampleKind.NUMBER), 6, 0)
 *         .build(7);
 * return List.of(tokens.size(), tokens.text(0), tokens.flags(0));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A builder appends EOF during {@link Builder#build(int)} and validates these invariants in input order:
 * <ul>
 *     <li>T1: exactly the final token is the vocabulary EOF at the covered end;</li>
 *     <li>T2: starts begin at the covered start, are nondecreasing and remain inside the covered range;</li>
 *     <li>T3: non-virtual non-EOF tokens are non-empty;</li>
 *     <li>T4: deriving each end from the next start makes coverage gap-free;</li>
 *     <li>T5: every kind is a token kind from the vocabulary registry.</li>
 * </ul>
 * Violations indicate producer misuse and fail the build with {@link IllegalStateException}. Lexer diagnostics remain
 * immutable values attached to tokens and are not emitted by the buffer.
 *
 * <h2>Thread safety</h2>
 * Completed buffers, token-list views and slices are immutable and thread-safe. {@link Builder} is mutable,
 * single-threaded and single-use.
 *
 * <h2>Performance</h2>
 * Indexed access is constant time, {@link #indexAt(int)} is logarithmic, and building is linear in the token count plus
 * trivia characters examined for line breaks. No backing array is exposed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenInput
 */
@Debug.Renderer(text = "toString()", childrenArray = "asList().toArray()", hasChildren = "true")
public final class TokenBuffer implements TokenInput {

    /**
     * Number of tokens between cancellation polls while dumping.
     */
    private static final int DUMP_POLL_INTERVAL = 65_536;

    /**
     * Maximum unescaped token-text units included in one dump excerpt.
     */
    private static final int DUMP_EXCERPT_LIMIT = 40;

    /**
     * Source unit whose local offsets are stored.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Source text resolved once when the builder was created.
     */
    @NotNull
    private final SourceText source;

    /**
     * Retained source string used by allocation-free scans and comparisons.
     */
    @NotNull
    private final String text;

    /**
     * Vocabulary governing all kind ids.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Unsigned registry-local kind ids.
     */
    @NotNull
    private final char[] kinds;

    /**
     * Inclusive UTF-16 token starts, including EOF.
     */
    @NotNull
    private final int[] starts;

    /**
     * Complete lexer and derived flag bytes.
     */
    @NotNull
    private final byte[] flagBytes;

    /**
     * Optional pre-token mode states.
     */
    @Nullable
    private final int[] states;

    /**
     * Mode table associated with {@link #states}, or {@code null}.
     */
    @Nullable
    private final ModeTable modeTable;

    /**
     * Optional exclusive lexer-lookahead extents.
     */
    @Nullable
    private final int[] lookaheadEnds;

    /**
     * Sparse diagnostics in token order and attachment order.
     */
    @Nullable
    private final Diagnostic[] diagnosticValues;

    /**
     * Token index parallel to {@link #diagnosticValues}.
     */
    @Nullable
    private final int[] diagnosticTokens;

    /**
     * Immutable all-diagnostics view.
     */
    @NotNull
    private final List<Diagnostic> allDiagnostics;

    /**
     * Random-access allocating token view.
     */
    @NotNull
    private final List<Token> tokenList;

    /**
     * Inclusive beginning of the covered source range.
     */
    private final int startOffset;

    /**
     * Exclusive end of the covered source range.
     */
    private final int endOffset;

    /**
     * Token count including EOF.
     */
    private final int size;

    /**
     * Captures validated trimmed storage from a consumed builder.
     *
     * @param unit the source unit
     * @param source the resolved source text
     * @param text the resolved source string
     * @param vocabulary the governing vocabulary
     * @param kinds trimmed kind ids
     * @param starts trimmed starts
     * @param flagBytes trimmed complete flags
     * @param states optional trimmed states
     * @param modeTable optional state table
     * @param lookaheadEnds optional trimmed lookahead extents
     * @param diagnosticValues optional trimmed diagnostics
     * @param diagnosticTokens optional trimmed diagnostic owners
     * @param startOffset covered start
     * @param endOffset covered end
     */
    private TokenBuffer(@NotNull final SourceUnit unit, @NotNull final SourceText source,
                        @NotNull final String text, @NotNull final Vocabulary vocabulary,
                        @NotNull final char[] kinds, @NotNull final int[] starts,
                        @NotNull final byte[] flagBytes, @Nullable final int[] states,
                        @Nullable final ModeTable modeTable, @Nullable final int[] lookaheadEnds,
                        @Nullable final Diagnostic[] diagnosticValues, @Nullable final int[] diagnosticTokens,
                        final int startOffset, final int endOffset) {
        this.unit = unit;
        this.source = source;
        this.text = text;
        this.vocabulary = vocabulary;
        this.kinds = kinds;
        this.starts = starts;
        this.flagBytes = flagBytes;
        this.states = states;
        this.modeTable = modeTable;
        this.lookaheadEnds = lookaheadEnds;
        this.diagnosticValues = diagnosticValues;
        this.diagnosticTokens = diagnosticTokens;
        this.allDiagnostics = diagnosticValues == null ? List.of() : List.of(diagnosticValues);
        this.startOffset = startOffset;
        this.endOffset = endOffset;
        this.size = kinds.length;
        this.tokenList = new TokenList(this);
    }

    /**
     * Creates a builder covering a range that begins at offset zero.
     *
     * @param unit the source unit to tokenize
     * @param vocabulary the vocabulary governing token kinds and EOF
     * @return a new single-use builder
     * @throws NullPointerException if {@code unit} or {@code vocabulary} is {@code null}
     * @throws IllegalStateException if the source unit can no longer materialize its text
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static Builder builder(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary) {
        return builder(unit, vocabulary, 0);
    }

    /**
     * Creates a builder for a source sub-range beginning at an explicit offset.
     *
     * <p>The source text and its retained string are resolved once during this call. Later source-map lifecycle changes
     * cannot desynchronize token ranges from their text.
     *
     * @param unit the source unit to tokenize
     * @param vocabulary the vocabulary governing token kinds and EOF
     * @param startOffset the inclusive covered-range start
     * @return a new single-use builder
     * @throws NullPointerException if {@code unit} or {@code vocabulary} is {@code null}
     * @throws IndexOutOfBoundsException if {@code startOffset} is outside {@code [0, unit.text().length()]}
     * @throws IllegalStateException if the source unit can no longer materialize its text
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Builder builder(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int startOffset) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(vocabulary, "vocabulary");
        final SourceText source = unit.text();
        Objects.checkIndex(startOffset, source.length() + 1);
        return new Builder(unit, source, vocabulary, startOffset);
    }

    /**
     * Returns the source unit whose local offsets are stored.
     *
     * @return the exact unit supplied to the builder
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the source text resolved when the builder was created.
     *
     * @return the immutable source text backing token spellings
     */
    @NotNull
    @Contract(pure = true)
    public SourceText source() {
        return this.source;
    }

    /**
     * Returns the inclusive start of the covered source range.
     *
     * @return the builder's configured start offset
     */
    @Contract(pure = true)
    public int startOffset() {
        return this.startOffset;
    }

    /**
     * Returns the exclusive end of the covered source range.
     *
     * @return the end supplied to {@link Builder#build(int)}
     */
    @Contract(pure = true)
    public int endOffset() {
        return this.endOffset;
    }

    /**
     * Returns the vocabulary governing kind ids and EOF.
     *
     * @return the exact vocabulary supplied to the builder
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the token count including the final EOF token.
     *
     * @return a positive token count
     */
    @Override
    @Contract(pure = true)
    public int size() {
        return this.size;
    }

    /**
     * Resolves the kind at an index through the vocabulary registry.
     *
     * @param index the token index
     * @return the recorded interned kind
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public SyntaxKind kind(final int index) {
        Objects.checkIndex(index, this.size);
        return this.vocabulary.registry().kind(this.kinds[index]);
    }

    /**
     * Returns the unsigned registry-local kind id at an index.
     *
     * @param index the token index
     * @return a value from zero through 65,534
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public int kindId(final int index) {
        Objects.checkIndex(index, this.size);
        return this.kinds[index];
    }

    /**
     * Returns the complete unsigned flag byte at an index.
     *
     * @param index the token index
     * @return a combination contained by {@link TokenFlags#ALL}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public int flags(final int index) {
        Objects.checkIndex(index, this.size);
        return this.flagBytes[index] & 0xFF;
    }

    /**
     * Returns the source-unit index shared by every token.
     *
     * @param index the token index
     * @return {@code unit().index()}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public int unitId(final int index) {
        Objects.checkIndex(index, this.size);
        return this.unit.index();
    }

    /**
     * Returns the inclusive token start.
     *
     * @param index the token index
     * @return the recorded non-negative UTF-16 offset
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public int start(final int index) {
        Objects.checkIndex(index, this.size);
        return this.starts[index];
    }

    /**
     * Derives the exclusive token end from the following start or covered end.
     *
     * @param index the token index
     * @return {@code start(index + 1)}, or {@link #endOffset()} for EOF
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public int end(final int index) {
        Objects.checkIndex(index, this.size);
        return index + 1 < this.size ? this.starts[index + 1] : this.endOffset;
    }

    /**
     * Allocates the exact source spelling covered by a token.
     *
     * @param index the token index
     * @return the token's source slice
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String text(final int index) {
        return this.source.slice(this.start(index), this.end(index));
    }

    /**
     * Compares the complete token spelling without allocating a source slice.
     *
     * @param index the token index
     * @param expected the complete expected spelling
     * @return {@code true} when lengths and source contents agree
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Override
    @Contract(pure = true)
    public boolean textEquals(final int index, @NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        final int start = this.start(index);
        final int end = this.end(index);
        return expected.length() == end - start && this.source.regionEquals(start, expected);
    }

    /**
     * Reports whether a token kind is classified as trivia.
     *
     * @param index the token index
     * @return {@code kind(index).isTrivia()}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public boolean isTrivia(final int index) {
        return this.kind(index).isTrivia();
    }

    /**
     * Reports the validated one-unit gap-free storage property.
     *
     * @return {@code true}
     */
    @Override
    @Contract(pure = true)
    public boolean isContiguous() {
        return true;
    }

    /**
     * Finds the token at or immediately beginning at a covered offset.
     *
     * <p>The result is the greatest index whose start is no greater than {@code offset}. A run of zero-width virtual
     * tokens is therefore skipped in favor of the following token at the same offset, and the covered end maps to EOF.
     *
     * @param offset a UTF-16 offset in the closed interval {@code [startOffset(), endOffset()]}
     * @return the greatest index whose start is no greater than {@code offset}
     * @throws IndexOutOfBoundsException if {@code offset} is outside the covered interval
     */
    @Contract(pure = true)
    public int indexAt(final int offset) {
        if (offset < this.startOffset || offset > this.endOffset) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [" + this.startOffset + ", " + this.endOffset + "]");
        }
        int low = 0;
        int high = this.size - 1;
        while (low < high) {
            final int middle = (low + high + 1) >>> 1;
            if (this.starts[middle] <= offset) {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        return low;
    }

    /**
     * Finds the first non-trivia token at or after an index.
     *
     * <p>The search is inclusive. The final EOF is significant, so a result always exists. It examines at most
     * {@code size() - index} token slots and therefore takes linear time in that interval.
     *
     * @param index the first token considered
     * @return the smallest {@code j >= index} whose kind is not trivia
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     * @throws IllegalStateException if the buffer invariant requiring a significant EOF is broken
     */
    @Contract(pure = true)
    public int nextSignificant(final int index) {
        Objects.checkIndex(index, this.size);
        for (int current = index; current < this.size; current++) {
            if (!this.isTrivia(current)) {
                return current;
            }
        }
        throw new IllegalStateException("token buffer invariant T1 violated: EOF is trivia");
    }

    /**
     * Finds the last non-trivia token at or before an index.
     *
     * <p>The search is inclusive. It examines at most {@code index + 1} token slots and therefore takes linear time
     * in that interval.
     *
     * @param index the first token considered
     * @return the greatest {@code j <= index} whose kind is not trivia, or {@code -1}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int previousSignificant(final int index) {
        Objects.checkIndex(index, this.size);
        for (int current = index; current >= 0; current--) {
            if (!this.isTrivia(current)) {
                return current;
            }
        }
        return -1;
    }

    /**
     * Allocates a structural view of one token.
     *
     * @param index the token index
     * @return a new token carrying the recorded kind, index and range
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Token token(final int index) {
        return new Token(this.kind(index), index, this.start(index), this.end(index));
    }

    /**
     * Returns a random-access unmodifiable view that creates token values on demand.
     *
     * @return a stable view backed by this immutable buffer
     */
    @NotNull
    @Contract(pure = true)
    public @UnmodifiableView List<Token> asList() {
        return this.tokenList;
    }

    /**
     * Allocates the source span of one token.
     *
     * @param index the token index
     * @return a new span in {@link #unit()}
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Span span(final int index) {
        return this.unit.span(this.start(index), this.end(index));
    }

    /**
     * Reports whether pre-token mode states were recorded.
     *
     * @return {@code true} when {@link #state(int)} is available
     */
    @Contract(pure = true)
    public boolean hasStates() {
        return this.states != null;
    }

    /**
     * Returns the interned mode state before a token was scanned.
     *
     * <p>The value is the state with which lexing can restart at {@link #start(int)}. {@link ModeTable#UNINTERNED}
     * means that position is not restartable.
     *
     * @param index the token index
     * @return a non-negative table state or {@link ModeTable#UNINTERNED}
     * @throws IllegalStateException if mode states were not recorded
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int state(final int index) {
        if (this.states == null) {
            throw new IllegalStateException("mode states were not recorded");
        }
        Objects.checkIndex(index, this.size);
        return this.states[index];
    }

    /**
     * Returns the table associated with recorded states.
     *
     * @return the table supplied to {@link Builder#recordStates(ModeTable)}, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public ModeTable modeTable() {
        return this.modeTable;
    }

    /**
     * Reports whether exclusive lexer-lookahead extents were recorded.
     *
     * @return {@code true} when {@link #lookaheadEnd(int)} is available
     */
    @Contract(pure = true)
    public boolean hasLookahead() {
        return this.lookaheadEnds != null;
    }

    /**
     * Returns the exclusive end of the region inspected while scanning a token.
     *
     * <p>The value lies in {@code [end(index), endOffset() + 1]}. An edit at or beyond it cannot change that token.
     *
     * @param index the token index
     * @return the recorded exclusive lookahead end
     * @throws IllegalStateException if lookahead extents were not recorded
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @Contract(pure = true)
    public int lookaheadEnd(final int index) {
        if (this.lookaheadEnds == null) {
            throw new IllegalStateException("lookahead extents were not recorded");
        }
        Objects.checkIndex(index, this.size);
        return this.lookaheadEnds[index];
    }

    /**
     * Reports whether any token carries a diagnostic.
     *
     * @return {@code true} when {@link #diagnostics()} is non-empty
     */
    @Contract(pure = true)
    public boolean hasDiagnostics() {
        return this.diagnosticValues != null;
    }

    /**
     * Returns all attached diagnostics in token order and then attachment order.
     *
     * @return the immutable diagnostic sequence
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.allDiagnostics;
    }

    /**
     * Returns diagnostics attached to one token in attachment order.
     *
     * <p>The lookup takes logarithmic time in the total attached-diagnostic count plus linear time in the returned
     * diagnostic count.
     *
     * @param index the token index
     * @return a new unmodifiable list, or the canonical empty list
     * @throws IndexOutOfBoundsException if {@code index} is outside {@code [0, size())}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics(final int index) {
        Objects.checkIndex(index, this.size);
        if (this.diagnosticValues == null || this.diagnosticTokens == null) {
            return List.of();
        }
        final int from = lowerBound(this.diagnosticTokens, index);
        final int to = lowerBound(this.diagnosticTokens, index + 1);
        if (from == to) {
            return List.of();
        }
        final List<Diagnostic> result = new ArrayList<>(to - from);
        for (int position = from; position < to; position++) {
            result.add(this.diagnosticValues[position]);
        }
        return List.copyOf(result);
    }

    /**
     * Creates a contiguous view over a token-index range with exactly one final EOF.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=tokenBufferSlice :
     * final TokenInput slice = sampleBuffer().slice(1, 3);
     * final int tokensIncludingSyntheticEof = slice.size();
     * final String firstText = slice.text(0);
     * return List.of(tokensIncludingSyntheticEof, firstText, slice.isContiguous());
     * }
     * <!-- @formatter:on -->
     *
     * <p>The range is {@code [fromIndex, toIndex)}. When it does not already end in the underlying EOF, the view adds a
     * synthetic zero-width EOF at the end of the final included token. An empty range adds EOF at the selected
     * boundary. Diagnostics are filtered to included underlying tokens. Constructing the view takes time proportional
     * to the selected token and diagnostic counts, with a logarithmic search among stored diagnostics for each selected
     * token.
     *
     * @param fromIndex the inclusive first underlying index
     * @param toIndex the exclusive underlying index
     * @return a new immutable token-input view
     * @throws IndexOutOfBoundsException if {@code 0 <= fromIndex <= toIndex <= size()} does not hold
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public TokenInput slice(final int fromIndex, final int toIndex) {
        Objects.checkFromToIndex(fromIndex, toIndex, this.size);
        return new TokenSlice(this, fromIndex, toIndex);
    }

    /**
     * Produces a deterministic line-oriented token dump without cancellation.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=tokenBufferDump :
     * final TokenBuffer tokens = tinyBuffer();
     * final String dump = tokens.dump();
     * return List.of(dump, "IDENT@1..2 \"x\" [JOINT_WITH_NEXT]\nEOF@2..2 \"\"\n".equals(dump));
     * }
     * <!-- @formatter:on -->
     *
     * @return one newline-terminated line per token plus indented diagnostic lines
     */
    @NotNull
    @Contract(pure = true)
    public String dump() {
        return this.dump(Cancellation.NONE);
    }

    /**
     * Produces a deterministic line-oriented token dump with bounded cancellation polling.
     *
     * <p>The token kind, range and an escaped excerpt of at most 40 UTF-16 units appear on every line. Truncation never
     * splits a surrogate pair. Non-zero flags, non-zero states and lookahead extents that differ from token ends are
     * included. Attached diagnostics follow their token, indented by two spaces. The method runs in time linear in the
     * token count plus dumped characters and polls before every block of 65,536 tokens.
     *
     * @param cancellation the cancellation token polled during traversal
     * @return the complete dump; no partial string is returned
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation is requested
     */
    @NotNull
    public String dump(@NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        final StringBuilder result = new StringBuilder();
        int diagnosticPosition = 0;
        for (int index = 0; index < this.size; index++) {
            if ((index & (DUMP_POLL_INTERVAL - 1)) == 0) {
                cancellation.checkCancelled();
            }
            final int start = this.starts[index];
            final int end = this.end(index);
            result.append(this.kind(index).name()).append('@').append(start).append("..").append(end).append(" \"");
            appendExcerpt(result, this.text, start, end);
            result.append('"');
            final int flags = this.flagBytes[index] & 0xFF;
            if (flags != 0) {
                result.append(" [").append(TokenFlags.describe(flags)).append(']');
            }
            if (this.states != null && this.states[index] != 0) {
                result.append(" {state=").append(this.states[index]).append('}');
            }
            if (this.lookaheadEnds != null && this.lookaheadEnds[index] != end) {
                result.append(" {lookahead=").append(this.lookaheadEnds[index]).append('}');
            }
            result.append('\n');
            if (this.diagnosticValues != null && this.diagnosticTokens != null) {
                while (diagnosticPosition < this.diagnosticValues.length
                        && this.diagnosticTokens[diagnosticPosition] == index) {
                    result.append("  ").append(this.diagnosticValues[diagnosticPosition]).append('\n');
                    diagnosticPosition++;
                }
            }
        }
        return result.toString();
    }

    /**
     * Returns a bounded identity, size and covered-range summary.
     *
     * @return a string such as {@code TokenBuffer[unit=3, tokens=120, 0..512]}
     */
    @NotNull
    @Override
    public String toString() {
        return "TokenBuffer[unit=" + this.unit.index() + ", tokens=" + this.size + ", "
                + this.startOffset + ".." + this.endOffset + "]";
    }

    /**
     * Locates the first sparse-diagnostic owner no smaller than a token index.
     *
     * @param owners sorted token owners
     * @param tokenIndex searched token index
     * @return the lower-bound array position
     */
    private static int lowerBound(@NotNull final int[] owners, final int tokenIndex) {
        int low = 0;
        int high = owners.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (owners[middle] < tokenIndex) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * Appends an escaped excerpt and an ellipsis when the token exceeds the unit limit.
     *
     * @param result the dump destination
     * @param text the complete source string
     * @param start the token start
     * @param end the token end
     */
    private static void appendExcerpt(@NotNull final StringBuilder result, @NotNull final String text,
                                      final int start, final int end) {
        final boolean truncated = end - start > DUMP_EXCERPT_LIMIT;
        int excerptEnd = truncated ? start + DUMP_EXCERPT_LIMIT : end;
        if (truncated && excerptEnd > start && Character.isHighSurrogate(text.charAt(excerptEnd - 1))
                && excerptEnd < end && Character.isLowSurrogate(text.charAt(excerptEnd))) {
            excerptEnd--;
        }
        DumpEscapes.append(result, text, start, excerptEnd);
        if (truncated) {
            result.append("...");
        }
    }

    /**
     * Provides an unmodifiable random-access token view over a buffer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TokenList extends AbstractList<Token> implements RandomAccess {

        /**
         * Buffer used to create each requested token.
         */
        @NotNull
        private final TokenBuffer buffer;

        /**
         * Creates a view over one immutable buffer.
         *
         * @param buffer the backing buffer
         */
        private TokenList(@NotNull final TokenBuffer buffer) {
            this.buffer = buffer;
        }

        /**
         * Allocates the token at an index.
         *
         * @param index the list index
         * @return a new structural token view
         * @throws IndexOutOfBoundsException if {@code index} is outside the list
         */
        @NotNull
        @Override
        public Token get(final int index) {
            return this.buffer.token(index);
        }

        /**
         * Returns the backing buffer's token count.
         *
         * @return the list size
         */
        @Override
        public int size() {
            return this.buffer.size;
        }
    }

    /**
     * Accumulates token columns and validates them into one immutable buffer.
     *
     * <p>A builder is confined to one thread and accepts configuration only before the first token. Calling
     * {@link #build(int)} consumes it, including when {@code endOffset} is rejected or validation fails; every later
     * mutating call fails. Work performed by {@code build} is linear in the produced token count plus trivia characters
     * inspected for line breaks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Source unit whose local offsets are accumulated.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Source text captured at builder creation.
         */
        @NotNull
        private final SourceText source;

        /**
         * Source string captured with {@link #source}.
         */
        @NotNull
        private final String text;

        /**
         * Vocabulary governing accepted kinds and appended EOF.
         */
        @NotNull
        private final Vocabulary vocabulary;

        /**
         * Inclusive covered-range start.
         */
        private final int startOffset;

        /**
         * Growable unsigned kind-id column.
         */
        @NotNull
        private char[] kinds = new char[16];

        /**
         * Original kinds retained until T5 validation, including their registry identity.
         */
        @NotNull
        private SyntaxKind[] sourceKinds = new SyntaxKind[16];

        /**
         * Growable start-offset column.
         */
        @NotNull
        private int[] starts = new int[16];

        /**
         * Growable lexer-flag column.
         */
        @NotNull
        private byte[] flags = new byte[16];

        /**
         * Optional growable mode-state column.
         */
        @Nullable
        private int[] states;

        /**
         * Table fixed when state recording is enabled.
         */
        @Nullable
        private ModeTable modeTable;

        /**
         * Optional growable lookahead column.
         */
        @Nullable
        private int[] lookaheadEnds;

        /**
         * Sparse attached diagnostics.
         */
        @Nullable
        private Diagnostic[] diagnostics;

        /**
         * Token owners parallel to {@link #diagnostics}.
         */
        @Nullable
        private int[] diagnosticTokens;

        /**
         * Diagnostics waiting for the builder-owned EOF token.
         */
        @Nullable
        private List<Diagnostic> eofDiagnostics;

        /**
         * Number of caller-added tokens.
         */
        private int size;

        /**
         * Number of attached diagnostics.
         */
        private int diagnosticSize;

        /**
         * Whether build has consumed the builder.
         */
        private boolean built;

        /**
         * Creates an empty builder over already-resolved text.
         *
         * @param unit the source unit
         * @param source the captured source text
         * @param vocabulary the governing vocabulary
         * @param startOffset the covered start
         */
        private Builder(@NotNull final SourceUnit unit, @NotNull final SourceText source,
                        @NotNull final Vocabulary vocabulary, final int startOffset) {
            this.unit = unit;
            this.source = source;
            this.text = source.asString();
            this.vocabulary = vocabulary;
            this.startOffset = startOffset;
        }

        /**
         * Enables the pre-token mode-state column and fixes its interning table.
         *
         * @param table the table that interprets recorded non-negative states
         * @return this builder
         * @throws NullPointerException if {@code table} is {@code null}
         * @throws IllegalStateException if recording was already enabled, a token was added or the builder was consumed
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder recordStates(@NotNull final ModeTable table) {
            Objects.requireNonNull(table, "table");
            this.requireUsable();
            if (this.size != 0) {
                throw new IllegalStateException("mode states must be enabled before the first token");
            }
            if (this.states != null) {
                throw new IllegalStateException("mode states were already enabled");
            }
            this.modeTable = table;
            this.states = new int[this.kinds.length];
            return this;
        }

        /**
         * Enables the exclusive lexer-lookahead column.
         *
         * @return this builder
         * @throws IllegalStateException if recording was already enabled, a token was added or the builder was consumed
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public Builder recordLookahead() {
            this.requireUsable();
            if (this.size != 0) {
                throw new IllegalStateException("lookahead extents must be enabled before the first token");
            }
            if (this.lookaheadEnds != null) {
                throw new IllegalStateException("lookahead extents were already enabled");
            }
            this.lookaheadEnds = new int[this.kinds.length];
            return this;
        }

        /**
         * Adds a token without a restartable state or explicit lookahead extent.
         *
         * <p>The token receives {@link ModeTable#UNINTERNED} when states are enabled and its eventual token end when
         * lookahead is enabled.
         *
         * @param kind the token kind
         * @param start the inclusive source offset
         * @param lexerFlags a combination contained by {@link TokenFlags#LEXER_SETTABLE}
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if {@code start} is negative or flags contain a non-lexer bit
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder add(@NotNull final SyntaxKind kind, final int start, final int lexerFlags) {
            return this.add(kind, start, lexerFlags, ModeTable.UNINTERNED, -1);
        }

        /**
         * Adds one token with optional restart and lookahead metadata.
         *
         * <p>Ordering and range membership are checked by {@link #build(int)} so a violation can name its token index.
         * State {@link ModeTable#UNINTERNED} marks a non-restartable position. Lookahead {@code -1} means that the
         * lexer
         * inspected exactly the token and is replaced by the derived token end during build.
         *
         * @param kind the token kind
         * @param start the inclusive source offset
         * @param lexerFlags a combination contained by {@link TokenFlags#LEXER_SETTABLE}
         * @param state the pre-token mode state or {@link ModeTable#UNINTERNED}
         * @param lookaheadEnd the exclusive inspected end or {@code -1}
         * @return this builder
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if values are below their sentinels or flags contain a non-lexer bit
         * @throws IllegalStateException if non-default metadata lacks an enabled column or the builder was consumed
         */
        @NotNull
        @Contract(value = "_, _, _, _, _ -> this", mutates = "this")
        public Builder add(@NotNull final SyntaxKind kind, final int start, final int lexerFlags,
                           final int state, final int lookaheadEnd) {
            Objects.requireNonNull(kind, "kind");
            this.requireUsable();
            final int invalidFlags = lexerFlags & ~TokenFlags.LEXER_SETTABLE;
            if (invalidFlags != 0) {
                throw new IllegalArgumentException("lexer flags contain derived or unsupported bits: 0x"
                        + Integer.toHexString(invalidFlags).toUpperCase(Locale.ROOT));
            }
            if (start < 0) {
                throw new IllegalArgumentException("start must be non-negative: " + start);
            }
            if (state < ModeTable.UNINTERNED) {
                throw new IllegalArgumentException("state must be at least -1: " + state);
            }
            if (lookaheadEnd < -1) {
                throw new IllegalArgumentException("lookaheadEnd must be at least -1: " + lookaheadEnd);
            }
            if (state != ModeTable.UNINTERNED && this.states == null) {
                throw new IllegalStateException("mode states were not enabled");
            }
            if (lookaheadEnd != -1 && this.lookaheadEnds == null) {
                throw new IllegalStateException("lookahead extents were not enabled");
            }
            this.ensureTokenCapacity(this.size + 1);
            this.kinds[this.size] = (char) kind.id();
            this.sourceKinds[this.size] = kind;
            this.starts[this.size] = start;
            this.flags[this.size] = (byte) lexerFlags;
            if (this.states != null) {
                this.states[this.size] = state;
            }
            if (this.lookaheadEnds != null) {
                this.lookaheadEnds[this.size] = lookaheadEnd;
            }
            this.size++;
            return this;
        }

        /**
         * Appends a shifted range of an immutable token buffer without reading source characters.
         *
         * <!-- @formatter:off -->
         * {@snippet lang=java id=appendShiftedTail :
         * final TokenBuffer previous = sampleBuffer();
         * final SourceUnit edited = SourceUnit.standalone(SourceText.of("slice.expr", "ab+b"));
         * final TokenBuffer tokens = TokenBuffer.builder(edited, ExampleKind.KINDS.vocabulary())
         *         .add(ExampleKind.KINDS.kind(ExampleKind.IDENT), 0, 0)
         *         .appendShifted(previous, 1, previous.size(), 1)
         *         .build(4);
         * return List.of(tokens.size(), tokens.text(0), tokens.text(2));
         * }
         * <!-- @formatter:on -->
         *
         * <p>The half-open range {@code [fromIndex, toIndex)} may end at {@link TokenBuffer#size()}. A selected source
         * EOF is not copied as an ordinary token; its diagnostics are deferred to the EOF created by
         * {@link #build(int)}. An empty range copies neither tokens nor EOF diagnostics. Every copied real token
         * retains only {@link TokenFlags#LEXER_SETTABLE} flags; adjacency and line flags are derived from the
         * destination text during build. Recorded states are copied unchanged, recorded lookahead ends move by
         * {@code delta}, and attached diagnostics move with their owning tokens.
         *
         * <p>When source and destination unit ids differ, diagnostic spans naming the source unit are retargeted to the
         * destination unit. Spans naming other units remain unchanged. Rebuilding a suggestion can reorder its edits by
         * unit and offset and rejects edits that overlap after retargeting. The caller must ensure that the destination
         * contains the same moved text and must choose a final covered end that gives the last copied token its
         * intended width. No source text is compared by this operation.
         *
         * <p>Registry identity and optional metadata columns must match exactly. Ordering, adjacency to existing tokens
         * and final range membership are validated later by {@code build}, which can then identify the first offending
         * token. All validation and diagnostic shifting complete before the first token is appended, so a rejected call
         * leaves the builder unchanged.
         *
         * <p><strong>Performance.</strong> The operation takes time linear in the selected tokens and their attached
         * diagnostic structures, plus one logarithmic search in the source diagnostic index. It does not inspect source
         * characters. Building the result still derives flags over every resulting token and inspects trivia text for
         * line breaks.
         *
         * @param source the immutable buffer whose token metadata is copied
         * @param fromIndex the inclusive first source token index
         * @param toIndex the exclusive source token index, which may equal {@code source.size()}
         * @param delta the signed UTF-16 displacement applied to offsets and source-unit diagnostic spans
         * @return this builder
         * @throws NullPointerException if {@code source} is {@code null}
         * @throws IndexOutOfBoundsException if {@code 0 <= fromIndex <= toIndex <= source.size()} does not hold
         * @throws IllegalArgumentException if registries or optional metadata columns differ, state tables differ,
         *         shifted offsets leave the non-negative {@code int} range, or re-anchored suggestion edits overlap
         * @throws IllegalStateException if the builder was consumed
         * @see #appendShifted(TokenBuffer, int, int, int, Cancellation)
         * @see Tokenizer#relexFrom(TokenBuffer, int, ModeStack, Lexer, LexOptions)
         */
        @NotNull
        @Contract(value = "_, _, _, _ -> this", mutates = "this")
        public Builder appendShifted(@NotNull final TokenBuffer source, final int fromIndex, final int toIndex,
                                     final int delta) {
            return this.appendShifted(source, fromIndex, toIndex, delta, Cancellation.NONE);
        }

        /**
         * Appends a shifted range with bounded cooperative cancellation.
         *
         * <p>The copy and validation rules are those of
         * {@link #appendShifted(TokenBuffer, int, int, int)}. Cancellation is checked once before diagnostics are
         * shifted and again after every
         * {@link LexOptions#CANCELLATION_INTERVAL} appended tokens. Cancellation observed inside the token loop leaves
         * the already appended prefix in the builder; callers discard that builder. Every other documented rejection
         * leaves the builder unchanged.
         *
         * @param source the immutable buffer whose token metadata is copied
         * @param fromIndex the inclusive first source token index
         * @param toIndex the exclusive source token index, which may equal {@code source.size()}
         * @param delta the signed UTF-16 displacement applied to offsets and source-unit diagnostic spans
         * @param cancellation the cancellation token polled during the copy
         * @return this builder
         * @throws NullPointerException if {@code source} or {@code cancellation} is {@code null}
         * @throws IndexOutOfBoundsException if {@code 0 <= fromIndex <= toIndex <= source.size()} does not hold
         * @throws IllegalArgumentException if registries or optional metadata columns differ, state tables differ,
         *         shifted offsets leave the non-negative {@code int} range, or re-anchored suggestion edits overlap
         * @throws IllegalStateException if the builder was consumed
         * @throws CancelledException if cancellation is observed; a poll inside the token loop may leave a copied
         *         prefix
         * @see #appendShifted(TokenBuffer, int, int, int)
         */
        @NotNull
        @Contract(value = "_, _, _, _, _ -> this", mutates = "this")
        @SuppressWarnings("ReferenceEquality")
        public Builder appendShifted(@NotNull final TokenBuffer source, final int fromIndex, final int toIndex,
                                     final int delta, @NotNull final Cancellation cancellation) {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(cancellation, "cancellation");
            this.requireUsable();
            Objects.checkFromToIndex(fromIndex, toIndex, source.size);
            if (source.vocabulary.registry() != this.vocabulary.registry()) {
                throw new IllegalArgumentException(
                        "kind registry mismatch: source and builder use different registries");
            }
            final boolean builderHasStates = this.states != null;
            if (source.hasStates() != builderHasStates) {
                throw new IllegalArgumentException("state recording mismatch: source=" + source.hasStates()
                        + ", builder=" + builderHasStates);
            }
            if (builderHasStates && source.modeTable != this.modeTable) {
                throw new IllegalArgumentException("state table mismatch: source and builder use different tables");
            }
            final boolean builderHasLookahead = this.lookaheadEnds != null;
            if (source.hasLookahead() != builderHasLookahead) {
                throw new IllegalArgumentException("lookahead recording mismatch: source=" + source.hasLookahead()
                        + ", builder=" + builderHasLookahead);
            }
            if (fromIndex < toIndex) {
                final int firstStart = source.starts[fromIndex];
                if ((long) firstStart + delta < 0) {
                    throw new IllegalArgumentException(
                            "shifting start " + firstStart + " by " + delta + " yields a negative offset");
                }
                if ((long) source.endOffset + 1L + delta > Integer.MAX_VALUE) {
                    throw new IllegalArgumentException("shifting source range end " + source.endOffset + " by "
                            + delta + " overflows the offset range");
                }
            }
            cancellation.checkCancelled();

            final boolean shiftNeeded = delta != 0 || !source.unit.id().equals(this.unit.id());
            final List<Diagnostic> copiedDiagnostics = new ArrayList<>();
            final List<Integer> copiedOwners = new ArrayList<>();
            if (source.diagnosticValues != null && source.diagnosticTokens != null) {
                final int firstDiagnostic = lowerBound(source.diagnosticTokens, fromIndex);
                for (int position = firstDiagnostic; position < source.diagnosticValues.length
                        && source.diagnosticTokens[position] < toIndex; position++) {
                    final Diagnostic diagnostic = source.diagnosticValues[position];
                    copiedDiagnostics.add(shiftNeeded
                            ? DiagnosticShift.shifted(diagnostic, source.unit.id(), this.unit.id(), delta)
                            : diagnostic);
                    copiedOwners.add(source.diagnosticTokens[position]);
                }
            }

            final boolean copiesEof = fromIndex < toIndex && toIndex == source.size;
            final int tokenLimit = copiesEof ? toIndex - 1 : toIndex;
            final int destinationStart = this.size;
            this.ensureTokenCapacity(this.size + tokenLimit - fromIndex);
            for (int index = fromIndex; index < tokenLimit; index++) {
                this.add(source.kind(index), source.starts[index] + delta,
                        source.flags(index) & TokenFlags.LEXER_SETTABLE,
                        builderHasStates ? source.states[index] : ModeTable.UNINTERNED,
                        builderHasLookahead ? source.lookaheadEnds[index] + delta : -1);
                if ((index - fromIndex + 1) % LexOptions.CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
            }

            for (int index = 0; index < copiedDiagnostics.size(); index++) {
                final int sourceOwner = copiedOwners.get(index);
                final Diagnostic diagnostic = copiedDiagnostics.get(index);
                if (copiesEof && sourceOwner == source.size - 1) {
                    this.eofDiagnostic(diagnostic);
                } else {
                    this.appendDiagnostic(diagnostic, destinationStart + sourceOwner - fromIndex);
                }
            }
            return this;
        }

        /**
         * Attaches a diagnostic to the last caller-added token.
         *
         * <p>Attachment order is preserved and spans are not constrained to the token range.
         *
         * @param diagnostic the completed diagnostic value
         * @return this builder
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         * @throws IllegalStateException if no token was added or the builder was consumed
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder diagnostic(@NotNull final Diagnostic diagnostic) {
            Objects.requireNonNull(diagnostic, "diagnostic");
            this.requireUsable();
            if (this.size == 0) {
                throw new IllegalStateException("a diagnostic requires a preceding token");
            }
            this.appendDiagnostic(diagnostic, this.size - 1);
            return this;
        }

        /**
         * Defers a diagnostic until the builder-owned EOF token is appended.
         *
         * <p>The package-private seam lets the lexer driver retain finish and limit diagnostics when no real token
         * exists to own them. Deferred diagnostics follow all caller-attached diagnostics and preserve call order.
         *
         * @param diagnostic the completed diagnostic value
         * @throws NullPointerException if {@code diagnostic} is {@code null}
         * @throws IllegalStateException if the builder was consumed
         */
        void eofDiagnostic(@NotNull final Diagnostic diagnostic) {
            Objects.requireNonNull(diagnostic, "diagnostic");
            this.requireUsable();
            if (this.eofDiagnostics == null) {
                this.eofDiagnostics = new ArrayList<>();
            }
            this.eofDiagnostics.add(diagnostic);
        }

        /**
         * Appends EOF, validates all columns, derives adjacency flags and consumes the builder.
         *
         * <p>Every invocation consumes the builder, including one that rejects {@code endOffset} before appending EOF.
         *
         * @param endOffset the exclusive covered-range end
         * @return a new immutable token buffer
         * @throws IllegalArgumentException if {@code endOffset} is before the configured start or beyond source text
         * @throws IllegalStateException if the builder was consumed or a token-buffer invariant is violated
         */
        @NotNull
        @CheckReturnValue
        @Contract("_ -> new")
        public TokenBuffer build(@Range(from = 0, to = Integer.MAX_VALUE) final int endOffset) {
            this.requireUsable();
            this.built = true;
            if (endOffset < this.startOffset || endOffset > this.source.length()) {
                throw new IllegalArgumentException("endOffset " + endOffset + " outside [" + this.startOffset
                        + ", " + this.source.length() + "]");
            }
            this.appendEof(endOffset);
            if (this.eofDiagnostics != null) {
                for (final Diagnostic diagnostic : this.eofDiagnostics) {
                    this.appendDiagnostic(diagnostic, this.size - 1);
                }
            }
            this.validate(endOffset);
            this.deriveFlags();
            final char[] resultKinds = Arrays.copyOf(this.kinds, this.size);
            final int[] resultStarts = Arrays.copyOf(this.starts, this.size);
            final byte[] resultFlags = Arrays.copyOf(this.flags, this.size);
            final int[] resultStates = this.states == null ? null : Arrays.copyOf(this.states, this.size);
            final int[] resultLookahead = this.lookaheadEnds == null
                    ? null : Arrays.copyOf(this.lookaheadEnds, this.size);
            final Diagnostic[] resultDiagnostics = this.diagnostics == null
                    ? null : Arrays.copyOf(this.diagnostics, this.diagnosticSize);
            final int[] resultDiagnosticTokens = this.diagnosticTokens == null
                    ? null : Arrays.copyOf(this.diagnosticTokens, this.diagnosticSize);
            return new TokenBuffer(this.unit, this.source, this.text, this.vocabulary,
                    resultKinds, resultStarts, resultFlags, resultStates, this.modeTable, resultLookahead,
                    resultDiagnostics, resultDiagnosticTokens, this.startOffset, endOffset);
        }

        /**
         * Returns a bounded progress and identity summary without source contents.
         *
         * @return a string such as {@code TokenBuffer.Builder[unit=3, tokens=17, from=0]}
         */
        @NotNull
        @Override
        public String toString() {
            return "TokenBuffer.Builder[unit=" + this.unit.index() + ", tokens=" + this.size
                    + ", from=" + this.startOffset + "]";
        }

        /**
         * Appends the builder-owned final EOF with default metadata.
         *
         * @param endOffset the validated covered end
         */
        private void appendEof(final int endOffset) {
            this.ensureTokenCapacity(this.size + 1);
            this.kinds[this.size] = (char) this.vocabulary.eof().id();
            this.sourceKinds[this.size] = this.vocabulary.eof();
            this.starts[this.size] = endOffset;
            this.flags[this.size] = 0;
            if (this.states != null) {
                this.states[this.size] = ModeTable.UNINTERNED;
            }
            if (this.lookaheadEnds != null) {
                this.lookaheadEnds[this.size] = endOffset;
            }
            this.size++;
        }

        /**
         * Validates T1-T5 and normalizes default lookahead extents in token order.
         *
         * @param endOffset the validated covered end
         * @throws IllegalStateException on the first invariant violation
         */
        private void validate(final int endOffset) {
            final int eofIndex = this.size - 1;
            for (int index = 0; index < eofIndex; index++) {
                final SyntaxKind kind = this.sourceKinds[index];
                if (kind.isEof()) {
                    throw invariant("T1", index, "EOF appears before the final token");
                }
            }
            final SyntaxKind eof = this.sourceKinds[eofIndex];
            if (eof != this.vocabulary.eof() || this.starts[eofIndex] != endOffset) {
                throw invariant("T1", eofIndex, "final token is not the vocabulary EOF at the covered end");
            }
            if (this.starts[0] != this.startOffset) {
                throw invariant("T2", 0, "start " + this.starts[0]
                        + " does not equal covered start " + this.startOffset);
            }
            for (int index = 0; index < this.size; index++) {
                final int start = this.starts[index];
                if (start < this.startOffset || start > endOffset) {
                    throw invariant("T2", index, "start " + start + " outside covered range");
                }
                if (index + 1 < this.size && start > this.starts[index + 1]) {
                    throw invariant("T2", index + 1, "start " + this.starts[index + 1]
                            + " is before previous start " + start);
                }
                final SyntaxKind kind = this.sourceKinds[index];
                if (!kind.isToken() || kind.registry() != this.vocabulary.registry()) {
                    throw invariant("T5", index, "kind " + kind + " is not a token in the vocabulary registry");
                }
                final int tokenEnd = index + 1 < this.size ? this.starts[index + 1] : endOffset;
                if (index != eofIndex && tokenEnd == start && !kind.isVirtual()) {
                    throw invariant("T3", index, "non-virtual token has zero width at " + start);
                }
                if (this.lookaheadEnds != null) {
                    int lookaheadEnd = this.lookaheadEnds[index];
                    if (lookaheadEnd == -1) {
                        lookaheadEnd = tokenEnd;
                        this.lookaheadEnds[index] = lookaheadEnd;
                    }
                    if (lookaheadEnd < tokenEnd || (long) lookaheadEnd > (long) endOffset + 1L) {
                        throw new IllegalStateException("lookahead extent " + lookaheadEnd + " at token " + index
                                + " is outside [" + tokenEnd + ", " + ((long) endOffset + 1L) + "]");
                    }
                }
            }
        }

        /**
         * Computes adjacency and line flags in one forward pass over token metadata and trivia text.
         */
        private void deriveFlags() {
            int lastSignificant = -1;
            boolean sawNewline = false;
            boolean lineStart = this.startOffset == 0
                    || this.text.charAt(this.startOffset - 1) == '\n'
                    || this.text.charAt(this.startOffset - 1) == '\r';
            for (int index = 0; index < this.size; index++) {
                final SyntaxKind kind = this.vocabulary.registry().kind(this.kinds[index]);
                final int end = index + 1 < this.size ? this.starts[index + 1] : this.starts[index];
                if (kind.isTrivia()) {
                    if (this.text.indexOf('\n', this.starts[index], end) >= 0
                            || this.text.indexOf('\r', this.starts[index], end) >= 0) {
                        sawNewline = true;
                        lineStart = true;
                    }
                } else {
                    if (sawNewline) {
                        this.flags[index] |= (byte) TokenFlags.PRECEDED_BY_NEWLINE;
                    }
                    if (lineStart) {
                        this.flags[index] |= (byte) TokenFlags.AT_LINE_START;
                    }
                    if (lastSignificant >= 0 && lastSignificant == index - 1) {
                        this.flags[lastSignificant] |= (byte) TokenFlags.JOINT_WITH_NEXT;
                    }
                    sawNewline = false;
                    lineStart = false;
                    lastSignificant = index;
                }
            }
        }

        /**
         * Creates the standard invariant-failure exception.
         *
         * @param invariant the invariant name
         * @param index the first failing token index
         * @param detail the actionable failure detail
         * @return the exception to throw
         */
        @NotNull
        private static IllegalStateException invariant(@NotNull final String invariant, final int index,
                                                       @NotNull final String detail) {
            return new IllegalStateException(
                    "token buffer invariant " + invariant + " violated at token " + index + ": " + detail);
        }

        /**
         * Fails every operation after build has consumed the builder.
         *
         * @throws IllegalStateException if build was already invoked
         */
        private void requireUsable() {
            if (this.built) {
                throw new IllegalStateException("token buffer builder was already built");
            }
        }

        /**
         * Grows every enabled token column to include a requested size.
         *
         * @param required the needed capacity
         */
        private void ensureTokenCapacity(final int required) {
            if (required <= this.kinds.length) {
                return;
            }
            final int next = Math.max(required, this.kinds.length * 2);
            this.kinds = Arrays.copyOf(this.kinds, next);
            this.sourceKinds = Arrays.copyOf(this.sourceKinds, next);
            this.starts = Arrays.copyOf(this.starts, next);
            this.flags = Arrays.copyOf(this.flags, next);
            if (this.states != null) {
                this.states = Arrays.copyOf(this.states, next);
            }
            if (this.lookaheadEnds != null) {
                this.lookaheadEnds = Arrays.copyOf(this.lookaheadEnds, next);
            }
        }

        /**
         * Appends one sparse diagnostic entry for an already added token.
         *
         * @param diagnostic the immutable diagnostic value
         * @param tokenIndex the owning token index
         */
        private void appendDiagnostic(@NotNull final Diagnostic diagnostic, final int tokenIndex) {
            this.ensureDiagnosticCapacity(this.diagnosticSize + 1);
            this.diagnostics[this.diagnosticSize] = diagnostic;
            this.diagnosticTokens[this.diagnosticSize] = tokenIndex;
            this.diagnosticSize++;
        }

        /**
         * Grows sparse diagnostic arrays to include a requested size.
         *
         * @param required the needed capacity
         */
        private void ensureDiagnosticCapacity(final int required) {
            if (this.diagnostics == null || this.diagnosticTokens == null) {
                this.diagnostics = new Diagnostic[4];
                this.diagnosticTokens = new int[4];
            } else if (required > this.diagnostics.length) {
                final int next = Math.max(required, this.diagnostics.length * 2);
                this.diagnostics = Arrays.copyOf(this.diagnostics, next);
                this.diagnosticTokens = Arrays.copyOf(this.diagnosticTokens, next);
            }
        }
    }
}
