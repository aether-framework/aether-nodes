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
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Provides the bounded, thread-confined cursor and run state used by a hand-written lexer.
 *
 * <p>Every offset is a UTF-16 index into {@link #text()}, and every range is half-open. Reads stop at
 * {@link #rangeEnd()} even when the source unit contains more text. Code-point operations combine a surrogate pair
 * only when both units are inside that range. End of range is represented by {@code -1}; malformed Unicode remains
 * ordinary source input and never throws.
 *
 * <h2>Token scanning</h2>
 * The driver sets {@link #tokenStart()} before each callback. A lexer advances, examines its lexeme, records flags or
 * diagnostics, updates modes and returns one real token kind. Virtual tokens queued by {@link #emitVirtual(SyntaxKind)}
 * appear immediately before that real token. The context is valid only during {@link Lexer#next(LexContext)} or
 * {@link Lexer#finish(LexContext)} and must not be retained.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lexerModes :
 * final ModeStack initial = ModeStack.of(new Interpolation(0));
 * final Lexer lexer = cx -> {
 *     if (cx.eat('{')) {
 *         cx.push(new Interpolation(1));
 *         return KINDS.kind(TinyKind.PLUS);
 *     }
 *     if (cx.eat('}')) {
 *         cx.pop();
 *         return KINDS.kind(TinyKind.PLUS);
 *     }
 *     cx.advanceCodePoint();
 *     return KINDS.kind(TinyKind.IDENT);
 * };
 * return Tokenizer.tokenize(unit, KINDS.vocabulary(), lexer,
 *         LexOptions.defaults().withInitialModes(initial)).size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lookahead</h2>
 * Cursor reads retain the furthest inspected UTF-16 index. Resetting the cursor never reduces that extent. When
 * enabled in {@link LexOptions}, the driver stores an exclusive lookahead end between the token end and one past the
 * lexed range end. Direct access through {@link #text()} cannot be observed and must not be used by a lexer that
 * depends on recorded lookahead extents.
 *
 * <h2>Limits and cancellation</h2>
 * At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are retained for one scan. Bulk scans poll cancellation after
 * at most {@value #SCAN_CANCELLATION_INTERVAL} consumed UTF-16 units. Mode depth and virtual-token count use the run's
 * configured limits.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable, confined to the thread running one lexer callback and owned by the driver.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lexer
 * @see LexOptions
 */
public final class LexContext {

    /**
     * Maximum number of diagnostics retained from one token or finish callback.
     */
    public static final int MAX_DIAGNOSTICS_PER_TOKEN = 64;

    /**
     * Maximum UTF-16 units consumed by one bulk scan between cancellation checks.
     */
    public static final int SCAN_CANCELLATION_INTERVAL = 65_536;

    /**
     * Source unit whose offsets and spans are used.
     */
    @NotNull
    private final SourceUnit unit;

    /**
     * Whole immutable source string, retained once for allocation-free scanning.
     */
    @NotNull
    private final String text;

    /**
     * Vocabulary governing returned and virtual token kinds.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Inclusive fixed run-range start.
     */
    private final int rangeStart;

    /**
     * Exclusive fixed run-range end.
     */
    private final int rangeEnd;

    /**
     * Configured maximum mode depth including the base frame.
     */
    private final int maxModeDepth;

    /**
     * Cancellation source used by bulk scan primitives.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Reused queue of virtual kinds for the active callback.
     */
    @NotNull
    private final List<SyntaxKind> virtuals = new ArrayList<>();

    /**
     * Reused ordered queue of diagnostics or deferred token-wide diagnostics.
     */
    @NotNull
    private final List<Object> pendingDiagnostics = new ArrayList<>();

    /**
     * Current mode stack, retained across callbacks.
     */
    @NotNull
    private ModeStack modes;

    /**
     * Start of the token currently being scanned.
     */
    private int tokenStart;

    /**
     * Current cursor offset.
     */
    private int offset;

    /**
     * Furthest inspected UTF-16 index, with {@link #rangeEnd} representing an end probe.
     */
    private int maxInspected;

    /**
     * Lexer-settable flags accumulated for the active token.
     */
    private int flags;

    /**
     * Maximum accepted virtuals in the active callback.
     */
    private int virtualLimit;

    /**
     * Whether a virtual emission was dropped after the active limit was filled.
     */
    private boolean virtualOverflow;

    /**
     * Whether a text-flow warning was already requested in the active callback.
     */
    private boolean textFlowChecked;

    /**
     * Whether the run has already reported its single mode-depth diagnostic.
     */
    private boolean modeDepthReported;

    /**
     * Creates a reusable cursor for one validated lexer run.
     *
     * @param unit the source unit
     * @param vocabulary the governing vocabulary
     * @param rangeStart the inclusive validated range start
     * @param rangeEnd the exclusive validated range end
     * @param modes the validated initial mode stack
     * @param maxModeDepth the configured mode-depth limit
     * @param cancellation the cancellation source
     * @throws NullPointerException if {@code unit}, {@code vocabulary}, {@code modes} or {@code cancellation} is
     *         {@code null}
     */
    LexContext(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary,
               final int rangeStart, final int rangeEnd, @NotNull final ModeStack modes,
               final int maxModeDepth, @NotNull final Cancellation cancellation) {
        this.unit = Objects.requireNonNull(unit, "unit");
        this.text = unit.text().asString();
        this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
        this.rangeStart = rangeStart;
        this.rangeEnd = rangeEnd;
        this.modes = Objects.requireNonNull(modes, "modes");
        this.maxModeDepth = maxModeDepth;
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.tokenStart = rangeStart;
        this.offset = rangeStart;
        this.maxInspected = rangeStart;
    }

    /**
     * Returns the UTF-16 unit at the cursor without consuming it.
     *
     * @return the unsigned character value, or {@code -1} at the range end
     */
    public int peek() {
        return this.peek(0);
    }

    /**
     * Returns a UTF-16 unit at a non-negative distance without consuming it.
     *
     * <p>The index calculation uses wide arithmetic, so a large {@code ahead} cannot wrap into the source range.
     *
     * @param ahead the non-negative number of UTF-16 units beyond the cursor
     * @return the unsigned character value, or {@code -1} at or beyond the range end
     * @throws IllegalArgumentException if {@code ahead} is negative
     */
    public int peek(@Range(from = 0, to = Integer.MAX_VALUE) final int ahead) {
        if (ahead < 0) {
            throw new IllegalArgumentException("ahead must be non-negative: " + ahead);
        }
        final long target = (long) this.offset + ahead;
        if (target >= this.rangeEnd) {
            this.recordInspected(this.rangeEnd);
            return -1;
        }
        final int index = (int) target;
        this.recordInspected(index);
        return this.text.charAt(index);
    }

    /**
     * Returns the code point at the cursor without reading beyond the configured range.
     *
     * @return the bounded code point, a lone surrogate value, or {@code -1} at the range end
     */
    public int peekCodePoint() {
        if (this.offset >= this.rangeEnd) {
            this.recordInspected(this.rangeEnd);
            return -1;
        }
        final char first = this.text.charAt(this.offset);
        this.recordInspected(this.offset);
        if (Character.isHighSurrogate(first) && this.offset + 1 < this.rangeEnd) {
            final char second = this.text.charAt(this.offset + 1);
            this.recordInspected(this.offset + 1);
            if (Character.isLowSurrogate(second)) {
                return Character.toCodePoint(first, second);
            }
        }
        return first;
    }

    /**
     * Reports whether the cursor has reached the configured range end.
     *
     * <p>The query records the same inspected extent as {@link #peek()}.
     *
     * @return {@code true} exactly when no UTF-16 unit remains in the range
     */
    public boolean atEnd() {
        return this.peek() == -1;
    }

    /**
     * Consumes and returns one UTF-16 unit when available.
     *
     * @return the consumed unsigned character value, or {@code -1} at the range end
     */
    public int advance() {
        final int current = this.peek();
        if (current != -1) {
            this.offset++;
        }
        return current;
    }

    /**
     * Consumes up to a requested number of UTF-16 units, clamped at the range end.
     *
     * <p>A zero-unit advance changes neither the cursor nor the inspected extent.
     *
     * @param units the non-negative requested unit count
     * @throws IllegalArgumentException if {@code units} is negative
     */
    public void advance(@Range(from = 0, to = Integer.MAX_VALUE) final int units) {
        if (units < 0) {
            throw new IllegalArgumentException("units must be non-negative: " + units);
        }
        if (units == 0) {
            return;
        }
        final long requested = (long) this.offset + units;
        final int target = (int) Math.min(requested, this.rangeEnd);
        if (target > this.offset) {
            this.recordInspected(target - 1);
            this.offset = target;
        } else {
            this.recordInspected(this.rangeEnd);
        }
    }

    /**
     * Consumes and returns one range-bounded code point.
     *
     * @return the consumed code point, a lone surrogate value, or {@code -1} at the range end
     */
    public int advanceCodePoint() {
        final int codePoint = this.peekCodePoint();
        if (codePoint != -1) {
            this.offset += Character.charCount(codePoint);
        }
        return codePoint;
    }

    /**
     * Consumes one expected UTF-16 unit when it is present.
     *
     * @param expected the character to match
     * @return {@code true} when the unit matched and was consumed
     */
    public boolean eat(final char expected) {
        if (this.peek() != expected) {
            return false;
        }
        this.offset++;
        return true;
    }

    /**
     * Consumes a complete non-empty literal when it fits inside the range and matches.
     *
     * <p>A failed match consumes nothing but still records the furthest position the complete comparison could inspect,
     * clamped at the range end.
     *
     * @param expected the non-empty literal to match
     * @return {@code true} when the complete literal matched and was consumed
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalArgumentException if {@code expected} is empty
     */
    public boolean eat(@NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        requireNonEmpty(expected, "expected");
        final boolean matches = this.matchesAtCursor(expected);
        if (matches) {
            this.offset += expected.length();
        }
        return matches;
    }

    /**
     * Consumes one code point when it belongs to a character class.
     *
     * @param chars the code-point class to test
     * @return {@code true} when a matching code point was consumed
     * @throws NullPointerException if {@code chars} is {@code null}
     */
    public boolean eatIf(@NotNull final CharClass chars) {
        Objects.requireNonNull(chars, "chars");
        final int codePoint = this.peekCodePoint();
        if (!chars.contains(codePoint)) {
            return false;
        }
        this.offset += Character.charCount(codePoint);
        return true;
    }

    /**
     * Consumes consecutive code points belonging to a character class.
     *
     * @param chars the class of code points to consume
     * @return the number of UTF-16 units consumed
     * @throws NullPointerException if {@code chars} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int eatWhile(@NotNull final CharClass chars) {
        Objects.requireNonNull(chars, "chars");
        final int start = this.offset;
        int sinceCheck = 0;
        while (true) {
            final int codePoint = this.peekCodePoint();
            if (!chars.contains(codePoint)) {
                return this.offset - start;
            }
            final int units = Character.charCount(codePoint);
            this.offset += units;
            sinceCheck += units;
            if (sinceCheck >= SCAN_CANCELLATION_INTERVAL) {
                this.cancellation.checkCancelled();
                sinceCheck = 0;
            }
        }
    }

    /**
     * Consumes UTF-16 units up to, but not including, the first selected stop character.
     *
     * @param stop the character that remains unconsumed
     * @return the number of UTF-16 units consumed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int eatUntil(final char stop) {
        final int start = this.offset;
        int sinceCheck = 0;
        while (this.offset < this.rangeEnd) {
            final char current = this.text.charAt(this.offset);
            this.recordInspected(this.offset);
            if (current == stop) {
                return this.offset - start;
            }
            this.offset++;
            sinceCheck++;
            if (sinceCheck == SCAN_CANCELLATION_INTERVAL) {
                this.cancellation.checkCancelled();
                sinceCheck = 0;
            }
        }
        this.recordInspected(this.rangeEnd);
        return this.offset - start;
    }

    /**
     * Consumes through the first occurrence of a non-empty terminator.
     *
     * <p>When no occurrence exists, the cursor advances to the range end. The search is split into bounded windows so
     * cancellation is observed during a single large token.
     *
     * @param terminator the non-empty literal ending the scan
     * @return {@code true} when the terminator was found and consumed
     * @throws NullPointerException if {@code terminator} is {@code null}
     * @throws IllegalArgumentException if {@code terminator} is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public boolean eatThrough(@NotNull final String terminator) {
        Objects.requireNonNull(terminator, "terminator");
        requireNonEmpty(terminator, "terminator");
        int searchStart = this.offset;
        while (searchStart < this.rangeEnd) {
            this.cancellation.checkCancelled();
            final int candidateEnd = (int) Math.min((long) this.rangeEnd,
                    (long) searchStart + SCAN_CANCELLATION_INTERVAL + terminator.length() - 1L);
            final int found = this.text.indexOf(terminator, searchStart, candidateEnd);
            final int nextWindow = (int) Math.min(
                    (long) this.rangeEnd, (long) searchStart + SCAN_CANCELLATION_INTERVAL);
            if (found >= 0 && found < nextWindow) {
                final int end = found + terminator.length();
                this.recordInspected(end - 1);
                this.offset = end;
                return true;
            }
            if (nextWindow > searchStart) {
                this.recordInspected(nextWindow - 1);
                this.offset = nextWindow;
            }
            searchStart = nextWindow;
        }
        this.recordInspected(this.rangeEnd);
        return false;
    }

    /**
     * Tests a complete non-empty literal at the cursor without consuming it.
     *
     * @param expected the non-empty literal to test
     * @return {@code true} when the complete literal fits and matches
     * @throws NullPointerException if {@code expected} is {@code null}
     * @throws IllegalArgumentException if {@code expected} is empty
     */
    public boolean lookingAt(@NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        requireNonEmpty(expected, "expected");
        return this.matchesAtCursor(expected);
    }

    /**
     * Returns the inclusive start of the token currently being scanned.
     *
     * @return a source-unit offset inside the configured range
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int tokenStart() {
        return this.tokenStart;
    }

    /**
     * Returns the current cursor offset.
     *
     * @return a source-unit offset from the token start through the range end
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
        return this.offset;
    }

    /**
     * Returns the current token's consumed UTF-16 length.
     *
     * @return {@code offset() - tokenStart()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int tokenLength() {
        return this.offset - this.tokenStart;
    }

    /**
     * Allocates the current token spelling from the whole source string.
     *
     * @return the substring from {@link #tokenStart()} through {@link #offset()}
     */
    @NotNull
    public String lexeme() {
        return this.text.substring(this.tokenStart, this.offset);
    }

    /**
     * Compares the current token spelling without allocating a substring.
     *
     * @param expected the complete expected spelling
     * @return {@code true} when lengths and source contents agree
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @Contract(pure = true)
    public boolean lexemeEquals(@NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        return expected.length() == this.offset - this.tokenStart
                && this.text.regionMatches(this.tokenStart, expected, 0, expected.length());
    }

    /**
     * Moves the cursor backward within the current token without reducing recorded lookahead.
     *
     * @param offset the new offset in the closed interval from token start through the current cursor
     * @throws LexerContractException if {@code offset} lies outside the current consumed token range
     */
    public void reset(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        if (offset < this.tokenStart || offset > this.offset) {
            throw this.contractViolation("cannot reset to offset " + offset + " outside current token ["
                    + this.tokenStart + ", " + this.offset + "]");
        }
        this.offset = offset;
    }

    /**
     * Resolves the current lexeme as a reserved keyword or returns a fallback token kind.
     *
     * <p>Contextual keywords are excluded by the vocabulary. The lookup allocates no source substring.
     *
     * @param fallback the kind used for an empty or unreserved lexeme
     * @return the registered keyword kind or {@code fallback}
     * @throws NullPointerException if {@code fallback} is {@code null}
     */
    @NotNull
    public SyntaxKind keywordOr(@NotNull final SyntaxKind fallback) {
        Objects.requireNonNull(fallback, "fallback");
        final SyntaxKind keyword = this.vocabulary.keyword(this.text, this.tokenStart, this.offset);
        return keyword == null ? fallback : keyword;
    }

    /**
     * Adds lexer-controlled bits to the current token's pending flags.
     *
     * @param lexerFlags a combination contained by {@link TokenFlags#LEXER_SETTABLE}
     * @throws LexerContractException if a derived, reserved or unsupported bit is supplied
     */
    public void flag(final int lexerFlags) {
        final int invalid = lexerFlags & ~TokenFlags.LEXER_SETTABLE;
        if (invalid != 0) {
            throw this.contractViolation("lexer-settable flag misuse: unsupported bits 0x"
                    + Integer.toHexString(invalid).toUpperCase(Locale.ROOT)
                    + "; set only TokenFlags.LEXER_SETTABLE bits");
        }
        this.flags |= lexerFlags;
    }

    /**
     * Records an error whose primary label covers the finished token.
     *
     * <p>The span is materialized after scanning, so a call made mid-token still covers its final extent. At most
     * {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are retained in call order.
     *
     * @param code the stable diagnostic code
     * @param message the complete structured message
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     */
    public void error(@NotNull final DiagnosticCode code, @NotNull final Message message) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (this.pendingDiagnostics.size() < MAX_DIAGNOSTICS_PER_TOKEN) {
            this.pendingDiagnostics.add(new TokenDiagnostic(code, message));
        }
    }

    /**
     * Records an error at an explicit source-unit span, overriding the code's default severity.
     *
     * <p>The span may lie outside the current token. At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are
     * retained in call order.
     *
     * @param code the stable diagnostic code
     * @param message the complete structured message
     * @param start the inclusive source-unit offset
     * @param end the exclusive source-unit offset
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text().length()} does not hold
     */
    public void error(@NotNull final DiagnosticCode code, @NotNull final Message message,
                      final int start, final int end) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.checkFromToIndex(start, end, this.text.length());
        this.addDiagnostic(Diagnostic.builder(Severity.ERROR, message)
                .code(code)
                .primary(this.unit.span(start, end), null)
                .build());
    }

    /**
     * Records a warning at an explicit source-unit span, overriding the code's default severity.
     *
     * <p>The span may lie outside the current token. At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are
     * retained in call order.
     *
     * @param code the stable diagnostic code
     * @param message the complete structured message
     * @param start the inclusive source-unit offset
     * @param end the exclusive source-unit offset
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     * @throws IndexOutOfBoundsException if {@code 0 <= start <= end <= text().length()} does not hold
     */
    public void warning(@NotNull final DiagnosticCode code, @NotNull final Message message,
                        final int start, final int end) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.checkFromToIndex(start, end, this.text.length());
        this.addDiagnostic(Diagnostic.builder(Severity.WARNING, message)
                .code(code)
                .primary(this.unit.span(start, end), null)
                .build());
    }

    /**
     * Records a completed diagnostic with all of its labels, notes, suggestions and tags intact.
     *
     * <p>At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are retained in call order.
     *
     * @param diagnostic the immutable completed diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    public void report(@NotNull final Diagnostic diagnostic) {
        this.addDiagnostic(Objects.requireNonNull(diagnostic, "diagnostic"));
    }

    /**
     * Reports the first explicit bidi embedding, override or isolate control in the current token as source text.
     *
     * <p>Repeated calls in one scan produce at most one {@code AN0105} warning. The primary label covers only the
     * first matching code point. At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are retained.
     */
    public void checkTextFlowControl() {
        this.checkTextFlowControl("source");
    }

    /**
     * Reports the first explicit bidi embedding, override or isolate control in a named current construct.
     *
     * <p>Repeated calls in one scan produce at most one {@code AN0105} warning. The primary label covers only the
     * first matching code point. At most {@value #MAX_DIAGNOSTICS_PER_TOKEN} diagnostics are retained.
     *
     * @param construct the language-specific noun used in the message
     * @throws NullPointerException if {@code construct} is {@code null}
     */
    public void checkTextFlowControl(@NotNull final String construct) {
        Objects.requireNonNull(construct, "construct");
        if (this.textFlowChecked) {
            return;
        }
        final int position = TextChecks.findTextFlowControl(this.text, this.tokenStart, this.offset);
        if (position < 0) {
            return;
        }
        this.textFlowChecked = true;
        final int codePoint = this.text.codePointAt(position);
        final String digits = Integer.toHexString(codePoint).toUpperCase(Locale.ROOT);
        final String rendered = "U+" + "0".repeat(Math.max(0, 4 - digits.length())) + digits;
        final Message message = LexCodes.TEXT_FLOW_CONTROL.template().bind(
                Arg.code("codepoint", rendered), Arg.text("construct", construct));
        this.warning(LexCodes.TEXT_FLOW_CONTROL, message, position, position + Character.charCount(codePoint));
    }

    /**
     * Returns the immutable mode stack active at the cursor.
     *
     * @return the current non-empty stack
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack modes() {
        return this.modes;
    }

    /**
     * Returns the active top mode frame.
     *
     * @return {@code modes().top()}
     */
    @NotNull
    @Contract(pure = true)
    public LexMode mode() {
        return this.modes.top();
    }

    /**
     * Pushes a mode frame unless the run's configured depth has been reached.
     *
     * <p>A refused push is ignored and reports {@code AN0107} at most once per run. Code that unconditionally
     * performs a matching {@link #pop()} then removes an outer frame, so lexers may inspect
     * {@link ModeStack#depth()} when recovery matters.
     *
     * @param mode the immutable record frame to push
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalArgumentException if the implementation class is not a record
     */
    public void push(@NotNull final LexMode mode) {
        Objects.requireNonNull(mode, "mode");
        if (this.modes.depth() >= this.maxModeDepth) {
            if (!this.modeDepthReported) {
                this.modeDepthReported = true;
                final Message message = LexCodes.MODE_DEPTH_EXCEEDED.template().bind(
                        Arg.number("limit", this.maxModeDepth));
                this.error(LexCodes.MODE_DEPTH_EXCEEDED, message, this.tokenStart,
                        Math.max(this.offset, this.tokenStart));
            }
            return;
        }
        this.modes = this.modes.push(mode);
    }

    /**
     * Replaces the active mode frame without changing stack depth.
     *
     * @param mode the immutable replacement record frame
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalArgumentException if the implementation class is not a record
     */
    public void replace(@NotNull final LexMode mode) {
        this.modes = this.modes.replaceTop(Objects.requireNonNull(mode, "mode"));
    }

    /**
     * Removes and returns the active non-base mode frame.
     *
     * @return the removed top frame
     * @throws LexerContractException if the current stack contains only its base frame
     */
    @NotNull
    public LexMode pop() {
        if (this.modes.isBase()) {
            throw this.contractViolation("cannot pop the base mode; guard the pop or push a nested mode first");
        }
        final LexMode removed = this.modes.top();
        this.modes = this.modes.pop();
        return removed;
    }

    /**
     * Queues a zero-width virtual token before the real token of the active scan, or before EOF during finish.
     *
     * <p>The kind belongs to the run's registry, is a virtual token and is not EOF. Accepted virtuals count against the
     * absolute token budget. Calls that would exceed the available budget are ignored and cause {@code AN0106}.
     *
     * @param kind the registered virtual token kind
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws LexerContractException if the kind is foreign, non-token, non-virtual or EOF
     */
    public void emitVirtual(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (!kind.isToken() || kind.registry() != this.vocabulary.registry()) {
            throw this.contractViolation("virtual token kind " + kind
                    + " is not a token in the vocabulary registry; emit a registered virtual kind");
        }
        if (kind.isEof()) {
            throw this.contractViolation("cannot emit EOF as a virtual token; the driver appends EOF");
        }
        if (!kind.isVirtual()) {
            throw this.contractViolation("token kind " + kind + " is not virtual; return it from next instead");
        }
        if (this.virtuals.size() >= this.virtualLimit) {
            this.virtualOverflow = true;
            return;
        }
        this.virtuals.add(kind);
        if (this.virtuals.size() % LexOptions.CANCELLATION_INTERVAL == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Returns the whole source-unit string rather than a range substring.
     *
     * <p>Reads performed directly on the returned string bypass lookahead tracking.
     *
     * @return the immutable source string backing the unit
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns the source unit whose local offsets are used.
     *
     * @return the exact unit supplied to the driver
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit() {
        return this.unit;
    }

    /**
     * Returns the vocabulary governing token kinds and keywords.
     *
     * @return the exact run vocabulary
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the inclusive configured range start.
     *
     * @return a non-negative source-unit UTF-16 offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int rangeStart() {
        return this.rangeStart;
    }

    /**
     * Returns the exclusive configured range end.
     *
     * @return a non-negative source-unit UTF-16 offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int rangeEnd() {
        return this.rangeEnd;
    }

    /**
     * Returns a bounded cursor and active-mode summary without source contents.
     *
     * @return a summary capped at 512 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        return cap("LexContext[unit=" + this.unit.index() + ", token=" + this.tokenStart + ".." + this.offset
                + ", mode=" + this.modes.top() + "]");
    }

    /**
     * Resets per-callback state at the next token or finish position.
     *
     * @param start the current source offset
     * @param availableVirtuals the remaining token budget available to virtuals
     */
    void begin(final int start, final int availableVirtuals) {
        this.tokenStart = start;
        this.offset = start;
        this.maxInspected = start;
        this.flags = 0;
        this.virtualLimit = Math.max(0, availableVirtuals);
        this.virtualOverflow = false;
        this.textFlowChecked = false;
        this.virtuals.clear();
        this.pendingDiagnostics.clear();
    }

    /**
     * Returns the run cancellation source for package scanners with loops outside the bulk scan primitives.
     *
     * @return the exact cancellation source supplied to the run
     */
    @NotNull
    @Contract(pure = true)
    Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the current lexer-controlled flag combination to the driver.
     *
     * @return a subset of {@link TokenFlags#LEXER_SETTABLE}
     */
    @Contract(pure = true)
    int pendingFlags() {
        return this.flags;
    }

    /**
     * Computes the exclusive inspected extent accepted by token storage.
     *
     * @return a value from the token end through one past the range end
     */
    @Contract(pure = true)
    int lookaheadEnd() {
        final long inspectedEnd = (long) this.maxInspected + 1L;
        final int clamped = (int) Math.min(inspectedEnd, (long) this.rangeEnd + 1L);
        return Math.max(this.offset, clamped);
    }

    /**
     * Copies queued virtual kinds so later callbacks cannot mutate a completed step.
     *
     * @return an unmodifiable queue snapshot in emission order
     */
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    List<SyntaxKind> pendingVirtuals() {
        return List.copyOf(this.virtuals);
    }

    /**
     * Reports whether the active callback attempted to exceed its virtual allowance.
     *
     * @return {@code true} when at least one virtual was dropped
     */
    @Contract(pure = true)
    boolean virtualOverflow() {
        return this.virtualOverflow;
    }

    /**
     * Materializes deferred token-wide spans and copies diagnostics in call order.
     *
     * @return an unmodifiable diagnostic snapshot
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> completedDiagnostics() {
        if (this.pendingDiagnostics.isEmpty()) {
            return List.of();
        }
        final List<Diagnostic> completed = new ArrayList<>(this.pendingDiagnostics.size());
        for (final Object pending : this.pendingDiagnostics) {
            if (pending instanceof final Diagnostic diagnostic) {
                completed.add(diagnostic);
            } else {
                final TokenDiagnostic token = (TokenDiagnostic) pending;
                completed.add(Diagnostic.builder(Severity.ERROR, token.message())
                        .code(token.code())
                        .primary(this.unit.span(this.tokenStart, this.offset), null)
                        .build());
            }
        }
        return List.copyOf(completed);
    }

    /**
     * Creates a contract exception at the current cursor and modes.
     *
     * @param detail the actionable violation description
     * @return a new exception ready to throw
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @NotNull
    LexerContractException contractViolation(@NotNull final String detail) {
        Objects.requireNonNull(detail, "detail");
        return new LexerContractException(detail + " at offset " + this.offset + " in modes " + this.modes,
                this.offset, this.modes);
    }

    /**
     * Records one completed diagnostic unless the per-callback cap is full.
     *
     * @param diagnostic the validated diagnostic
     */
    private void addDiagnostic(@NotNull final Diagnostic diagnostic) {
        if (this.pendingDiagnostics.size() < MAX_DIAGNOSTICS_PER_TOKEN) {
            this.pendingDiagnostics.add(diagnostic);
        }
    }

    /**
     * Tests one literal at the cursor while recording its full possible inspection extent.
     *
     * @param expected the validated non-empty literal
     * @return {@code true} when it fits inside the range and matches
     */
    private boolean matchesAtCursor(@NotNull final String expected) {
        final long exclusive = (long) this.offset + expected.length();
        final long highest = exclusive - 1L;
        this.recordInspected((int) Math.min(highest, this.rangeEnd));
        return exclusive <= this.rangeEnd
                && this.text.regionMatches(this.offset, expected, 0, expected.length());
    }

    /**
     * Retains the furthest inspected index without allowing it beyond the range-end sentinel.
     *
     * @param index the inspected source index or range-end sentinel
     */
    private void recordInspected(final int index) {
        this.maxInspected = Math.max(this.maxInspected, Math.min(index, this.rangeEnd));
    }

    /**
     * Rejects an empty literal that would report success without cursor progress.
     *
     * @param value the validated non-null argument
     * @param name the public parameter name
     * @throws IllegalArgumentException if {@code value} is empty
     */
    private static void requireNonEmpty(@NotNull final String value, @NotNull final String name) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }

    /**
     * Caps a debug summary without splitting a surrogate pair.
     *
     * @param value the complete summary
     * @return the original or a 512-unit prefix ending in three dots
     */
    @NotNull
    private static String cap(@NotNull final String value) {
        if (value.length() <= 512) {
            return value;
        }
        int end = 509;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }

    /**
     * Retains a token-wide error until the final token extent is known.
     *
     * @param code the stable code
     * @param message the structured message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TokenDiagnostic(@NotNull DiagnosticCode code, @NotNull Message message) {
    }
}
