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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * Provides a single-use significant-token cursor that records compact marker-based syntax events.
 *
 * <p>Construction scans a {@link TokenInput} once, removes trivia from grammar-visible arrays and optionally emits the
 * input's lexer diagnostics in order. Cursor positions are indices in that significant sequence, not source offsets.
 * Trivia remains in the original input and is delivered losslessly when finished events are replayed.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=eventParse :
 * final Parser parser = Parser.create(tokens, ParseOptions.tree(), Diagnostics.create());
 * final Marker root = parser.open();
 * while (!parser.atEof()) {
 *     parser.bump();
 * }
 * root.complete(kind(TinyKind.ROOT));
 * final ParseEvents events = parser.finish();
 * return events.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Grammar operations</h2>
 * Classification methods inspect current or lookahead kinds. {@link #bump()}, {@link #bumpRemap(SyntaxKind)} and
 * {@link #bumpGlued(SyntaxKind, int)} consume significant tokens while EOF is consumed only by {@link #finish()}.
 * Nodes are recorded with {@link #open()}, {@link Marker#complete(SyntaxKind)} and
 * {@link CompletedMarker#precede()}. {@link #expecting(String)} replaces implementation-level probes with one
 * diagnostic label at a position. In event mode exactly one completed top-level root is required.
 *
 * <h2>Recovery</h2>
 * A recovery scope supplies boundaries while balanced groups are skipped as one error node:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recoverySkip :
 * final ParseResult<Void> result = Parsing.parseTree(
 *         tokens, kind(RecoveryKind.ROOT), parser -> parser, parser -> {
 *             try (RecoveryScope ignored = parser.recoverAt(statementEnd)) {
 *                 parser.skipToRecovery("expected statement");
 *                 parser.expect(kind(RecoveryKind.SEMI));
 *             }
 *             parser.expect(kind(RecoveryKind.IDENT));
 *         });
 * return Objects.requireNonNull(result.events()).dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Speculation</h2>
 * A rejected branch rewinds explicitly before its checkpoint closes:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=speculativeBranch :
 * final ParseResult<Boolean> result = Parsing.parse(
 *         tokens, parser -> parser, parser -> {
 *             try (Checkpoint branch = parser.checkpoint()) {
 *                 if (parser.at(kind(RecoveryKind.NUMBER))) {
 *                     parser.bump();
 *                     return true;
 *                 }
 *                 parser.rewind(branch);
 *             }
 *             return parser.expect(kind(RecoveryKind.IDENT));
 *         });
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Termination and limits</h2>
 * Fuel bounds consecutive non-consuming lookups and resets after consumption. {@link #requireAdvanced(int)} lets a
 * grammar guard its own loops. Grammar misuse and resource exhaustion raise {@link GrammarException} with a complete
 * diagnostic; malformed language input instead becomes a {@link SyntaxError}. Cancellation is polled during the
 * construction scan, finalization and bounded consume and lookup intervals and propagates unchanged.
 *
 * <h2>Lifecycle</h2>
 * {@link #finish()} validates marker balance and event invariants, records {@code AN0203} for unexpected
 * trailing input,
 * inserts remaining tokens and EOF inside the root, and returns immutable {@link ParseEvents}. It is callable once.
 * Afterward only {@link #tokens()}, {@link #vocabulary()}, {@link #options()}, {@link #hasErrors()},
 * {@link #errorCount()}, {@link #errorReported()} and {@link #toString()} remain usable.
 *
 * <h2>Thread safety</h2>
 * A parser and all markers and sinks associated with it are confined to one thread. The cursor is mutable and
 * single-use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseOptions
 * @see ParseEvents
 */
public final class Parser {

    /**
     * Package prefix excluded from debug marker creation sites.
     */
    @NotNull
    private static final String PARSE_PREFIX = "de.splatgames.aether.nodes.parse.";

    /**
     * Shared stack walker without class-retention options.
     */
    @NotNull
    private static final StackWalker STACK_WALKER = StackWalker.getInstance();

    /**
     * Original raw token input.
     */
    @NotNull
    private TokenInput tokens;

    /**
     * Vocabulary retained from the token input.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Immutable run options.
     */
    @NotNull
    private final ParseOptions options;

    /**
     * Synchronous diagnostic collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Raw token index for each significant token, including EOF.
     */
    @NotNull
    private int[] significantRaw;

    /**
     * Registry-local kind id for each significant token.
     */
    @NotNull
    private char[] significantKinds;

    /**
     * Token flags for each significant token.
     */
    @NotNull
    private byte[] significantFlags;

    /**
     * Significant position of the mandatory final EOF token.
     */
    private int eofPosition;

    /**
     * Growable packed event array, empty and unused in value mode.
     */
    @NotNull
    private long[] events;

    /**
     * Number of initialized entries in {@link #events}.
     */
    private int eventCount;

    /**
     * Current significant-token position.
     */
    private int position;

    /**
     * Remaining consecutive non-consuming lookup budget.
     */
    private int fuel;

    /**
     * Monotonic consumed-token count used for cancellation polling.
     */
    private long consumeCount;

    /**
     * Monotonic fuel-burning lookup count used for cancellation polling.
     */
    private long lookupCount;

    /**
     * Nonzero marker serial source, wrapping explicitly around zero.
     */
    private int markerSerial;

    /**
     * Parser syntax errors in deterministic recording order.
     */
    @NotNull
    private final List<SyntaxError> errors = new ArrayList<>();

    /**
     * Bounded expectations recorded at the current significant position.
     */
    @NotNull
    private final ExpectedSet expected;

    /**
     * Caller-owned kind-id deduplication words used only while rendering an expected message.
     */
    @NotNull
    private final long[] renderScratch;

    /**
     * Touched render-scratch word indices used to clear only changed words.
     */
    @NotNull
    private final int[] renderScratchTouched;

    /**
     * Whether a parser-originated error remains active until a successful matching consume.
     */
    private boolean errorActive;

    /**
     * Last significant position at which a non-suppressed parser-originated error was recorded.
     */
    private int lastReportedPosition = -1;

    /**
     * Significant position whose repeated-error count is current.
     */
    private int repeatPosition = -1;

    /**
     * Lowest grammar-nesting depth reached by an error in the current repeated-error run.
     */
    private int repeatNestingDepth = -1;

    /**
     * Number of entries recorded at the current position without reaching a lower nesting depth.
     */
    private int repeatCount;

    /**
     * Every diagnostic submitted by this parse, independently of collector policy.
     */
    @NotNull
    private final List<Diagnostic> submitted = new ArrayList<>();

    /**
     * Syntax-error origin for each submitted diagnostic, or minus one for lexer and abort diagnostics.
     */
    @NotNull
    private int[] submittedOrigin = new int[16];

    /**
     * Number of initialized entries in {@link #submittedOrigin}.
     */
    private int submittedCount;

    /**
     * Diagnostics waiting for the outermost checkpoint to commit.
     */
    @NotNull
    private final List<Diagnostic> pending = new ArrayList<>();

    /**
     * Syntax-error origin for each deferred diagnostic.
     */
    @NotNull
    private int[] pendingOrigin = new int[16];

    /**
     * Open checkpoint frames in nesting order.
     */
    @NotNull
    private final List<Checkpoint> checkpoints = new ArrayList<>();

    /**
     * Event indices whose pre-checkpoint values must be restored on rewind.
     */
    @NotNull
    private int[] undoIndex = new int[16];

    /**
     * Previous packed values parallel to {@link #undoIndex}.
     */
    @NotNull
    private long[] undoValue = new long[16];

    /**
     * Number of initialized event-undo entries.
     */
    private int undoCount;

    /**
     * Cumulative recovery sets in scope nesting order.
     */
    @NotNull
    private final List<KindSet> recoveryStack = new ArrayList<>();

    /**
     * Significant positions where live expectation scopes were opened.
     */
    @NotNull
    private int[] expectationPositions = new int[4];

    /**
     * Handles parallel to {@link #expectationPositions}, used to distinguish rewound scopes from replacements.
     */
    @NotNull
    private ExpectationScope[] expectationScopes = new ExpectationScope[4];

    /**
     * Number of live expectation scopes stored in {@link #expectationPositions}.
     */
    private int expectationDepth;

    /**
     * Registry-owned empty set reused by the one-argument recovery overload.
     */
    @NotNull
    private final KindSet emptyRecoverySet;

    /**
     * Number of currently live grammar nesting scopes.
     */
    private int nestingDepth;

    /**
     * Whether the parse already emitted its one visible nesting-overflow diagnostic.
     */
    private boolean nestingOverflowReported;

    /**
     * Last raw token index consumed into an event, or minus one before the first consume.
     */
    private int lastConsumedRaw = -1;

    /**
     * Raw token index for each lexer diagnostic deferred by relexing mode.
     */
    @NotNull
    private int[] lexDiagnosticRaw = new int[0];

    /**
     * Deferred lexer diagnostics parallel to {@link #lexDiagnosticRaw}.
     */
    @NotNull
    private Diagnostic[] lexDiagnosticValue = new Diagnostic[0];

    /**
     * Index of the next deferred lexer diagnostic to submit.
     */
    private int lexDiagnosticCursor;

    /**
     * First debug-open marker retained to report creation sites.
     */
    @Nullable
    private Marker firstDebugMarker;

    /**
     * Last debug-open marker retained to report creation sites.
     */
    @Nullable
    private Marker lastDebugMarker;

    /**
     * Shared inert value-mode marker.
     */
    @NotNull
    private final Marker inertMarker;

    /**
     * Shared inert value-mode completed marker.
     */
    @NotNull
    private final CompletedMarker inertCompletedMarker;

    /**
     * Most recent accepted error proof returned by the collector.
     */
    @Nullable
    private ErrorReported errorReported;

    /**
     * Whether successful finish consumed the parser.
     */
    private boolean finished;

    /**
     * Creates a parser from already validated significant-token columns.
     *
     * @param tokens the original raw input
     * @param options the immutable options
     * @param diagnostics the open collector
     * @param significantRaw the significant-to-raw index map
     * @param significantKinds the significant kind-id column
     * @param significantFlags the significant flags column
     */
    private Parser(@NotNull final TokenInput tokens, @NotNull final ParseOptions options,
                   @NotNull final Diagnostics diagnostics, @NotNull final int[] significantRaw,
                   @NotNull final char[] significantKinds, @NotNull final byte[] significantFlags) {
        this.tokens = tokens;
        this.vocabulary = tokens.vocabulary();
        this.options = options;
        this.diagnostics = diagnostics;
        this.significantRaw = significantRaw;
        this.significantKinds = significantKinds;
        this.significantFlags = significantFlags;
        this.eofPosition = significantRaw.length - 1;
        final int registrySize = this.vocabulary.registry().size();
        final int renderWordCount = Math.max(1, (registrySize + Long.SIZE - 1) / Long.SIZE);
        this.expected = new ExpectedSet(registrySize);
        this.renderScratch = new long[renderWordCount];
        this.renderScratchTouched = new int[renderWordCount];
        this.emptyRecoverySet = KindSet.empty(this.vocabulary.registry());
        this.fuel = options.fuel();
        if (options.treeMode() == TreeMode.EVENTS) {
            final long initial = Math.min(options.maxEvents(), 2L * significantRaw.length + 16L);
            this.events = new long[(int) initial];
        } else {
            this.events = new long[0];
        }
        this.inertCompletedMarker = new CompletedMarker(this, -1, this.vocabulary.errorNode(), -1, -1);
        this.inertMarker = new Marker(this, -1, 0, -1, false, null);
    }

    /**
     * Creates a significant-token parser cursor and optionally emits existing lexer diagnostics.
     *
     * <p>The scan checks cancellation before raw token zero and at most every
     * {@value ParseOptions#CONSUME_CANCELLATION_INTERVAL} raw tokens. It copies non-trivia raw indices, ids and flags;
     * the final EOF token is always significant. When enabled, lexer diagnostics are emitted after the scan in their
     * input order and the last accepted error proof is retained.
     *
     * @param tokens the immutable or stable indexed token input ending in EOF
     * @param options the immutable parser settings
     * @param diagnostics the open synchronous diagnostic collector
     * @return a new parser at significant position zero
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the input is empty or its last token is not EOF
     */
    @NotNull
    @Contract(value = "_, _, _ -> new")
    public static Parser create(@NotNull final TokenInput tokens, @NotNull final ParseOptions options,
                                @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        final int rawCount = tokens.size();
        if (rawCount <= 0) {
            throw new IllegalArgumentException("token input must contain an EOF token");
        }
        final SyntaxKind lastKind = tokens.kind(rawCount - 1);
        if (!lastKind.isEof()) {
            throw new IllegalArgumentException("last token must be EOF, found " + lastKind.qualifiedName());
        }

        int capacity = Math.min(rawCount, 16);
        if (capacity == 0) {
            capacity = 1;
        }
        int[] raw = new int[capacity];
        char[] kinds = new char[capacity];
        byte[] flags = new byte[capacity];
        int significantCount = 0;
        for (int rawIndex = 0; rawIndex < rawCount; rawIndex++) {
            if ((rawIndex & (ParseOptions.CONSUME_CANCELLATION_INTERVAL - 1)) == 0) {
                options.cancellation().checkCancelled();
            }
            final SyntaxKind kind = tokens.kind(rawIndex);
            if (!kind.isTrivia()) {
                if (significantCount == raw.length) {
                    final int grown = Math.min(rawCount, Math.max(16, raw.length * 2));
                    raw = Arrays.copyOf(raw, grown);
                    kinds = Arrays.copyOf(kinds, grown);
                    flags = Arrays.copyOf(flags, grown);
                }
                raw[significantCount] = rawIndex;
                kinds[significantCount] = (char) kind.id();
                flags[significantCount] = (byte) tokens.flags(rawIndex);
                significantCount++;
            }
        }
        if (significantCount == 0) {
            throw new IllegalArgumentException("token input has no significant EOF token");
        }
        final Parser parser = new Parser(tokens, options, diagnostics,
                Arrays.copyOf(raw, significantCount), Arrays.copyOf(kinds, significantCount),
                Arrays.copyOf(flags, significantCount));
        if (options.emitsLexDiagnostics() && options.relexing()
                && tokens instanceof TokenBuffer buffer && buffer.hasDiagnostics()) {
            parser.collectLexDiagnostics(buffer, 0);
        } else if (options.emitsLexDiagnostics()) {
            final List<Diagnostic> tokenDiagnostics = tokens.diagnostics();
            for (int index = 0; index < tokenDiagnostics.size(); index++) {
                parser.checkProportionalCancellation(index);
                parser.emitOrDefer(tokenDiagnostics.get(index), -1);
            }
        }
        return parser;
    }

    /**
     * Returns the original raw token input.
     *
     * @return the exact input supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public TokenInput tokens() {
        return this.tokens;
    }

    /**
     * Returns the vocabulary governing kinds, EOF and error nodes.
     *
     * @return {@code tokens().vocabulary()}
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the immutable parser configuration.
     *
     * @return the exact options supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public ParseOptions options() {
        return this.options;
    }

    /**
     * Returns the current significant token kind and burns one fuel unit.
     *
     * @return the current kind, including EOF at the final position
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public SyntaxKind current() {
        return this.classify(this.position, false);
    }

    /**
     * Returns a lookahead significant kind and burns one fuel unit.
     *
     * <p>Lookahead beyond the significant sequence is clamped to EOF.
     *
     * @param lookahead the non-negative distance from the current position
     * @return the looked-up kind or EOF beyond the input
     * @throws IllegalArgumentException if {@code lookahead} is negative
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public SyntaxKind nth(@Range(from = 0, to = Integer.MAX_VALUE) final int lookahead) {
        this.requireLookahead(lookahead);
        return this.classify(this.absoluteLookahead(lookahead), false);
    }

    /**
     * Tests the current kind and records the query as an expectation for tracing.
     *
     * @param kind a kind from this parser's registry
     * @return {@code true} when the current kind has the same registry-local id
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean at(@NotNull final SyntaxKind kind) {
        this.requireKind(kind, "kind");
        final boolean hidden = this.expectationsHidden();
        if (!hidden) {
            this.expected.recordKind(kind.id());
        }
        return this.classify(this.position, !hidden).id() == kind.id();
    }

    /**
     * Tests whether the current kind belongs to an immutable set and records an expectation for tracing.
     *
     * @param kinds a set built against this parser's registry
     * @return {@code true} when the current kind id is a member
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if the set belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @SuppressWarnings("ReferenceEquality")
    public boolean atAny(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        if (kinds.registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("kind set belongs to a foreign registry");
        }
        final boolean hidden = this.expectationsHidden();
        if (!hidden) {
            this.expected.recordSet(kinds);
        }
        return kinds.containsId(this.classify(this.position, !hidden).id());
    }

    /**
     * Tests a lookahead kind, recording only zero-distance queries as expectations for tracing.
     *
     * @param lookahead the non-negative distance from the current position
     * @param kind a kind from this parser's registry
     * @return {@code true} when the looked-up kind has the supplied id
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if lookahead is negative or the kind belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean nthAt(@Range(from = 0, to = Integer.MAX_VALUE) final int lookahead,
                         @NotNull final SyntaxKind kind) {
        this.requireLookahead(lookahead);
        this.requireKind(kind, "kind");
        final boolean recording = lookahead == 0 && !this.expectationsHidden();
        if (recording) {
            this.expected.recordKind(kind.id());
        }
        return this.classify(this.absoluteLookahead(lookahead), recording).id() == kind.id();
    }

    /**
     * Performs a heuristic lookahead kind test without recording an expectation.
     *
     * @param lookahead the non-negative distance from the current position
     * @param kind a kind from this parser's registry
     * @return {@code true} when the looked-up kind has the supplied id
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if lookahead is negative or the kind belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean peekIs(@Range(from = 0, to = Integer.MAX_VALUE) final int lookahead,
                          @NotNull final SyntaxKind kind) {
        this.requireLookahead(lookahead);
        this.requireKind(kind, "kind");
        return this.classify(this.absoluteLookahead(lookahead), false).id() == kind.id();
    }

    /**
     * Tests whether two through eight adjacent significant tokens form a glued token sequence.
     *
     * <p>Every supplied kind, including {@code glued}, must be a token kind from this parser's registry. The query is
     * true only when all source kinds match, no member is EOF and each preceding member carries
     * {@link TokenFlags#JOINT_WITH_NEXT}. It consumes and records nothing but burns one fuel unit.
     *
     * @param glued the token kind that a matching sequence would record
     * @param first the first source token kind
     * @param rest the remaining one through seven source token kinds
     * @return {@code true} exactly when the complete sequence is present and joint
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if a kind is foreign or the total arity is outside two through eight
     * @throws GrammarException with {@code AN0292} if a supplied kind is not a token kind
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean atGlued(@NotNull final SyntaxKind glued, @NotNull final SyntaxKind first,
                           @NotNull final SyntaxKind... rest) {
        Objects.requireNonNull(rest, "rest");
        final int count = rest.length + 1;
        if (count < 2 || count > 8) {
            throw new IllegalArgumentException("glued token arity must be in [2, 8]: " + count);
        }
        this.requireTokenKind(glued, "atGlued(...) needs token kinds");
        this.requireTokenKind(first, "atGlued(...) needs token kinds");
        for (int index = 0; index < rest.length; index++) {
            this.requireTokenKind(Objects.requireNonNull(rest[index], "rest[" + index + "]"),
                    "atGlued(...) needs token kinds");
        }
        final SyntaxKind current = this.classify(this.position, false);
        if ((long) this.position + count > this.eofPosition || current.id() != first.id()) {
            return false;
        }
        for (int index = 0; index < rest.length; index++) {
            if (this.significantKind(this.position + index + 1).id() != rest[index].id()) {
                return false;
            }
        }
        for (int index = 0; index < count - 1; index++) {
            if ((this.significantFlags(this.position + index) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether the cursor is at the mandatory final EOF token without burning fuel.
     *
     * @return {@code true} exactly at the EOF significant position
     * @throws IllegalStateException if the parser was finished
     */
    public boolean atEof() {
        this.requireActive();
        return this.position == this.eofPosition;
    }

    /**
     * Returns a kind at an absolute significant position without burning fuel.
     *
     * <p>Positions at or beyond the significant count return EOF, supporting bounded raw scans. Negative positions are
     * rejected rather than clamped.
     *
     * @param position the absolute significant-token position
     * @return the indexed kind or EOF beyond the input
     * @throws IndexOutOfBoundsException if {@code position} is negative
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public SyntaxKind kindAt(@Range(from = 0, to = Integer.MAX_VALUE) final int position) {
        this.requireActive();
        if (position < 0) {
            throw new IndexOutOfBoundsException("significant position must be non-negative: " + position);
        }
        return this.significantKind(position);
    }

    /**
     * Returns the current significant-token position without burning fuel.
     *
     * @return a non-negative index no greater than the EOF position
     * @throws IllegalStateException if the parser was finished
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int position() {
        this.requireActive();
        return this.position;
    }

    /**
     * Returns the input index of the current significant token without burning fuel.
     *
     * <p>The returned index uses the same coordinate space as {@link Token#index()}. At the end of input it is the EOF
     * token's index. The value remains consistent after {@link #relexFrom(ModeStack, Lexer)} rebuilds the significant
     * token columns. A grammar that remaps the current token with {@link #bumpRemap(SyntaxKind)} can capture this index
     * first and use it with {@link #tokens()} to construct a token carrying the consumed source range.
     *
     * @return the current significant token's index in the complete token input
     * @throws IllegalStateException if the parser was finished
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int currentIndex() {
        this.requireActive();
        return this.significantRaw[this.position];
    }

    /**
     * Returns the current token flags and burns one fuel unit.
     *
     * @return a combination contained by {@link TokenFlags#ALL}
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public int currentFlags() {
        this.burnLookup();
        return this.significantFlags(this.position);
    }

    /**
     * Returns the current token's inclusive UTF-16 unit offset and burns one fuel unit.
     *
     * @return the non-negative current raw token start
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int currentStart() {
        this.burnLookup();
        return this.tokens.start(this.currentRaw());
    }

    /**
     * Returns the current token's exclusive UTF-16 unit offset and burns one fuel unit.
     *
     * @return the current raw token end
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int currentEnd() {
        this.burnLookup();
        return this.tokens.end(this.currentRaw());
    }

    /**
     * Returns the current token's source span and burns one fuel unit.
     *
     * @return a half-open span in the token's own source unit
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public Span currentSpan() {
        this.burnLookup();
        return this.currentSpanDirect();
    }

    /**
     * Returns the zero-width insertion span used when a required token is missing at the current position.
     *
     * <p>At position zero the span starts at the current token, including EOF for an empty input. After consumption it
     * starts at the end of the preceding significant token. The source unit is always the unit of the token that
     * supplies
     * that offset. The same span labels {@code AN0200} from failed {@link #expect(SyntaxKind)} and
     * {@link #take(SyntaxKind)} calls and from {@link #errorExpected()} when expectations are available. The operation
     * consumes nothing, burns no fuel and takes constant time.
     *
     * @return the current zero-width missing-token insertion point
     * @throws IllegalStateException if the parser was finished
     * @see #take(SyntaxKind)
     */
    @NotNull
    @Contract(pure = true)
    public Span insertionSpan() {
        this.requireActive();
        return this.insertionSpanDirect();
    }

    /**
     * Returns the current token's exact spelling and burns one fuel unit.
     *
     * @return the raw token text, empty for a zero-width token
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public String currentText() {
        this.burnLookup();
        return this.tokens.text(this.currentRaw());
    }

    /**
     * Compares the current token spelling without requiring allocation from optimized inputs and burns one fuel unit.
     *
     * @param text the complete expected spelling
     * @return {@code true} when the current token text is equal
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean currentTextEquals(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        this.burnLookup();
        return this.tokens.textEquals(this.currentRaw(), text);
    }

    /**
     * Tests the current token's exact spelling and records that spelling as an expected display label.
     *
     * <p>The label is enclosed in backticks. The test burns one fuel unit, consumes nothing and returns false at EOF
     * for every non-empty spelling.
     *
     * @param text the complete expected spelling
     * @return {@code true} when the current raw token has exactly {@code text}
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean atText(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        this.requireActive();
        if (!this.expectationsHidden()) {
            this.expected.recordLabel('`' + text + '`');
        }
        this.burnLookup();
        return this.position != this.eofPosition && this.tokens.textEquals(this.currentRaw(), text);
    }

    /**
     * Adds a grammar-level label such as {@code expression} to the current expected set.
     *
     * <p>Recording consumes no fuel. At most eight distinct labels and 32 total expectation records are retained at one
     * position; later labels are ignored.
     *
     * @param label the complete display text rendered verbatim
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalStateException if the parser was finished
     */
    public void expected(@NotNull final String label) {
        Objects.requireNonNull(label, "label");
        this.requireActive();
        if (!this.expectationsHidden()) {
            this.expected.recordLabel(label);
        }
    }

    /**
     * Records one label and hides later expectations at the current significant position until the scope closes.
     *
     * <p>The scope gives a grammar one name for a construct whose implementation probes several alternatives. While its
     * innermost live scope remains at the cursor position, {@link #at(SyntaxKind)}, {@link #atAny(KindSet)},
     * zero-distance
     * {@link #nthAt(int, SyntaxKind)}, {@link #atText(String)}, {@link #expected(String)} and nested calls to this
     * method
     * keep their answers and fuel costs but add no expectation. Expectations recorded before the call remain, and the
     * supplied label is added unless an outer scope already hides recording at the same position.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=expectingLabel :
     * try (ExpectationScope ignored = parser.expecting("value")) {
     *     parser.at(kind(RecoveryKind.NUMBER));
     *     parser.at(kind(RecoveryKind.IDENT));
     * }
     * parser.errorExpected();
     * return diagnostics.finish().get(0).message().toPlainString();
     * }
     * <!-- @formatter:on -->
     *
     * <p>Consuming a token resumes ordinary recording at the new position, and rewinding to the opening position hides
     * it again. Scopes close in last-in-first-out order and are intended for try-with-resources. Closing twice does
     * nothing. Checkpoint rewind removes scopes opened inside the frame but does not revive a handle closed inside it.
     * Opening costs amortized constant time and changes no cursor, event or fuel state.
     *
     * @param label the non-blank display text rendered verbatim
     * @return a new live expectation scope
     * @throws NullPointerException if {@code label} is {@code null}
     * @throws IllegalArgumentException if {@code label} is blank
     * @throws IllegalStateException if the parser was finished
     * @see ExpectationScope
     */
    @NotNull
    public ExpectationScope expecting(@NotNull final String label) {
        Objects.requireNonNull(label, "label");
        if (label.isBlank()) {
            throw new IllegalArgumentException("label must not be blank");
        }
        this.requireActive();
        if (!this.expectationsHidden()) {
            this.expected.recordLabel(label);
        }
        if (this.expectationDepth == this.expectationPositions.length) {
            this.expectationPositions = Arrays.copyOf(
                    this.expectationPositions, this.expectationPositions.length * 2);
            this.expectationScopes = Arrays.copyOf(this.expectationScopes, this.expectationScopes.length * 2);
        }
        final ExpectationScope scope = new ExpectationScope(this, this.expectationDepth + 1);
        this.expectationPositions[this.expectationDepth] = this.position;
        this.expectationScopes[this.expectationDepth++] = scope;
        return scope;
    }

    /**
     * Consumes the current significant token with its original kind.
     *
     * @throws GrammarException with {@code AN0290} when called at EOF
     * @throws GrammarException with {@code AN0206} when the event limit is exhausted
     * @throws IllegalStateException if the parser was finished
     */
    public void bump() {
        this.requireActive();
        if (this.position == this.eofPosition) {
            throw this.grammarException(ParseCodes.NO_PROGRESS, "bump() at end of input");
        }
        this.consume(this.significantKind(this.position), 1, true);
    }

    /**
     * Consumes the current significant token while recording another token kind.
     *
     * @param kind a token kind from this parser's registry
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0292} if {@code kind} is not a token kind
     * @throws GrammarException with {@code AN0290} when called at EOF
     * @throws GrammarException with {@code AN0206} when the event limit is exhausted
     * @throws IllegalStateException if the parser was finished
     */
    public void bumpRemap(@NotNull final SyntaxKind kind) {
        this.requireActive();
        this.requireTokenKind(kind, "bumpRemap(...) needs a token kind");
        if (this.position == this.eofPosition) {
            throw this.grammarException(ParseCodes.NO_PROGRESS, "bumpRemap(...) at end of input");
        }
        this.consume(kind, 1, true);
    }

    /**
     * Consumes two through eight source-adjacent significant tokens as one recorded token.
     *
     * @param glued the token kind recorded for the group
     * @param count the significant-token count from two through eight
     * @throws NullPointerException if {@code glued} is {@code null}
     * @throws IllegalArgumentException if {@code glued} is foreign or {@code count} is outside two through eight
     * @throws GrammarException with {@code AN0292} if the kind is not a token, the group reaches EOF or a pair is not
     *         joint
     * @throws GrammarException with {@code AN0206} when the event limit is exhausted
     * @throws IllegalStateException if the parser was finished
     */
    public void bumpGlued(@NotNull final SyntaxKind glued, @Range(from = 2, to = 8) final int count) {
        this.requireActive();
        if (count < 2 || count > 8) {
            throw new IllegalArgumentException("glued token count must be in [2, 8]: " + count);
        }
        this.requireTokenKind(glued, "bumpGlued(...) needs a token kind");
        if ((long) this.position + count > this.eofPosition) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    "glue runs past the end of the input");
        }
        for (int index = 0; index < count - 1; index++) {
            if ((this.significantFlags(this.position + index) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                        "tokens at positions " + (this.position + index) + " and "
                                + (this.position + index + 1) + " are not joint");
            }
        }
        this.consume(glued, count, true);
    }

    /**
     * Consumes the current token only when it has the supplied kind.
     *
     * <p>EOF is never consumed and returns {@code false}. Every test burns one lookup unit; successful consumption
     * then resets fuel.
     *
     * @param kind a kind from this parser's registry
     * @return {@code true} when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0291} when the test exhausts fuel
     * @throws GrammarException with {@code AN0206} when recording exceeds the event limit
     * @throws IllegalStateException if the parser was finished
     */
    public boolean eat(@NotNull final SyntaxKind kind) {
        this.requireActive();
        this.requireKind(kind, "kind");
        final SyntaxKind current = this.classify(this.position, true);
        if (this.position == this.eofPosition || current.id() != kind.id()) {
            return false;
        }
        this.consume(current, 1, true);
        return true;
    }

    /**
     * Consumes a required token or reports {@code AN0200} without consuming on mismatch.
     *
     * <p>The kind is recorded as an expectation and the test burns one fuel unit. EOF is never consumed, including when
     * {@code kind} is the vocabulary's EOF kind. A successful non-EOF match ends cascade suppression.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=expectRecovery :
     * final ParseResult<String> result = Parsing.parse(
     *         tokens, parser -> parser, parser -> {
     *             parser.expect(kind(RecoveryKind.IDENT));
     *             parser.expect(kind(RecoveryKind.SEMI));
     *             return "declaration";
     *         });
     * final Diagnostic diagnostic = result.diagnostics().getFirst();
     * return result.status() + ": " + diagnostic.message().toPlainString();
     * }
     * <!-- @formatter:on -->
     *
     * @param kind a kind from this parser's registry
     * @return {@code true} only when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public boolean expect(@NotNull final SyntaxKind kind) {
        final boolean matched = this.at(kind);
        if (matched && this.position != this.eofPosition) {
            this.consume(kind, 1, true);
            return true;
        }
        this.recordExpectedError("unexpected " + this.describeCurrentToken());
        return false;
    }

    /**
     * Consumes and returns a required token or returns a zero-width missing-token value after reporting {@code AN0200}.
     *
     * <p>A matching token retains its raw input index and source range. A missing token has index {@code -1}, the
     * requested kind and the same zero-width insertion point used by the diagnostic.
     *
     * @param kind a kind from this parser's registry
     * @return the consumed token or a non-null missing-token sentinel
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public Token take(@NotNull final SyntaxKind kind) {
        if (this.expect(kind)) {
            final int raw = this.significantRaw[this.position - 1];
            return new Token(kind, raw, this.tokens.start(raw), this.tokens.end(raw));
        }
        final Span insertion = this.insertionSpanDirect();
        return new Token(kind, -1, insertion.start(), insertion.end());
    }

    /**
     * Records an unexpected-token diagnostic at the current token.
     *
     * <p>The diagnostic uses {@code AN0201}. It is cascade-suppressed when another parser error remains active or was
     * already emitted at this or a later significant position. Recording consumes no token and no fuel.
     *
     * @param message the complete lower-case diagnostic message
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public void error(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        this.requireActive();
        final Message bound = ParseCodes.UNEXPECTED_TOKEN.template().bind(Arg.text("message", message));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.UNEXPECTED_TOKEN, bound)
                .label(Label.primary(this.currentSpanDirect())).build();
        this.recordSyntaxError(diagnostic, false);
    }

    /**
     * Records a caller-selected coded diagnostic at the current token.
     *
     * <p>The code's default severity is preserved. Parser cascade suppression applies exactly as for
     * {@link #error(String)}. Recording consumes no token and no fuel.
     *
     * @param code the diagnostic code from any code space
     * @param message a message completely bound for {@code code}
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public void error(@NotNull final DiagnosticCode code, @NotNull final Message message) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        this.requireActive();
        final Diagnostic diagnostic = Diagnostic.builder(code, message)
                .label(Label.primary(this.currentSpanDirect())).build();
        this.recordSyntaxError(diagnostic, false);
    }

    /**
     * Reports the expectations accumulated by {@link #at(SyntaxKind)}, {@link #atAny(KindSet)},
     * {@link #nthAt(int, SyntaxKind)}, {@link #atText(String)} and {@link #expected(String)}.
     *
     * <p>A non-empty set produces {@code AN0200} at the zero-width insertion point. An empty set produces
     * {@code AN0201} on the current token. At most 32 records are retained, so the {@code or N more} count may
     * under-report when a grammar probes more distinct alternatives. Recording consumes no token and no fuel and may be
     * cascade-suppressed.
     *
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public void errorExpected() {
        this.requireActive();
        this.recordExpectedError("unexpected " + this.describeCurrentToken());
    }

    /**
     * Records {@code AN0201} and consumes one unexpected token inside an error node.
     *
     * <p>The ERROR event precedes the TOKEN event. At EOF only the diagnostic is recorded. Recovery consumption does
     * not end an active cascade and burns no lookup fuel.
     *
     * @param message the complete diagnostic message
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public void bumpError(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        this.requireActive();
        if (this.position == this.eofPosition) {
            this.error(message);
            return;
        }
        final Marker marker = this.open();
        this.error(message);
        this.consume(this.significantKind(this.position), 1, false);
        marker.complete(this.vocabulary.errorNode());
    }

    /**
     * Records a fully built grammar diagnostic without participating in parser cascade suppression.
     *
     * <p>The diagnostic is never cascade-suppressed, does not activate suppression for later parser errors and does not
     * move the last parser-error position. It is still represented by a {@link SyntaxError}, counted by the repeated
     * error bound and removed by checkpoint rewind.
     *
     * @param diagnostic the immutable diagnostic to submit
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public void report(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.requireActive();
        this.recordSyntaxError(diagnostic, true);
    }

    /**
     * Pushes a cumulative recovery-token set until the returned scope closes.
     *
     * <p>Nested scopes union their sets, costing time proportional to the registry bitset size per push. Scopes close
     * in last-in-first-out order and are intended for try-with-resources.
     *
     * @param kinds a set built against this parser's registry
     * @return a new open recovery scope
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if the set belongs to another registry
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public RecoveryScope recoverAt(@NotNull final KindSet kinds) {
        this.requireActive();
        this.requireKindSet(kinds, "kinds");
        final KindSet cumulative = this.recoveryStack.isEmpty()
                ? kinds : this.recoveryStack.getLast().union(kinds);
        this.recoveryStack.add(cumulative);
        return new RecoveryScope(this, this.recoveryStack.size());
    }

    /**
     * Tests whether the current token belongs to the cumulative recovery set.
     *
     * <p>The classification burns one fuel unit and records no expectation. With no open recovery scope the result is
     * false.
     *
     * @return {@code true} when an open scope's cumulative set contains the current kind
     * @throws GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    public boolean atRecovery() {
        final int id = this.classify(this.position, false).id();
        return !this.recoveryStack.isEmpty() && this.recoveryStack.getLast().containsId(id);
    }

    /**
     * Recovers one token unless the cursor is already at a recovery boundary.
     *
     * <p>EOF, the cumulative scope set, {@code extra} and every close bracket are boundaries. At a boundary the method
     * reports accumulated expectations, consumes nothing and returns false. Otherwise it records {@code AN0201}, wraps
     * one token in an error node and returns true. Recovery consumption does not end an active cascade. Classification
     * burns one fuel unit.
     *
     * @param message the fallback message when no expected token was recorded
     * @param extra additional boundary kinds for this call
     * @return {@code true} only when one unexpected token was wrapped and consumed
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code extra} belongs to another registry
     * @throws GrammarException with {@code AN0291} when the classification exhausts fuel
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public boolean recover(@NotNull final String message, @NotNull final KindSet extra) {
        Objects.requireNonNull(message, "message");
        this.requireActive();
        this.requireKindSet(extra, "extra");
        final SyntaxKind kind = this.classify(this.position, false);
        final int id = kind.id();
        final boolean scoped = !this.recoveryStack.isEmpty()
                && this.recoveryStack.getLast().containsId(id);
        if (this.position == this.eofPosition || scoped || extra.containsId(id)
                || this.vocabulary.isCloseBracket(id)) {
            this.recordExpectedError(message);
            return false;
        }
        final Marker marker = this.open();
        final Message bound = ParseCodes.UNEXPECTED_TOKEN.template().bind(Arg.text("message", message));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.UNEXPECTED_TOKEN, bound)
                .label(Label.primary(this.currentSpanDirect())).build();
        this.recordSyntaxError(diagnostic, false);
        this.consume(kind, 1, false);
        marker.complete(this.vocabulary.errorNode());
        return true;
    }

    /**
     * Recovers one token using only the cumulative recovery scopes and close brackets as boundaries.
     *
     * @param message the fallback message when no expected token was recorded
     * @return {@code true} only when one unexpected token was wrapped and consumed
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws GrammarException with {@code AN0291} when the classification exhausts fuel
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws IllegalStateException if the parser was finished
     */
    public boolean recover(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        return this.recover(message, this.emptyRecoverySet);
    }

    /**
     * Skips significant tokens to the next cumulative recovery token while balancing brackets.
     *
     * <p>Recovery tokens inside a balanced bracket group do not stop the scan. An unmatched closer that is not itself
     * in the recovery set is consumed. The skipped region is wrapped in one error node with one {@code AN0201}
     * diagnostic.
     * EOF and a recovery token at the current position return zero without recording. Work and cancellation checks are
     * linear in the number of skipped significant tokens; fuel is unchanged.
     *
     * @param message the complete diagnostic message for a non-empty skipped region
     * @return the number of consumed significant tokens, never including EOF
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested during the scan
     * @throws IllegalStateException if the parser was finished
     */
    public int skipToRecovery(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        this.requireActive();
        if (this.position == this.eofPosition) {
            return 0;
        }
        final KindSet recovery = this.recoveryStack.isEmpty() ? null : this.recoveryStack.getLast();
        final int currentId = this.significantKinds[this.position];
        if (recovery != null && recovery.containsId(currentId)) {
            return 0;
        }
        this.options.cancellation().checkCancelled();
        int scan = this.position;
        int bracketDepth = 0;
        while (scan < this.eofPosition) {
            this.checkProportionalCancellation(scan - this.position);
            final int id = this.significantKinds[scan];
            if (bracketDepth == 0 && recovery != null && recovery.containsId(id)) {
                break;
            }
            if (this.vocabulary.isOpenBracket(id)) {
                bracketDepth++;
            } else if (this.vocabulary.isCloseBracket(id) && bracketDepth > 0) {
                bracketDepth--;
            }
            scan++;
        }
        final int count = scan - this.position;
        if (count == 0) {
            return 0;
        }
        final Span anchor = this.regionSpan(this.position, scan);
        final Message bound = ParseCodes.UNEXPECTED_TOKEN.template().bind(Arg.text("message", message));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.UNEXPECTED_TOKEN, bound)
                .label(Label.primary(anchor)).build();
        final Marker marker = this.open();
        this.recordSyntaxError(diagnostic, false);
        for (int index = 0; index < count; index++) {
            this.checkProportionalCancellation(index);
            this.consume(this.significantKind(this.position), 1, false);
        }
        marker.complete(this.vocabulary.errorNode());
        return count;
    }

    /**
     * Opens a marker at the current significant position.
     *
     * @return a fresh event-mode marker or the shared inert value-mode marker
     * @throws GrammarException with {@code AN0206} when the event limit is exhausted
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public Marker open() {
        this.requireActive();
        if (this.options.treeMode() == TreeMode.NONE) {
            final ParseTracer tracer = this.options.tracer();
            if (tracer != null) {
                tracer.open(-1);
            }
            return this.inertMarker;
        }
        final Marker marker = this.openEventMarker(this.position, false);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.open(marker.eventIndex());
        }
        return marker;
    }

    /**
     * Enters one guarded grammar-nesting level or skips an over-deep group.
     *
     * <p>At or below {@link ParseOptions#maxNesting()} the returned live scope increments {@link #depth()} until close.
     * One level beyond the limit reports {@code AN0202} at most once visibly, records later overflows as suppressed
     * syntax errors and wraps the offending balanced group, one token or EOF position in an error node. The grammar
     * must not recurse when the returned scope reports {@link NestingScope#overflowed()}.
     *
     * @return a new live or overflowed nesting scope
     * @throws GrammarException with {@code AN0293} after too many errors at one position without reaching
     *         a lower grammar-nesting depth
     * @throws GrammarException with {@code AN0206} when event recording exceeds the limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested while scanning a group
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public NestingScope nest() {
        this.requireActive();
        if (this.nestingDepth < this.options.maxNesting()) {
            this.nestingDepth++;
            return new NestingScope(this, this.nestingDepth, false);
        }
        final int count = this.overflowGroupCount();
        final Span anchor = count == 0 ? this.currentSpanDirect()
                : this.regionSpan(this.position, this.position + count);
        final Message message = ParseCodes.NESTING_TOO_DEEP.template().bind(
                Arg.number("limit", this.options.maxNesting()));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.NESTING_TOO_DEEP, message)
                .label(Label.primary(anchor)).build();
        final Marker marker = this.open();
        if (this.nestingOverflowReported) {
            this.recordSuppressedSyntaxError(diagnostic, false);
        } else {
            this.nestingOverflowReported = true;
            this.recordSyntaxError(diagnostic, false, false);
        }
        for (int index = 0; index < count; index++) {
            this.checkProportionalCancellation(index);
            this.consume(this.significantKind(this.position), 1, false);
        }
        marker.complete(this.vocabulary.errorNode());
        return new NestingScope(this, -1, true);
    }

    /**
     * Returns the number of currently live grammar-nesting scopes.
     *
     * @return a non-negative depth no greater than the configured maximum
     * @throws IllegalStateException if the parser was finished
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        this.requireActive();
        return this.nestingDepth;
    }

    /**
     * Captures one speculative parser frame and burns one fuel unit.
     *
     * <p>Diagnostics recorded while any checkpoint is open are deferred. An outermost close commits pending diagnostics
     * in record order. {@link #rewind(Checkpoint)} removes this frame's diagnostics and state changes. Diagnostics
     * recorded after the rewind remain pending until the frame closes. Checkpoints close in last-in-first-out order.
     *
     * @return a new innermost open checkpoint
     * @throws GrammarException with {@code AN0291} when creation exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    public Checkpoint checkpoint() {
        this.requireActive();
        this.burnLookup();
        final Checkpoint checkpoint = new Checkpoint(this, this.position, this.eventCount, this.errors.size(),
                this.pending.size(), this.undoCount, this.expected.snapshot(), this.errorActive,
                this.lastReportedPosition, this.repeatPosition, this.repeatNestingDepth, this.repeatCount,
                this.nestingDepth, this.nestingOverflowReported, this.recoveryStack.size(), this.expectationDepth,
                this.lastConsumedRaw, this.lexDiagnosticCursor, this.fuel,
                this.checkpoints.size() + 1);
        this.checkpoints.add(checkpoint);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.checkpoint(this.position);
        }
        return checkpoint;
    }

    /**
     * Restores every parser field captured by the innermost open checkpoint.
     *
     * <p>A frame may be rewound once and remains open until closed. Markers completed, abandoned or preceded inside the
     * branch are restored through an event undo log. Fuel becomes the smaller of its current and captured values.
     *
     * @param checkpoint the innermost live frame owned by this parser
     * @throws NullPointerException if {@code checkpoint} is {@code null}
     * @throws IllegalStateException if the frame is foreign, closed, already rewound or not innermost
     * @throws IllegalStateException if the parser was finished
     */
    public void rewind(@NotNull final Checkpoint checkpoint) {
        this.requireActive();
        Objects.requireNonNull(checkpoint, "checkpoint");
        if (checkpoint.parser != this) {
            throw new IllegalStateException("checkpoint belongs to another parser");
        }
        if (checkpoint.isClosed()) {
            throw new IllegalStateException("checkpoint is closed");
        }
        if (this.checkpoints.isEmpty() || this.checkpoints.getLast() != checkpoint) {
            throw new IllegalStateException("checkpoint is not the innermost open checkpoint");
        }
        if (checkpoint.isRewound()) {
            throw new IllegalStateException("checkpoint already rewound");
        }
        for (int index = this.undoCount - 1; index >= checkpoint.undoCount; index--) {
            this.events[this.undoIndex[index]] = this.undoValue[index];
        }
        this.undoCount = checkpoint.undoCount;
        this.eventCount = checkpoint.eventCount;
        while (this.errors.size() > checkpoint.errorCount) {
            this.errors.removeLast();
        }
        while (this.pending.size() > checkpoint.pendingEmissionCount) {
            this.pending.removeLast();
        }
        this.position = checkpoint.position;
        this.errorActive = checkpoint.errorActive;
        this.lastReportedPosition = checkpoint.lastReportedPosition;
        this.repeatPosition = checkpoint.repeatPosition;
        this.repeatNestingDepth = checkpoint.repeatNestingDepth;
        this.repeatCount = checkpoint.repeatCount;
        this.nestingDepth = checkpoint.nestingDepth;
        this.nestingOverflowReported = checkpoint.nestingOverflowReported;
        this.lastConsumedRaw = checkpoint.lastConsumedRaw;
        this.lexDiagnosticCursor = checkpoint.lexDiagnosticCursor;
        while (this.recoveryStack.size() > checkpoint.recoveryDepth) {
            this.recoveryStack.removeLast();
        }
        if (this.expectationDepth > checkpoint.expectationDepth) {
            Arrays.fill(this.expectationScopes, checkpoint.expectationDepth, this.expectationDepth, null);
            this.expectationDepth = checkpoint.expectationDepth;
        }
        this.expected.restore(checkpoint.expected);
        this.fuel = Math.min(this.fuel, checkpoint.fuel);
        checkpoint.markRewound();
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.rewind(this.position);
        }
    }

    /**
     * Relexes the unconsumed suffix from explicit lexer modes and rebuilds significant-token columns.
     *
     * <p>The operation requires {@link ParseOptions#withRelexing(boolean) relexing} and a {@link TokenBuffer}. It is
     * forbidden while a checkpoint is open. The restart advances over unconsumed virtual tokens sharing the last
     * consumed token's offset so
     * {@link Tokenizer#relexFrom(TokenBuffer, int, ModeStack, Lexer, LexOptions)} cannot move backward across an
     * event-referenced token. Existing events, errors, markers and cascade state remain unchanged.
     * Cost is linear in the raw input size, and one fuel unit bounds repeated relexing.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=relexContextSwitch :
     * final ParseResult<Void> result = Parsing.parseTree(
     *         tokens, kind(RecoveryKind.ROOT), options, Diagnostics.create(),
     *         parser -> parser, parser -> {
     *             parser.expect(kind(RecoveryKind.IDENT));
     *             parser.relexFrom(BASE_MODES, CONTEXTUAL_LEXER);
     *             while (!parser.atEof()) {
     *                 parser.bump();
     *             }
     *         });
     * return Objects.requireNonNull(result.events()).dump();
     * }
     * <!-- @formatter:on -->
     *
     * @param modes lexer modes active at the restart offset
     * @param lexer the lexer used for the replacement suffix
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if relexing is disabled, the input is not a token buffer, a checkpoint is open or
     *         the parser was finished
     * @throws GrammarException with {@code AN0291} when the operation exhausts fuel
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if the lexer violates its contract under
     *         {@link de.splatgames.aether.nodes.lex.GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    public void relexFrom(@NotNull final ModeStack modes, @NotNull final Lexer lexer) {
        Objects.requireNonNull(modes, "modes");
        Objects.requireNonNull(lexer, "lexer");
        this.requireActive();
        if (!this.options.relexing()) {
            throw new IllegalStateException("relexing is disabled: use ParseOptions.withRelexing(true)");
        }
        if (!(this.tokens instanceof TokenBuffer buffer)) {
            throw new IllegalStateException("relexing requires TokenBuffer input, found "
                    + this.tokens.getClass().getName());
        }
        if (!this.checkpoints.isEmpty()) {
            throw new IllegalStateException("a checkpoint is open");
        }
        this.burnLookup();
        this.options.cancellation().checkCancelled();
        int restart = this.lastConsumedRaw < 0 ? 0 : this.lastConsumedRaw + 1;
        while (restart > 0 && restart < buffer.size() - 1
                && buffer.start(restart) == buffer.start(restart - 1)) {
            restart++;
        }
        LexOptions lexOptions = LexOptions.defaults()
                .withCancellation(this.options.cancellation())
                .withContractPolicy(this.options.grammarBugPolicy())
                .withLookahead(buffer.hasLookahead());
        if (buffer.hasStates()) {
            lexOptions = lexOptions.withStates(buffer.modeTable());
        } else {
            lexOptions = lexOptions.withoutStates();
        }
        final TokenBuffer relexed = Tokenizer.relexFrom(buffer, restart, modes, lexer, lexOptions);
        this.rebuildSignificantColumns(relexed, restart);
        this.tokens = relexed;
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.relex(relexed);
        }
        if (this.options.emitsLexDiagnostics()) {
            this.collectLexDiagnostics(relexed, this.lastConsumedRaw + 1);
        } else {
            this.lexDiagnosticRaw = new int[0];
            this.lexDiagnosticValue = new Diagnostic[0];
            this.lexDiagnosticCursor = 0;
        }
        this.expected.clear();
    }

    /**
     * Returns the most recent collector proof produced by lexer or parser diagnostic emission.
     *
     * @return the last non-null proof, or {@code null} when no effective error was accepted
     */
    @Nullable
    @Contract(pure = true)
    public ErrorReported errorReported() {
        return this.errorReported;
    }

    /**
     * Reports whether the parser recorded any syntax-error table entry.
     *
     * @return {@code true} after the first parser error, independently of collector suppression
     */
    @Contract(pure = true)
    public boolean hasErrors() {
        return !this.errors.isEmpty();
    }

    /**
     * Returns the number of syntax-error entries recorded so far.
     *
     * <p>Every table entry counts, including cascade-suppressed errors, diagnostics recorded through
     * {@link #report(Diagnostic)} and resource-limit errors. Rewinding a {@link Checkpoint} restores the count captured
     * by that checkpoint. Unlike emitted diagnostic counts, this value therefore detects a speculative branch that
     * failed while cascade suppression was active. Finalization can increase the count when it records trailing input.
     * The value remains available after {@link #finish()}.
     *
     * @return the number of recorded syntax-error entries
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int errorCount() {
        return this.errors.size();
    }

    /**
     * Requires that at least one significant token was consumed since a saved position.
     *
     * @param since a prior value returned by {@link #position()}
     * @throws IllegalArgumentException if {@code since} is negative or greater than the current position
     * @throws GrammarException with {@code AN0290} when the position is unchanged
     * @throws IllegalStateException if the parser was finished
     */
    public void requireAdvanced(@Range(from = 0, to = Integer.MAX_VALUE) final int since) {
        this.requireActive();
        if (since < 0 || since > this.position) {
            throw new IllegalArgumentException("since must be in [0, " + this.position + "]: " + since);
        }
        if (since == this.position) {
            throw this.grammarException(ParseCodes.NO_PROGRESS,
                    "no token was consumed since position " + since);
        }
    }

    /**
     * Finalizes event recording, validates invariants and returns an immutable replay artifact.
     *
     * <p>Event mode requires exactly one completed top-level node. Open markers, no root or multiple roots are grammar
     * lifecycle failures reported as {@link IllegalStateException}. Unexpected trailing significant input records
     * {@code AN0203} unless partial-input mode is enabled. Remaining significant tokens and EOF are inserted inside the
     * root before its FINISH event, with an error node around unexpected trailing input. An invocation consumes the
     * parser even when finalization throws.
     *
     * @return immutable right-sized parse events and error-table snapshots
     * @throws IllegalStateException if called twice, a marker remains open, the root count is not one or a validated
     *         event invariant fails
     * @throws GrammarException with {@code AN0206} if final insertion exceeds the event limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested during finalization
     */
    @NotNull
    public ParseEvents finish() {
        this.requireActive();
        if (!this.checkpoints.isEmpty()) {
            throw new IllegalStateException(this.checkpoints.size() + " checkpoint(s) still open");
        }
        if (!this.recoveryStack.isEmpty()) {
            throw new IllegalStateException(this.recoveryStack.size() + " recovery scope(s) still open");
        }
        if (this.expectationDepth != 0) {
            throw new IllegalStateException(this.expectationDepth + " expectation scope(s) still open");
        }
        if (this.nestingDepth != 0) {
            throw new IllegalStateException(this.nestingDepth + " nesting scope(s) still open");
        }
        this.finished = true;
        this.options.cancellation().checkCancelled();
        this.advanceLexDiagnostics(this.tokens.size());
        if (this.options.treeMode() == TreeMode.NONE) {
            if (this.position < this.eofPosition && !this.options.partialInput()) {
                this.recordTrailingInput();
            }
            return new ParseEvents(this.tokens, new long[0], Arrays.copyOf(this.significantRaw,
                    this.significantRaw.length), this.errors);
        }

        this.requireNoOpenMarkers();
        final int rootFinish = this.requireSingleRoot();
        final boolean trailing = this.position < this.eofPosition;
        final boolean wrapTrailing = trailing && !this.options.partialInput();
        long trailingErrorEvent = 0L;
        if (wrapTrailing) {
            this.recordTrailingInput();
            trailingErrorEvent = this.events[--this.eventCount];
        }
        final int trailingCount = this.eofPosition - this.position;
        final int insertionCount = trailingCount + 1 + (wrapTrailing ? 3 : 0);
        this.ensureAdditionalCapacity(insertionCount);
        this.adjustForwardParentsForInsertion(rootFinish, insertionCount);
        System.arraycopy(this.events, rootFinish, this.events, rootFinish + insertionCount,
                this.eventCount - rootFinish);
        int output = rootFinish;
        if (wrapTrailing) {
            this.events[output++] = EventCodec.start(this.vocabulary.errorNode().id() + 1, 0);
            this.events[output++] = trailingErrorEvent;
        }
        for (int significant = this.position; significant < this.eofPosition; significant++) {
            this.checkProportionalCancellation(significant - this.position);
            this.events[output++] = EventCodec.token(this.significantKinds[significant], 1);
        }
        if (wrapTrailing) {
            this.events[output++] = EventCodec.finishEvent();
        }
        this.events[output] = EventCodec.token(this.significantKinds[this.eofPosition], 1);
        this.eventCount += insertionCount;
        this.validateEvents();

        return new ParseEvents(this.tokens, Arrays.copyOf(this.events, this.eventCount),
                Arrays.copyOf(this.significantRaw, this.significantRaw.length), this.errors);
    }

    /**
     * Returns diagnostics submitted by this parse in deterministic submission order.
     *
     * @return the parser-owned live list used only by the package driver
     */
    @NotNull
    List<Diagnostic> submittedDiagnostics() {
        return this.submitted;
    }

    /**
     * Returns syntax-error origins parallel to the submitted diagnostic list.
     *
     * @return a right-sized origin snapshot; minus one denotes a lexer or abort diagnostic
     */
    @NotNull
    int[] submittedOrigins() {
        return Arrays.copyOf(this.submittedOrigin, this.submittedCount);
    }

    /**
     * Returns the mutable parser-owned syntax-error table for package-level result assembly.
     *
     * @return errors in record order
     */
    @NotNull
    List<SyntaxError> syntaxErrors() {
        return this.errors;
    }

    /**
     * Returns the current significant position without enforcing the active lifecycle.
     *
     * @return the position reached before success or abort
     */
    int lastPosition() {
        return this.position;
    }

    /**
     * Reports whether at least one non-EOF significant token exists.
     *
     * @return {@code true} when the copied significant sequence contains input before EOF
     */
    boolean hasSignificantInput() {
        return this.eofPosition > 0;
    }

    /**
     * Converts a parser failure into a fresh lossless global-failure event stream.
     *
     * @param outerNode the outer node kind used by the fallback tree
     * @param failure the parser exception whose diagnostic is submitted
     * @return fallback events in event mode or an empty event artifact in value mode
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code outerNode} belongs to another registry
     * @throws GrammarException with {@code AN0292} if {@code outerNode} is not a node kind
     */
    @NotNull
    ParseEvents abortEvents(@NotNull final SyntaxKind outerNode, @NotNull final GrammarException failure) {
        Objects.requireNonNull(failure, "failure");
        this.requireKind(outerNode, "outerNode");
        if (!outerNode.isNode()) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    "abort fallback needs a node kind, got " + outerNode.display());
        }
        this.finished = true;
        this.pending.clear();
        this.checkpoints.clear();
        this.recoveryStack.clear();
        Arrays.fill(this.expectationScopes, 0, this.expectationDepth, null);
        this.expectationDepth = 0;
        this.nestingDepth = 0;
        this.undoCount = 0;
        this.advanceLexDiagnostics(this.tokens.size());
        this.emitOrDefer(failure.diagnostic(), -1);
        if (this.options.treeMode() == TreeMode.NONE) {
            return new ParseEvents(this.tokens, new long[0], Arrays.copyOf(this.significantRaw,
                    this.significantRaw.length), List.of());
        }
        this.options.cancellation().checkCancelled();
        final long[] fallback = new long[this.eofPosition + 5];
        int output = 0;
        fallback[output++] = EventCodec.start(outerNode.id() + 1, 0);
        fallback[output++] = EventCodec.start(this.vocabulary.errorNode().id() + 1, 0);
        for (int significant = 0; significant < this.eofPosition; significant++) {
            this.checkProportionalCancellation(significant);
            fallback[output++] = EventCodec.token(this.significantKinds[significant], 1);
        }
        fallback[output++] = EventCodec.finishEvent();
        fallback[output++] = EventCodec.token(this.significantKinds[this.eofPosition], 1);
        fallback[output] = EventCodec.finishEvent();
        return new ParseEvents(this.tokens, fallback, Arrays.copyOf(this.significantRaw,
                this.significantRaw.length), List.of());
    }

    /**
     * Returns a bounded cursor, event-count and mode summary without dumping syntax.
     *
     * @return a string such as {@code Parser[position=3/18, events=27, mode=EVENTS]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Parser[position=" + this.position + "/" + this.eofPosition + ", events=" + this.eventCount
                + ", mode=" + this.options.treeMode() + "]";
    }

    /**
     * Completes an ordinary marker or updates the shared inert completed marker.
     *
     * @param marker the marker receiving the public call
     * @param kind the validated non-null candidate node kind
     * @return a new completed marker or the shared inert instance
     */
    @NotNull
    CompletedMarker completeMarker(@NotNull final Marker marker, @NotNull final SyntaxKind kind) {
        this.requireActive();
        this.requireKind(kind, "kind");
        if (!kind.isNode()) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    "complete(...) needs a node kind, got " + kind.display());
        }
        if (this.options.treeMode() == TreeMode.NONE) {
            this.inertCompletedMarker.updateInert(kind);
            final ParseTracer tracer = this.options.tracer();
            if (tracer != null) {
                tracer.complete(-1, kind);
            }
            return this.inertCompletedMarker;
        }
        this.requireOpenMarker(marker);
        this.append(EventCodec.finishEvent());
        this.recordEventUndo(marker.eventIndex());
        this.events[marker.eventIndex()] = EventCodec.start(kind.id() + 1, 0);
        marker.markCompleted();
        if (this.checkpoints.isEmpty()) {
            this.untrackDebugMarker(marker);
        }
        final CompletedMarker completed = new CompletedMarker(
                this, marker.eventIndex(), kind, marker.startPosition(), this.position);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.complete(marker.eventIndex(), kind);
        }
        return completed;
    }

    /**
     * Abandons an ordinary marker or performs the value-mode no-op.
     *
     * @param marker the marker receiving the public call
     */
    void abandonMarker(@NotNull final Marker marker) {
        this.requireActive();
        if (this.options.treeMode() == TreeMode.NONE) {
            final ParseTracer tracer = this.options.tracer();
            if (tracer != null) {
                tracer.abandon(-1);
            }
            return;
        }
        this.requireOpenMarker(marker);
        if (marker.eventIndex() == this.eventCount - 1 && !marker.fromPrecede()
                && (this.checkpoints.isEmpty()
                || marker.eventIndex() >= this.checkpoints.getLast().eventCount)) {
            this.eventCount--;
        } else {
            this.recordEventUndo(marker.eventIndex());
            this.events[marker.eventIndex()] = EventCodec.start(0, 0);
        }
        marker.markAbandoned();
        if (this.checkpoints.isEmpty()) {
            this.untrackDebugMarker(marker);
        }
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.abandon(marker.eventIndex());
        }
    }

    /**
     * Creates a forward-linked parent marker around a completed node.
     *
     * @param completed the completed node receiving the public call
     * @return a new parent marker or the shared inert marker
     */
    @NotNull
    Marker precede(@NotNull final CompletedMarker completed) {
        this.requireActive();
        if (this.options.treeMode() == TreeMode.NONE) {
            final ParseTracer tracer = this.options.tracer();
            if (tracer != null) {
                tracer.precede(-1, -1);
            }
            return this.inertMarker;
        }
        final int index = completed.eventIndex();
        if (index < 0 || index >= this.eventCount || EventCodec.tag(this.events[index]) != EventCodec.TAG_START
                || EventCodec.kindField(this.events[index]) != completed.kind().id() + 1) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED, "marker invalidated");
        }
        if (EventCodec.low(this.events[index]) != 0) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    "node already has a preceding parent");
        }
        final Marker parent = this.openEventMarker(completed.startPosition(), true);
        this.recordEventUndo(index);
        this.events[index] = EventCodec.start(EventCodec.kindField(this.events[index]),
                parent.eventIndex() - index);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.precede(index, parent.eventIndex());
        }
        return parent;
    }

    /**
     * Closes one recovery scope or accepts cleanup after checkpoint rewind removed it.
     *
     * @param depth the one-based stack depth established by the scope
     * @throws IllegalStateException if a deeper recovery scope remains live
     */
    void closeRecoveryScope(final int depth) {
        this.requireActive();
        final int actual = this.recoveryStack.size();
        if (actual < depth) {
            return;
        }
        if (actual != depth) {
            throw new IllegalStateException("recovery scopes must close in LIFO order: expected depth "
                    + actual + ", actual " + depth);
        }
        this.recoveryStack.removeLast();
    }

    /**
     * Closes one expectation scope or accepts cleanup after checkpoint rewind removed it.
     *
     * @param depth the one-based stack depth established by the scope
     * @param scope the exact handle established at {@code depth}
     * @throws IllegalStateException if a deeper expectation scope remains live or the parser was finished
     */
    void closeExpectationScope(final int depth, @NotNull final ExpectationScope scope) {
        this.requireActive();
        final int actual = this.expectationDepth;
        if (actual < depth || this.expectationScopes[depth - 1] != scope) {
            return;
        }
        if (actual != depth) {
            throw new IllegalStateException("expectation scopes must close in LIFO order: expected depth "
                    + actual + ", actual " + depth);
        }
        this.expectationScopes[--this.expectationDepth] = null;
    }

    /**
     * Closes one live nesting scope or accepts cleanup after checkpoint rewind removed it.
     *
     * @param depth the one-based live depth established by the scope
     * @throws IllegalStateException if a deeper nesting scope remains live
     */
    void closeNestingScope(final int depth) {
        this.requireActive();
        if (this.nestingDepth < depth) {
            return;
        }
        if (this.nestingDepth != depth) {
            throw new IllegalStateException("nesting scopes must close in LIFO order: expected depth "
                    + this.nestingDepth + ", actual " + depth);
        }
        this.nestingDepth--;
    }

    /**
     * Removes one innermost checkpoint and commits deferred diagnostics when appropriate.
     *
     * @param checkpoint the frame whose public close method was invoked
     * @throws IllegalStateException if the frame is foreign or not innermost
     */
    void closeCheckpoint(@NotNull final Checkpoint checkpoint) {
        this.requireActive();
        if (checkpoint.parser != this) {
            throw new IllegalStateException("checkpoint belongs to another parser");
        }
        if (this.checkpoints.isEmpty() || this.checkpoints.getLast() != checkpoint) {
            throw new IllegalStateException("checkpoints must close in LIFO order");
        }
        final boolean outermost = this.checkpoints.size() == 1;
        this.checkpoints.removeLast();
        if (!outermost) {
            return;
        }
        final List<Diagnostic> committed = List.copyOf(this.pending);
        final int[] origins = Arrays.copyOf(this.pendingOrigin, this.pending.size());
        this.pending.clear();
        for (int index = 0; index < committed.size(); index++) {
            this.emitOrDefer(committed.get(index), origins[index]);
        }
        this.undoCount = 0;
        this.pruneDebugMarkers();
    }

    /**
     * Removes debug-retained markers whose events were committed terminal or truncated by rewind.
     *
     * <p>Marker completion and abandonment stay linked while any checkpoint is open because a later outer rewind can
     * make their START events open again. Once the outer frame closes, event state is final and the linked list can be
     * reconciled in one bounded pass.
     */
    private void pruneDebugMarkers() {
        if (!this.options.debug()) {
            return;
        }
        Marker marker = this.firstDebugMarker;
        while (marker != null) {
            final Marker next = marker.debugNext;
            final int index = marker.eventIndex();
            final boolean open = index >= 0 && index < this.eventCount
                    && EventCodec.tag(this.events[index]) == EventCodec.TAG_START
                    && EventCodec.kindField(this.events[index]) == 0
                    && EventCodec.low(this.events[index]) == marker.serial();
            if (!open) {
                this.untrackDebugMarker(marker);
            }
            marker = next;
        }
    }

    /**
     * Creates and appends one event-mode START marker without firing a tracer callback.
     *
     * @param startPosition the significant position attributed to the marker
     * @param fromPrecede whether an earlier START will point to the new event
     * @return a fresh marker
     */
    @NotNull
    private Marker openEventMarker(final int startPosition, final boolean fromPrecede) {
        final int serial = this.nextMarkerSerial();
        final int eventIndex = this.eventCount;
        this.append(EventCodec.start(0, serial));
        final String site = this.options.debug() ? captureCreationSite() : null;
        final Marker marker = new Marker(this, eventIndex, serial, startPosition, fromPrecede, site);
        if (this.options.debug()) {
            this.trackDebugMarker(marker);
        }
        return marker;
    }

    /**
     * Returns a nonzero 31-bit serial, explicitly skipping zero after wraparound.
     *
     * @return a value from one through {@link Integer#MAX_VALUE}
     */
    private int nextMarkerSerial() {
        this.markerSerial = (this.markerSerial + 1) & Integer.MAX_VALUE;
        if (this.markerSerial == 0) {
            this.markerSerial = 1;
        }
        return this.markerSerial;
    }

    /**
     * Verifies both local marker state and the serial-bearing START event.
     *
     * @param marker the marker to verify
     * @throws GrammarException with {@code AN0292} if the marker is no longer open
     */
    private void requireOpenMarker(@NotNull final Marker marker) {
        final int index = marker.eventIndex();
        if (index < 0 || index >= this.eventCount
                || EventCodec.tag(this.events[index]) != EventCodec.TAG_START
                || EventCodec.kindField(this.events[index]) != 0
                || EventCodec.low(this.events[index]) != marker.serial()) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    "marker already completed, abandoned or invalidated");
        }
    }

    /**
     * Consumes a validated non-EOF significant-token group and records one TOKEN event in event mode.
     *
     * @param kind the final recorded token kind
     * @param count the significant-token count
     * @param clearsErrorActive whether this is a successful grammar match that ends cascade suppression
     */
    private void consume(@NotNull final SyntaxKind kind, final int count, final boolean clearsErrorActive) {
        this.checkConsumeCancellation(count);
        if (this.options.treeMode() == TreeMode.EVENTS) {
            this.append(EventCodec.token(kind.id(), count));
        }
        final int before = this.position;
        this.lastConsumedRaw = this.significantRaw[this.position + count - 1];
        this.position += count;
        this.consumeCount += count;
        this.fuel = this.options.fuel();
        this.expected.clear();
        if (clearsErrorActive) {
            this.errorActive = false;
        }
        this.advanceLexDiagnostics(this.lastConsumedRaw + 1);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.consume(before, kind, count);
        }
    }

    /**
     * Defers every collected lexer diagnostic before one raw-token boundary.
     *
     * @param rawExclusive the first raw token whose diagnostics remain pending
     */
    private void advanceLexDiagnostics(final int rawExclusive) {
        while (this.lexDiagnosticCursor < this.lexDiagnosticRaw.length
                && this.lexDiagnosticRaw[this.lexDiagnosticCursor] < rawExclusive) {
            this.emitOrDefer(this.lexDiagnosticValue[this.lexDiagnosticCursor], -1);
            this.lexDiagnosticCursor++;
        }
    }

    /**
     * Rebuilds the deferred per-token lexer-diagnostic sequence in raw and attachment order.
     *
     * @param buffer the current immutable token buffer
     * @param consumedRawExclusive the first raw token whose diagnostics remain pending
     */
    private void collectLexDiagnostics(@NotNull final TokenBuffer buffer, final int consumedRawExclusive) {
        final int diagnosticCount = buffer.diagnostics().size();
        if (diagnosticCount == 0) {
            this.lexDiagnosticRaw = new int[0];
            this.lexDiagnosticValue = new Diagnostic[0];
            this.lexDiagnosticCursor = 0;
            return;
        }
        final int[] rawColumn = new int[diagnosticCount];
        final Diagnostic[] valueColumn = new Diagnostic[diagnosticCount];
        int output = 0;
        this.options.cancellation().checkCancelled();
        for (int raw = 0; raw < buffer.size(); raw++) {
            this.checkProportionalCancellation(raw);
            final List<Diagnostic> diagnosticsAtToken = buffer.diagnostics(raw);
            for (int index = 0; index < diagnosticsAtToken.size(); index++) {
                rawColumn[output] = raw;
                valueColumn[output] = diagnosticsAtToken.get(index);
                output++;
            }
        }
        this.lexDiagnosticRaw = rawColumn;
        this.lexDiagnosticValue = valueColumn;
        int cursor = 0;
        while (cursor < rawColumn.length && rawColumn[cursor] < consumedRawExclusive) {
            cursor++;
        }
        this.lexDiagnosticCursor = cursor;
    }

    /**
     * Rebuilds significant-token columns after a suffix relex while preserving the raw prefix.
     *
     * @param relexed the replacement token buffer
     * @param restartRaw the first replaceable raw token index
     */
    private void rebuildSignificantColumns(@NotNull final TokenBuffer relexed, final int restartRaw) {
        final int[] raw = new int[relexed.size()];
        final char[] kinds = new char[relexed.size()];
        final byte[] flags = new byte[relexed.size()];
        int output = 0;
        for (int index = 0; index < this.significantRaw.length
                && this.significantRaw[index] < restartRaw; index++) {
            raw[output] = this.significantRaw[index];
            kinds[output] = this.significantKinds[index];
            flags[output] = this.significantFlags[index];
            output++;
        }
        for (int rawIndex = restartRaw; rawIndex < relexed.size(); rawIndex++) {
            this.checkProportionalCancellation(rawIndex - restartRaw);
            final SyntaxKind kind = relexed.kind(rawIndex);
            if (!kind.isTrivia()) {
                raw[output] = rawIndex;
                kinds[output] = (char) kind.id();
                flags[output] = (byte) relexed.flags(rawIndex);
                output++;
            }
        }
        this.significantRaw = Arrays.copyOf(raw, output);
        this.significantKinds = Arrays.copyOf(kinds, output);
        this.significantFlags = Arrays.copyOf(flags, output);
        this.eofPosition = output - 1;
    }

    /**
     * Returns how many tokens one over-deep nesting request must wrap and skip.
     *
     * @return zero at EOF, one for a non-opener or a balanced-group prefix through its closer
     */
    private int overflowGroupCount() {
        if (this.position == this.eofPosition) {
            return 0;
        }
        final int firstId = this.significantKinds[this.position];
        if (!this.vocabulary.isOpenBracket(firstId)) {
            return 1;
        }
        this.options.cancellation().checkCancelled();
        int depth = 0;
        int scan = this.position;
        while (scan < this.eofPosition) {
            this.checkProportionalCancellation(scan - this.position);
            final int id = this.significantKinds[scan];
            if (this.vocabulary.isOpenBracket(id)) {
                depth++;
            } else if (this.vocabulary.isCloseBracket(id) && depth > 0) {
                depth--;
            }
            scan++;
            if (depth == 0) {
                break;
            }
        }
        return scan - this.position;
    }

    /**
     * Records a previous packed event value when a checkpoint can observe the mutation.
     *
     * @param index the event index about to be mutated
     */
    private void recordEventUndo(final int index) {
        if (this.checkpoints.isEmpty() || index >= this.checkpoints.getLast().eventCount) {
            return;
        }
        if (this.undoCount == this.undoIndex.length) {
            this.undoIndex = Arrays.copyOf(this.undoIndex, this.undoIndex.length * 2);
            this.undoValue = Arrays.copyOf(this.undoValue, this.undoValue.length * 2);
        }
        this.undoIndex[this.undoCount] = index;
        this.undoValue[this.undoCount] = this.events[index];
        this.undoCount++;
    }

    /**
     * Checks cancellation before a consume crossing the fixed interval boundary.
     *
     * @param count the pending consumed-token count
     */
    private void checkConsumeCancellation(final int count) {
        final long next = this.consumeCount + count;
        if (this.consumeCount / ParseOptions.CONSUME_CANCELLATION_INTERVAL
                != next / ParseOptions.CONSUME_CANCELLATION_INTERVAL) {
            this.options.cancellation().checkCancelled();
        }
    }

    /**
     * Performs one fuel-burning classification and optional tracer observation.
     *
     * @param absolutePosition the non-negative absolute position, clamped by {@link #significantKind(int)}
     * @param recordedExpectation whether the tracer sees an expectation-producing query
     * @return the classified kind
     */
    @NotNull
    private SyntaxKind classify(final int absolutePosition, final boolean recordedExpectation) {
        this.burnLookup();
        final SyntaxKind kind = this.significantKind(absolutePosition);
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.peek(absolutePosition, kind, recordedExpectation);
        }
        return kind;
    }

    /**
     * Charges one remaining fuel unit and performs the periodic lookup cancellation check.
     *
     * @throws GrammarException with {@code AN0291} when the budget is or becomes zero
     */
    private void burnLookup() {
        this.requireActive();
        this.lookupCount++;
        if ((this.lookupCount & (ParseOptions.LOOKUP_CANCELLATION_INTERVAL - 1L)) == 0) {
            this.options.cancellation().checkCancelled();
        }
        if (this.fuel <= 1) {
            this.fuel = 0;
            throw this.grammarException(ParseCodes.OUT_OF_FUEL,
                    "the non-consuming lookup budget was exhausted");
        }
        this.fuel--;
    }

    /**
     * Computes a non-overflowing absolute lookahead position.
     *
     * @param lookahead the validated non-negative lookahead
     * @return the exact sum or {@link Integer#MAX_VALUE} on overflow
     */
    private int absoluteLookahead(final int lookahead) {
        final long absolute = (long) this.position + lookahead;
        return absolute > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) absolute;
    }

    /**
     * Validates a non-negative lookahead argument.
     *
     * @param lookahead the candidate distance
     * @throws IllegalArgumentException if {@code lookahead} is negative
     */
    private void requireLookahead(final int lookahead) {
        if (lookahead < 0) {
            throw new IllegalArgumentException("lookahead must be non-negative: " + lookahead);
        }
    }

    /**
     * Validates registry ownership for one syntax kind.
     *
     * @param kind the candidate kind
     * @param parameter the parameter name used for null rejection
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the kind belongs to another registry
     */
    @SuppressWarnings("ReferenceEquality")
    private void requireKind(@NotNull final SyntaxKind kind, @NotNull final String parameter) {
        Objects.requireNonNull(kind, parameter);
        if (kind.registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("foreign syntax kind " + kind.qualifiedName());
        }
    }

    /**
     * Validates registry ownership for one immutable kind set.
     *
     * @param kinds the candidate set
     * @param parameter the parameter name used for null rejection
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if the set belongs to another registry
     */
    @SuppressWarnings("ReferenceEquality")
    private void requireKindSet(@NotNull final KindSet kinds, @NotNull final String parameter) {
        Objects.requireNonNull(kinds, parameter);
        if (kinds.registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("kind set belongs to a foreign registry");
        }
    }

    /**
     * Validates registry ownership and token category for a grammar operation.
     *
     * @param kind the candidate token kind
     * @param detail the grammar-contract detail on category mismatch
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the kind belongs to another registry
     * @throws GrammarException with {@code AN0292} if the kind is not a token
     */
    private void requireTokenKind(@NotNull final SyntaxKind kind, @NotNull final String detail) {
        this.requireKind(kind, "kind");
        if (!kind.isToken()) {
            throw this.grammarException(ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                    detail + ", got " + kind.display());
        }
    }

    /**
     * Returns a significant kind, clamping positions at and above the copied sequence to EOF.
     *
     * @param absolutePosition the non-negative absolute position
     * @return the copied kind or EOF
     */
    @NotNull
    private SyntaxKind significantKind(final int absolutePosition) {
        final int clamped = absolutePosition >= this.significantKinds.length
                ? this.eofPosition : absolutePosition;
        return this.vocabulary.registry().kind(this.significantKinds[clamped]);
    }

    /**
     * Returns unsigned copied flags at a significant position.
     *
     * @param absolutePosition the in-range significant position
     * @return the complete token flag combination
     */
    private int significantFlags(final int absolutePosition) {
        return Byte.toUnsignedInt(this.significantFlags[absolutePosition]);
    }

    /**
     * Returns the raw token index at the current significant position.
     *
     * @return an in-range raw token index
     */
    private int currentRaw() {
        return this.significantRaw[this.position];
    }

    /**
     * Builds the current raw token span without fuel or lifecycle checks.
     *
     * @return a new source span
     */
    @NotNull
    private Span currentSpanDirect() {
        final int raw = this.currentRaw();
        return Span.of(this.tokens.unitId(raw), this.tokens.start(raw), this.tokens.end(raw));
    }

    /**
     * Appends one event after enforcing the configured absolute limit and growing geometrically.
     *
     * @param event the packed event
     * @throws GrammarException with {@code AN0206} when the limit is full
     */
    private void append(final long event) {
        if (this.eventCount == this.options.maxEvents()) {
            throw this.grammarException(ParseCodes.INPUT_TOO_LARGE,
                    "the configured event limit was reached");
        }
        if (this.eventCount == this.events.length) {
            final long grown = Math.min(this.options.maxEvents(), Math.max(16L, 2L * this.events.length));
            this.events = Arrays.copyOf(this.events, (int) grown);
        }
        this.events[this.eventCount++] = event;
    }

    /**
     * Extends forward-parent distances whose targets move across the finish insertion boundary.
     *
     * <p>An abandoned marker created by {@link CompletedMarker#precede()} can leave its tombstone after the sole root's
     * FINISH event. Inserting EOF before that FINISH shifts the tombstone but not the preceded START, so the relative
     * distance must grow by the same insertion count.
     *
     * @param insertionIndex the old root FINISH event index
     * @param insertionCount the number of events inserted at that index
     */
    private void adjustForwardParentsForInsertion(final int insertionIndex, final int insertionCount) {
        for (int index = 0; index < insertionIndex; index++) {
            this.checkProportionalCancellation(index);
            final long event = this.events[index];
            if (EventCodec.tag(event) != EventCodec.TAG_START || EventCodec.kindField(event) == 0) {
                continue;
            }
            final int distance = EventCodec.low(event);
            if (distance != 0 && index + distance >= insertionIndex) {
                this.events[index] = EventCodec.start(EventCodec.kindField(event), distance + insertionCount);
            }
        }
    }

    /**
     * Ensures one bulk insertion fits the configured limit and backing array.
     *
     * @param additional the positive event count to insert
     * @throws GrammarException with {@code AN0206} when the final count exceeds the limit
     */
    private void ensureAdditionalCapacity(final int additional) {
        final long required = (long) this.eventCount + additional;
        if (required > this.options.maxEvents()) {
            throw this.grammarException(ParseCodes.INPUT_TOO_LARGE,
                    "finishing the parse would exceed the configured event limit");
        }
        if (required > this.events.length) {
            long grown = Math.max(16L, this.events.length);
            while (grown < required) {
                grown = Math.min(this.options.maxEvents(), grown * 2L);
            }
            this.events = Arrays.copyOf(this.events, (int) grown);
        }
    }

    /**
     * Builds, records, traces and emits the unexpected-trailing-input diagnostic.
     *
     * @return the new syntax-error table index
     */
    private int recordTrailingInput() {
        final int firstRaw = this.significantRaw[this.position];
        final int lastRaw = this.significantRaw[this.eofPosition - 1];
        final Span anchor;
        if (this.tokens.unitId(firstRaw) == this.tokens.unitId(lastRaw)) {
            anchor = Span.of(this.tokens.unitId(firstRaw), this.tokens.start(firstRaw), this.tokens.end(lastRaw));
        } else {
            anchor = Span.of(this.tokens.unitId(firstRaw), this.tokens.start(firstRaw), this.tokens.end(firstRaw));
        }
        final SyntaxKind foundKind = this.significantKind(this.position);
        final String found = TokenText.describe(foundKind, this.tokens.text(firstRaw));
        final Message message = ParseCodes.UNEXPECTED_TRAILING_INPUT.template().bind(Arg.text("found", found));
        final Diagnostic diagnostic = Diagnostic.builder(ParseCodes.UNEXPECTED_TRAILING_INPUT, message)
                .label(Label.primary(anchor)).build();
        return this.recordSyntaxError(diagnostic, false);
    }

    /**
     * Records one parser or grammar-reported error at the current position.
     *
     * @param diagnostic the completed diagnostic
     * @param fromGrammarReport whether the grammar supplied the complete diagnostic
     * @return the new syntax-error table index
     */
    private int recordSyntaxError(@NotNull final Diagnostic diagnostic, final boolean fromGrammarReport) {
        return this.recordSyntaxError(diagnostic, fromGrammarReport, this.position == this.eofPosition, false);
    }

    /**
     * Records one parser error with explicit end-of-input classification.
     *
     * @param diagnostic the completed diagnostic
     * @param fromGrammarReport whether the grammar supplied the complete diagnostic
     * @param atEndOfInput whether status classification treats the entry as lying at EOF
     * @return the new syntax-error table index
     */
    private int recordSyntaxError(@NotNull final Diagnostic diagnostic, final boolean fromGrammarReport,
                                  final boolean atEndOfInput) {
        return this.recordSyntaxError(diagnostic, fromGrammarReport, atEndOfInput, false);
    }

    /**
     * Records an entry that must remain cascade-suppressed independently of current cascade state.
     *
     * @param diagnostic the completed diagnostic
     * @param atEndOfInput whether status classification treats the entry as lying at EOF
     * @return the new syntax-error table index
     */
    private int recordSuppressedSyntaxError(@NotNull final Diagnostic diagnostic, final boolean atEndOfInput) {
        return this.recordSyntaxError(diagnostic, false, atEndOfInput, true);
    }

    /**
     * Implements syntax-error bounds, cascade state, event recording, tracing and diagnostic submission.
     *
     * <p>An error at a lower grammar-nesting depth starts a new repeated-error run for the position because recovery is
     * unwinding. An error at the same or a deeper depth continues the run, so repeatedly entering and leaving a scope
     * cannot evade the bound.
     *
     * @param diagnostic the completed diagnostic
     * @param fromGrammarReport whether cascade suppression is bypassed in both directions
     * @param atEndOfInput whether status classification treats the entry as lying at EOF
     * @param forceSuppressed whether emission is forbidden regardless of cascade state
     * @return the new syntax-error table index
     */
    private int recordSyntaxError(@NotNull final Diagnostic diagnostic, final boolean fromGrammarReport,
                                  final boolean atEndOfInput, final boolean forceSuppressed) {
        if (this.position != this.repeatPosition || this.nestingDepth < this.repeatNestingDepth) {
            this.repeatPosition = this.position;
            this.repeatNestingDepth = this.nestingDepth;
            this.repeatCount = 1;
        } else {
            this.repeatCount++;
        }
        if (this.repeatCount > this.options.repeatedErrorThreshold()) {
            throw this.grammarException(ParseCodes.REPEATED_ERRORS,
                    "too many errors were recorded without consuming a token or unwinding nesting");
        }
        final boolean suppressed = forceSuppressed || (!fromGrammarReport
                && (this.errorActive || this.position <= this.lastReportedPosition));
        final SyntaxError error = new SyntaxError(
                diagnostic, this.position, suppressed, atEndOfInput, fromGrammarReport);
        final int index = this.errors.size();
        this.errors.add(error);
        if (this.options.treeMode() == TreeMode.EVENTS) {
            this.append(EventCodec.error(index));
        }
        final ParseTracer tracer = this.options.tracer();
        if (tracer != null) {
            tracer.error(error);
        }
        if (!suppressed) {
            if (!fromGrammarReport) {
                this.lastReportedPosition = this.position;
            }
            this.emitOrDefer(diagnostic, index);
        }
        if (!fromGrammarReport) {
            this.errorActive = true;
        }
        return index;
    }

    /**
     * Submits immediately outside speculation or appends to the parser's deferred queue.
     *
     * @param diagnostic the diagnostic to submit exactly once on commit
     * @param origin the syntax-error table index, or minus one for lexer and abort diagnostics
     */
    private void emitOrDefer(@NotNull final Diagnostic diagnostic, final int origin) {
        if (!this.checkpoints.isEmpty()) {
            final int index = this.pending.size();
            this.ensurePendingOriginCapacity(index + 1);
            this.pendingOrigin[index] = origin;
            this.pending.add(diagnostic);
            return;
        }
        this.ensureSubmittedOriginCapacity(this.submittedCount + 1);
        this.submittedOrigin[this.submittedCount++] = origin;
        this.submitted.add(diagnostic);
        final ErrorReported proof = this.diagnostics.emit(diagnostic);
        if (proof != null) {
            this.errorReported = proof;
        }
    }

    /**
     * Grows the submitted-origin column geometrically.
     *
     * @param required the required initialized capacity
     */
    private void ensureSubmittedOriginCapacity(final int required) {
        if (required > this.submittedOrigin.length) {
            this.submittedOrigin = Arrays.copyOf(this.submittedOrigin,
                    Math.max(required, this.submittedOrigin.length * 2));
        }
    }

    /**
     * Grows the pending-origin column geometrically.
     *
     * @param required the required initialized capacity
     */
    private void ensurePendingOriginCapacity(final int required) {
        if (required > this.pendingOrigin.length) {
            this.pendingOrigin = Arrays.copyOf(this.pendingOrigin,
                    Math.max(required, this.pendingOrigin.length * 2));
        }
    }

    /**
     * Records an expected-token diagnostic or the supplied unexpected-token fallback.
     *
     * @param fallback the complete AN0201 message used when no expectation exists
     * @return the new syntax-error table index
     */
    private int recordExpectedError(@NotNull final String fallback) {
        final Diagnostic diagnostic;
        if (this.expected.isEmpty()) {
            final Message message = ParseCodes.UNEXPECTED_TOKEN.template().bind(Arg.text("message", fallback));
            diagnostic = Diagnostic.builder(ParseCodes.UNEXPECTED_TOKEN, message)
                    .label(Label.primary(this.currentSpanDirect())).build();
        } else {
            final String expectedDescription = this.expected.describe(
                    this.vocabulary.registry(), this.renderScratch, this.renderScratchTouched);
            final Message message = ParseCodes.EXPECTED_TOKEN.template().bind(
                    Arg.text("expected", expectedDescription), Arg.text("found", this.describeCurrentToken()));
            diagnostic = Diagnostic.builder(ParseCodes.EXPECTED_TOKEN, message)
                    .label(Label.primary(this.insertionSpanDirect())).build();
        }
        return this.recordSyntaxError(diagnostic, false);
    }

    /**
     * Returns the current token's diagnostic display without burning fuel.
     *
     * @return a fixed-kind display, EOF phrase or quoted spelling excerpt
     */
    @NotNull
    private String describeCurrentToken() {
        final int raw = this.currentRaw();
        return TokenText.describe(this.significantKind(this.position), this.tokens.text(raw));
    }

    /**
     * Computes the zero-width insertion point after the previous significant token or at token zero's start.
     *
     * @return a zero-width span in the chosen token's source unit
     */
    @NotNull
    private Span insertionSpanDirect() {
        if (this.position == 0) {
            final int raw = this.currentRaw();
            return Span.of(this.tokens.unitId(raw), this.tokens.start(raw), this.tokens.start(raw));
        }
        final int raw = this.significantRaw[this.position - 1];
        return Span.of(this.tokens.unitId(raw), this.tokens.end(raw), this.tokens.end(raw));
    }

    /**
     * Reports whether the innermost expectation scope suppresses recording at the current cursor position.
     *
     * @return {@code true} when an innermost scope was opened at the current position
     */
    private boolean expectationsHidden() {
        return this.expectationDepth > 0
                && this.expectationPositions[this.expectationDepth - 1] == this.position;
    }

    /**
     * Builds a half-open span over a non-empty significant-token range.
     *
     * <p>When endpoints belong to different units, only the first token is used.
     *
     * @param from the inclusive significant position
     * @param to the exclusive significant position
     * @return a span over the range or its first token across unit boundaries
     */
    @NotNull
    private Span regionSpan(final int from, final int to) {
        final int firstRaw = this.significantRaw[from];
        final int lastRaw = this.significantRaw[to - 1];
        if (this.tokens.unitId(firstRaw) != this.tokens.unitId(lastRaw)) {
            return Span.of(this.tokens.unitId(firstRaw), this.tokens.start(firstRaw), this.tokens.end(firstRaw));
        }
        return Span.of(this.tokens.unitId(firstRaw), this.tokens.start(firstRaw), this.tokens.end(lastRaw));
    }

    /**
     * Creates a complete coded diagnostic and actionable grammar exception at the current token.
     *
     * @param code the parser code
     * @param detail the lower-case failure detail without a trailing period
     * @return the exception ready to throw
     */
    @NotNull
    private GrammarException grammarException(@NotNull final ParseCodes code, @NotNull final String detail) {
        final int raw = this.currentRaw();
        final SyntaxKind kind = this.significantKind(this.position);
        final String token = TokenText.describe(kind, this.tokens.text(raw));
        final Message message = switch (code) {
            case NO_PROGRESS -> code.template().bind(Arg.text("token", token), Arg.text("detail", detail));
            case OUT_OF_FUEL -> code.template().bind(
                    Arg.text("token", token), Arg.number("fuel", this.options.fuel()));
            case GRAMMAR_CONTRACT_VIOLATED -> code.template().bind(Arg.text("detail", detail));
            case REPEATED_ERRORS -> code.template().bind(
                    Arg.number("count", this.options.repeatedErrorThreshold()));
            case INPUT_TOO_LARGE -> code.template().bind(Arg.number("limit", this.options.maxEvents()));
            case EXPECTED_TOKEN, UNEXPECTED_TOKEN, NESTING_TOO_DEEP, UNEXPECTED_TRAILING_INPUT,
                    OPERATOR_NOT_CHAINABLE ->
                    throw new AssertionError(code.id() + " is not a grammar exception");
        };
        final String help = helpFor(code);
        final Diagnostic diagnostic = Diagnostic.builder(code, message)
                .label(Label.primary(this.currentSpanDirect())).help(help).build();
        final String exceptionMessage = code.summary() + " (" + code.id() + ") at position " + this.position
                + ", offset " + this.tokens.start(raw) + ", token " + token + "; " + detail + "; " + help
                + this.openMarkerSuffix();
        return new GrammarException(diagnostic, this.position, exceptionMessage);
    }

    /**
     * Returns the actionable correction for a parser exception code.
     *
     * @param code the emitted code
     * @return a stable lower-case help phrase without a trailing period
     */
    @NotNull
    private static String helpFor(@NotNull final ParseCodes code) {
        return switch (code) {
            case NO_PROGRESS -> "a loop iteration must consume a token; consume one in the fallback "
                    + "branch before continuing";
            case OUT_OF_FUEL -> "ensure repeated lookups eventually consume a token or increase the "
                    + "fuel limit for trusted grammars";
            case GRAMMAR_CONTRACT_VIOLATED -> "use parser markers and token kinds only in the operation "
                    + "that accepts them";
            case REPEATED_ERRORS -> "report at most one error per token: consume a token or return from the rule "
                    + "after reporting";
            case INPUT_TOO_LARGE -> "raise the event limit for trusted input or split the input into "
                    + "smaller parse units";
            case EXPECTED_TOKEN, UNEXPECTED_TOKEN, NESTING_TOO_DEEP, UNEXPECTED_TRAILING_INPUT,
                    OPERATOR_NOT_CHAINABLE ->
                    throw new AssertionError(code.id() + " is not a grammar exception");
        };
    }

    /**
     * Returns an exception-message suffix naming every currently open marker and optional creation site.
     *
     * @return the empty string when no marker is open
     */
    @NotNull
    private String openMarkerSuffix() {
        final StringBuilder indices = new StringBuilder();
        for (int index = 0; index < this.eventCount; index++) {
            this.checkProportionalCancellation(index);
            final long event = this.events[index];
            if (EventCodec.tag(event) == EventCodec.TAG_START
                    && EventCodec.kindField(event) == 0 && EventCodec.low(event) != 0) {
                if (indices.length() != 0) {
                    indices.append(", ");
                }
                indices.append(index);
            }
        }
        if (indices.isEmpty()) {
            return "";
        }
        final StringBuilder result = new StringBuilder("; open markers [").append(indices).append(']');
        this.appendDebugSites(result);
        return result.toString();
    }

    /**
     * Rejects successful finish while any serial-bearing START event remains open.
     *
     * @throws IllegalStateException naming open indices and optional debug sites
     */
    private void requireNoOpenMarkers() {
        final StringBuilder indices = new StringBuilder();
        for (int index = 0; index < this.eventCount; index++) {
            this.checkProportionalCancellation(index);
            final long event = this.events[index];
            if (EventCodec.tag(event) == EventCodec.TAG_START
                    && EventCodec.kindField(event) == 0 && EventCodec.low(event) != 0) {
                if (indices.length() != 0) {
                    indices.append(", ");
                }
                indices.append(index);
            }
        }
        if (!indices.isEmpty()) {
            final StringBuilder message = new StringBuilder("open parser markers at event indices [")
                    .append(indices).append(']');
            this.appendDebugSites(message);
            throw new IllegalStateException(message.toString());
        }
    }

    /**
     * Appends debug creation sites for retained open markers.
     *
     * @param message the destination failure message
     */
    private void appendDebugSites(@NotNull final StringBuilder message) {
        int index = 0;
        for (Marker marker = this.firstDebugMarker; marker != null; marker = marker.debugNext) {
            this.checkProportionalCancellation(index++);
            if (marker.creationSite() != null) {
                message.append("; event ").append(marker.eventIndex()).append(" created at ")
                        .append(marker.creationSite());
            }
        }
    }

    /**
     * Retains one locally open marker in creation order when debug sites are enabled.
     *
     * @param marker the fresh event-mode marker to retain
     */
    private void trackDebugMarker(@NotNull final Marker marker) {
        marker.debugPrevious = this.lastDebugMarker;
        if (this.lastDebugMarker == null) {
            this.firstDebugMarker = marker;
        } else {
            this.lastDebugMarker.debugNext = marker;
        }
        this.lastDebugMarker = marker;
    }

    /**
     * Releases one completed or abandoned marker from the debug retention chain.
     *
     * @param marker the terminal event-mode marker to release
     */
    private void untrackDebugMarker(@NotNull final Marker marker) {
        if (!this.options.debug()) {
            return;
        }
        final Marker previous = marker.debugPrevious;
        final Marker next = marker.debugNext;
        if (previous == null) {
            this.firstDebugMarker = next;
        } else {
            previous.debugNext = next;
        }
        if (next == null) {
            this.lastDebugMarker = previous;
        } else {
            next.debugPrevious = previous;
        }
        marker.debugPrevious = null;
        marker.debugNext = null;
    }

    /**
     * Counts replay-visible top-level nodes and returns the sole root's FINISH event index.
     *
     * @return the root FINISH event index
     * @throws IllegalStateException if no root, several roots or negative structural depth is observed
     */
    private int requireSingleRoot() {
        final BitSet visited = new BitSet(this.eventCount);
        int depth = 0;
        int roots = 0;
        int rootFinish = -1;
        for (int index = 0; index < this.eventCount; index++) {
            this.checkProportionalCancellation(index);
            final long event = this.events[index];
            final int tag = EventCodec.tag(event);
            if (tag == EventCodec.TAG_START && !visited.get(index)) {
                int chain = index;
                int chainWork = 0;
                while (!visited.get(chain)) {
                    this.checkProportionalCancellation(chainWork++);
                    visited.set(chain);
                    final long chainEvent = this.events[chain];
                    if (EventCodec.kindField(chainEvent) != 0) {
                        depth++;
                    }
                    final int distance = EventCodec.low(chainEvent);
                    if (distance == 0) {
                        break;
                    }
                    chain += distance;
                }
            } else if (tag == EventCodec.TAG_FINISH) {
                depth--;
                if (depth < 0) {
                    throw new IllegalStateException("parse event invariant E1 failed: negative node depth");
                }
                if (depth == 0) {
                    roots++;
                    rootFinish = index;
                }
            }
        }
        if (roots == 0) {
            throw new IllegalStateException("the grammar produced no root node");
        }
        if (roots != 1) {
            throw new IllegalStateException("the grammar produced " + roots + " top-level nodes");
        }
        return rootFinish;
    }

    /**
     * Validates balanced structure, coverage, links, marker closure and error ordering in one forward pass.
     *
     * @throws IllegalStateException naming the first violated event invariant
     */
    private void validateEvents() {
        final BitSet visited = new BitSet(this.eventCount);
        final KindRegistry registry = this.vocabulary.registry();
        int depth = 0;
        int significantCursor = 0;
        int errorOrdinal = 0;
        int lastTokenKind = -1;
        int lastTokenCount = -1;
        int lastTokenDepth = -1;
        for (int index = 0; index < this.eventCount; index++) {
            this.checkProportionalCancellation(index);
            final long event = this.events[index];
            switch (EventCodec.tag(event)) {
                case EventCodec.TAG_START -> {
                    if (visited.get(index)) {
                        continue;
                    }
                    int chain = index;
                    int chainWork = 0;
                    while (!visited.get(chain)) {
                        this.checkProportionalCancellation(chainWork++);
                        visited.set(chain);
                        final long chainEvent = this.events[chain];
                        final int kindField = EventCodec.kindField(chainEvent);
                        final int distance = EventCodec.low(chainEvent);
                        if (kindField == 0 && distance != 0) {
                            throw invariant("E4", "open START at event " + chain);
                        }
                        if (kindField != 0) {
                            final SyntaxKind kind;
                            try {
                                kind = registry.kind(kindField - 1);
                            } catch (final IndexOutOfBoundsException exception) {
                                throw invariant("E1", "unknown node kind at event " + chain);
                            }
                            if (!kind.isNode()) {
                                throw invariant("E1", "START carries a token kind at event " + chain);
                            }
                            depth++;
                        }
                        if (distance == 0) {
                            break;
                        }
                        final long target = (long) chain + distance;
                        if (distance <= 0 || target >= this.eventCount) {
                            throw invariant("E5", "invalid forward parent at event " + chain);
                        }
                        if (EventCodec.tag(this.events[(int) target]) != EventCodec.TAG_START) {
                            throw invariant("E5", "forward parent target is not START at event " + chain);
                        }
                        chain = (int) target;
                    }
                }
                case EventCodec.TAG_FINISH -> {
                    depth--;
                    if (depth < 0) {
                        throw invariant("E1", "negative node depth at event " + index);
                    }
                }
                case EventCodec.TAG_TOKEN -> {
                    final int count = EventCodec.count(event);
                    if (count < 1 || count > 8 || significantCursor + count > this.significantRaw.length) {
                        throw invariant("E3", "invalid token coverage at event " + index);
                    }
                    if (depth < 1) {
                        throw invariant("E3", "TOKEN lies outside the root at event " + index);
                    }
                    final SyntaxKind tokenKind;
                    try {
                        tokenKind = registry.kind(EventCodec.kindField(event));
                    } catch (final IndexOutOfBoundsException exception) {
                        throw invariant("E3", "unknown token kind at event " + index);
                    }
                    if (!tokenKind.isToken()) {
                        throw invariant("E3", "TOKEN carries a node kind at event " + index);
                    }
                    significantCursor += count;
                    lastTokenKind = tokenKind.id();
                    lastTokenCount = count;
                    lastTokenDepth = depth;
                }
                case EventCodec.TAG_ERROR -> {
                    if (EventCodec.low(event) != errorOrdinal || errorOrdinal >= this.errors.size()) {
                        throw invariant("E6", "error table mismatch at event " + index);
                    }
                    errorOrdinal++;
                }
                default -> throw invariant("E1", "unknown event tag at event " + index);
            }
        }
        if (depth != 0) {
            throw invariant("E1", "unbalanced node depth " + depth);
        }
        if (significantCursor != this.significantRaw.length
                || lastTokenKind != this.vocabulary.eof().id() || lastTokenCount != 1 || lastTokenDepth < 1) {
            throw invariant("E3", "significant token coverage does not end with EOF inside the root");
        }
        if (errorOrdinal != this.errors.size()) {
            throw invariant("E6", "error event count does not match the error table");
        }
    }

    /**
     * Polls parser cancellation during one proportional parser pass.
     *
     * <p>Callers perform their own initial poll; this helper polls again after every
     * {@value ParseOptions#CONSUME_CANCELLATION_INTERVAL} units of one pass.
     *
     * @param workIndex the zero-based work index within the current pass
     */
    private void checkProportionalCancellation(final int workIndex) {
        if (workIndex != 0
                && (workIndex & (ParseOptions.CONSUME_CANCELLATION_INTERVAL - 1)) == 0) {
            this.options.cancellation().checkCancelled();
        }
    }

    /**
     * Creates a consistently worded event-invariant failure.
     *
     * @param name the invariant identifier
     * @param detail the concrete failure detail
     * @return the illegal-state exception ready to throw
     */
    @NotNull
    private static IllegalStateException invariant(@NotNull final String name, @NotNull final String detail) {
        return new IllegalStateException("parse event invariant " + name + " failed: " + detail);
    }

    /**
     * Captures the first caller frame outside the parser package tree without retaining class references.
     *
     * @return a stack-trace-element string, or {@code null} when no external frame exists
     */
    @Nullable
    @Contract(pure = true)
    private static String captureCreationSite() {
        return STACK_WALKER.walk(frames -> frames
                .filter(frame -> !frame.getClassName().startsWith(PARSE_PREFIX))
                .findFirst()
                .map(frame -> frame.toStackTraceElement().toString())
                .orElse(null));
    }

    /**
     * Rejects every cursor and marker operation after successful finish.
     *
     * @throws IllegalStateException if the parser was finished
     */
    private void requireActive() {
        if (this.finished) {
            throw new IllegalStateException("parser already finished");
        }
    }
}
