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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.json.internal.ContainerStack;
import de.splatgames.aether.nodes.json.internal.JsonEscapes;
import de.splatgames.aether.nodes.json.internal.NameSet;
import de.splatgames.aether.nodes.json.internal.NumberGrammar;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pulls validated tokens from one complete JSON string.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pullReader :
 * final JsonReader reader = JsonReader.of("[1,2,3]");
 * int sum = 0;
 * while (true) {
 *     final JsonToken token = reader.next();
 *     if (token == JsonToken.NUMBER) {
 *         sum += reader.numberValue().intValueExact();
 *     } else if (token == JsonToken.ERROR) {
 *         return reader.error().toString();
 *     } else if (token == JsonToken.END) {
 *         return Integer.toString(sum);
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Token stream</h2>
 * {@link #next()} implements the grammar described by {@link JsonToken}. A document is validated only after
 * {@link JsonToken#END}; non-whitespace after the top-level value reports {@code AN0928}. The first
 * {@link JsonToken#ERROR} is terminal, as is {@code END}. {@link #peek()} scans and caches one token without changing
 * the
 * current-token accessors, offset, or reported depth.
 *
 * <h2>Errors and limits</h2>
 * Malformed content never throws. The reader reports the first {@link JsonError}, including exact UTF-16 offsets,
 * duplicate decoded names, strict number grammar, total length, number length, and nesting limits. A total-length
 * error uses the configured bound as its offset even when that UTF-16 index separates a surrogate pair. API misuse
 * throws {@link IllegalStateException}. {@link #skipValue()} performs the same full validation without retaining
 * scalar values.
 *
 * <h2>Cancellation and performance</h2>
 * The first reading operation polls its {@link Cancellation}, then scanning polls whenever another 65,536 UTF-16 units
 * have been consumed, including inside whitespace and one long string. Cancellation propagates as
 * {@link CancelledException}; subsequent token or value operations reject use of the cancelled reader. A complete pass
 * is linear in input length, uses one byte per open container plus duplicate-name state for open objects, and never
 * recurses. Instances are mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Json#read(String)
 */
public final class JsonReader {

    /**
     * Number of scanned UTF-16 units between cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 65_536;

    /**
     * Initial state expecting the top-level value.
     */
    private static final int VALUE_TOP = 0;

    /**
     * State after the complete top-level value.
     */
    private static final int AFTER_TOP = 1;

    /**
     * State immediately after an array opens.
     */
    private static final int ARRAY_FIRST = 2;

    /**
     * State after an array comma.
     */
    private static final int ARRAY_VALUE = 3;

    /**
     * State after an array element.
     */
    private static final int ARRAY_NEXT = 4;

    /**
     * State immediately after an object opens.
     */
    private static final int OBJECT_FIRST = 5;

    /**
     * State after an object comma.
     */
    private static final int OBJECT_NAME = 6;

    /**
     * State after a member name and colon.
     */
    private static final int OBJECT_VALUE = 7;

    /**
     * State after an object member value.
     */
    private static final int OBJECT_NEXT = 8;

    /**
     * Terminal successful state.
     */
    private static final int DONE = 9;

    /**
     * Terminal input-error state.
     */
    private static final int FAILED = 10;

    /**
     * Terminal cancellation state.
     */
    private static final int CANCELLED = 11;

    /**
     * Exact caller-provided UTF-16 input.
     */
    @NotNull
    private final String text;

    /**
     * Immutable resource and duplicate policy.
     */
    @NotNull
    private final JsonLimits limits;

    /**
     * Cooperative cancellation polled at bounded scan intervals.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Open container kinds used by the grammar state machine.
     */
    @NotNull
    private final ContainerStack containers = new ContainerStack();

    /**
     * Reusable decoded-name sets indexed by object depth.
     */
    @NotNull
    private final List<NameSet> names = new ArrayList<>();

    /**
     * Current grammar state, including terminal states.
     */
    private int state = VALUE_TOP;

    /**
     * Next unscanned UTF-16 offset.
     */
    private int position;

    /**
     * Absolute scan offset of the next periodic cancellation poll.
     */
    private int nextCancellationCheck = CANCELLATION_INTERVAL;

    /**
     * Whether the mandatory first-operation cancellation poll occurred.
     */
    private boolean started;

    /**
     * Whether skip mode may discard string and number values.
     */
    private boolean discardValues;

    /**
     * Last token returned by {@link #next()}, or {@code null} before one.
     */
    @Nullable
    private JsonToken currentToken;

    /**
     * Start offset of the last consumed token.
     */
    private int currentOffset;

    /**
     * Open-container depth after the last consumed token.
     */
    private int currentDepth;

    /**
     * Decoded name or string associated with the current token.
     */
    @Nullable
    private String currentString;

    /**
     * Exact number associated with the current token.
     */
    @Nullable
    private JsonNumber currentNumber;

    /**
     * Cached token scanned by peek or awaiting next.
     */
    @Nullable
    private JsonToken pendingToken;

    /**
     * Start offset of the cached token.
     */
    private int pendingOffset;

    /**
     * Open-container depth after the cached token.
     */
    private int pendingDepth;

    /**
     * Decoded name or string associated with the cached token.
     */
    @Nullable
    private String pendingString;

    /**
     * Exact number associated with the cached token.
     */
    @Nullable
    private JsonNumber pendingNumber;

    /**
     * First terminal input error.
     */
    @Nullable
    private JsonError error;

    /**
     * Creates one reader after public factories validate arguments.
     *
     * @param text exact input text
     * @param limits immutable limits
     * @param cancellation cooperative cancellation
     */
    private JsonReader(@NotNull final String text,
            @NotNull final JsonLimits limits,
            @NotNull final Cancellation cancellation) {
        this.text = text;
        this.limits = limits;
        this.cancellation = cancellation;
    }

    /**
     * Creates a reader with default limits and no cancellation.
     *
     * @param text the complete JSON text
     * @return a new reader positioned before its first token
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static JsonReader of(@NotNull final String text) {
        return of(text, JsonLimits.defaults(), Cancellation.NONE);
    }

    /**
     * Creates a reader with explicit limits and no cancellation.
     *
     * @param text the complete JSON text
     * @param limits immutable resource and duplicate limits
     * @return a new reader positioned before its first token
     * @throws NullPointerException if {@code text} or {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static JsonReader of(@NotNull final String text, @NotNull final JsonLimits limits) {
        return of(text, limits, Cancellation.NONE);
    }

    /**
     * Creates a reader with explicit limits and cancellation.
     *
     * @param text the complete JSON text
     * @param limits immutable resource and duplicate limits
     * @param cancellation cooperative cancellation polled during scanning
     * @return a new reader positioned before its first token
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static JsonReader of(@NotNull final String text,
            @NotNull final JsonLimits limits,
            @NotNull final Cancellation cancellation) {
        return new JsonReader(
                Objects.requireNonNull(text, "text"),
                Objects.requireNonNull(limits, "limits"),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Consumes and returns the next validated token.
     *
     * @return the next token, with terminal {@link JsonToken#END} and {@link JsonToken#ERROR} repeated forever
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the reader was cancelled by an earlier operation
     */
    @NotNull
    public JsonToken next() {
        this.ensureUsable();
        this.pollFirstOperation();
        if (this.pendingToken == null) {
            this.scanPending();
        }
        final JsonToken result = this.pendingToken;
        this.currentToken = result;
        this.currentOffset = this.pendingOffset;
        this.currentDepth = this.pendingDepth;
        this.currentString = this.pendingString;
        this.currentNumber = this.pendingNumber;
        this.pendingToken = null;
        this.pendingString = null;
        this.pendingNumber = null;
        return result;
    }

    /**
     * Returns the next token after scanning it once without consuming its accessor state.
     *
     * @return the same token the next {@link #next()} call returns
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if the reader was cancelled by an earlier operation
     */
    @NotNull
    public JsonToken peek() {
        this.ensureUsable();
        this.pollFirstOperation();
        if (this.pendingToken == null) {
            this.scanPending();
        }
        return this.pendingToken;
    }

    /**
     * Consumes one complete value without retaining its scalar payloads.
     *
     * <p>When positioned before a {@link JsonToken#NAME}, the name and its following value are skipped together. An
     * error
     * is terminal and returned through subsequent token calls. A container-end or document-end position has no value to
     * skip and is API misuse.
     *
     * @throws CancelledException if cancellation is observed
     * @throws IllegalStateException if no value is available or the reader was cancelled earlier
     */
    public void skipValue() {
        this.ensureUsable();
        this.pollFirstOperation();
        final boolean previousDiscard = this.discardValues;
        this.discardValues = true;
        try {
            JsonToken token = this.peek();
            if (token == JsonToken.ERROR) {
                return;
            }
            if (token == JsonToken.END_OBJECT || token == JsonToken.END_ARRAY || token == JsonToken.END) {
                throw new IllegalStateException("no value to skip before " + token);
            }
            if (token == JsonToken.NAME) {
                this.next();
                token = this.peek();
            }
            token = this.next();
            if (token == JsonToken.ERROR) {
                return;
            }
            if (token == JsonToken.BEGIN_ARRAY || token == JsonToken.BEGIN_OBJECT) {
                final int openedDepth = this.currentDepth;
                while (this.containers.depth() >= openedDepth) {
                    token = this.next();
                    if (token == JsonToken.ERROR) {
                        return;
                    }
                }
            }
            this.currentToken = null;
            this.currentString = null;
            this.currentNumber = null;
        } finally {
            this.discardValues = previousDiscard;
        }
    }

    /**
     * Returns the decoded member name carried by the current token.
     *
     * @return the same decoded string instance on repeated calls
     * @throws IllegalStateException if the current token is not {@link JsonToken#NAME} or the reader was cancelled
     */
    @NotNull
    public String name() {
        this.requireCurrent(JsonToken.NAME, "name()");
        return this.currentString;
    }

    /**
     * Returns the decoded string content carried by the current token.
     *
     * @return the same decoded string instance on repeated calls
     * @throws IllegalStateException if the current token is not {@link JsonToken#STRING} or the reader was cancelled
     */
    @NotNull
    public String stringValue() {
        this.requireCurrent(JsonToken.STRING, "stringValue()");
        return this.currentString;
    }

    /**
     * Returns the exact number carried by the current token.
     *
     * @return the same immutable number instance on repeated calls
     * @throws IllegalStateException if the current token is not {@link JsonToken#NUMBER} or the reader was cancelled
     */
    @NotNull
    public JsonNumber numberValue() {
        this.requireCurrent(JsonToken.NUMBER, "numberValue()");
        return this.currentNumber;
    }

    /**
     * Returns the first terminal input error.
     *
     * @return the immutable error after one is discovered, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public JsonError error() {
        return this.error;
    }

    /**
     * Returns the start offset of the last token consumed by {@link #next()}.
     *
     * <p>The value is zero before the first token, the text length for {@link JsonToken#END}, and the error offset for
     * a
     * consumed {@link JsonToken#ERROR}.
     *
     * @return a non-negative UTF-16 input offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
        return this.currentOffset;
    }

    /**
     * Returns the number of containers open after the last consumed token.
     *
     * @return a depth from zero through {@link JsonLimits#MAX_DEPTH}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = JsonLimits.MAX_DEPTH) int depth() {
        return this.currentDepth;
    }

    /**
     * Returns the immutable limits supplied at construction.
     *
     * @return the same limits instance
     */
    @NotNull
    @Contract(pure = true)
    public JsonLimits limits() {
        return this.limits;
    }

    /**
     * Returns a bounded state description without exposing input text.
     *
     * @return current consumed offset, depth and token name
     */
    @NotNull
    @Override
    public String toString() {
        return "JsonReader[offset=" + this.currentOffset + ", depth=" + this.currentDepth + ", token="
                + (this.currentToken == null ? "NONE" : this.currentToken) + ']';
    }

    /**
     * Scans one pending token or repeats a terminal token without changing current-token accessors.
     */
    private void scanPending() {
        if (this.state == DONE) {
            this.setPending(JsonToken.END, this.text.length(), null, null);
            return;
        }
        if (this.state == FAILED) {
            this.setPending(JsonToken.ERROR, this.error.offset(), null, null);
            return;
        }
        if (this.text.length() > this.limits.maxLength()) {
            this.failLength("text", this.limits.maxLength(), this.limits.maxLength());
            return;
        }
        while (true) {
            this.skipWhitespace();
            if (this.position == this.text.length()) {
                if (this.state == AFTER_TOP) {
                    this.state = DONE;
                    this.setPending(JsonToken.END, this.text.length(), null, null);
                } else {
                    this.failUnexpectedEnd(this.expectedForState());
                }
                return;
            }
            final char unit = this.text.charAt(this.position);
            if (this.state == AFTER_TOP) {
                this.fail(
                        JsonCodes.TRAILING_CONTENT,
                        this.position,
                        JsonCodes.TRAILING_CONTENT.template().bind());
                return;
            }
            if (this.state == ARRAY_NEXT) {
                if (unit == ']') {
                    this.closeArray();
                    return;
                }
                if (unit != ',') {
                    this.failUnexpectedCharacter(this.position, "',' or ']'");
                    return;
                }
                this.advance();
                this.state = ARRAY_VALUE;
                continue;
            }
            if (this.state == OBJECT_NEXT) {
                if (unit == '}') {
                    this.closeObject();
                    return;
                }
                if (unit != ',') {
                    this.failUnexpectedCharacter(this.position, "',' or '}'");
                    return;
                }
                this.advance();
                this.state = OBJECT_NAME;
                continue;
            }
            if (this.state == ARRAY_FIRST && unit == ']') {
                this.closeArray();
                return;
            }
            if (this.state == OBJECT_FIRST && unit == '}') {
                this.closeObject();
                return;
            }
            if (this.state == OBJECT_FIRST || this.state == OBJECT_NAME) {
                if (unit != '"') {
                    this.failUnexpectedCharacter(
                            this.position,
                            this.state == OBJECT_FIRST ? "a member name or '}'" : "a member name");
                    return;
                }
                this.scanString(true);
                return;
            }
            this.scanValue();
            return;
        }
    }

    /**
     * Scans a value token in one of the four value-accepting states.
     */
    private void scanValue() {
        final int start = this.position;
        final char unit = this.text.charAt(start);
        switch (unit) {
            case '{' -> this.openContainer(ContainerStack.OBJECT, JsonToken.BEGIN_OBJECT, OBJECT_FIRST);
            case '[' -> this.openContainer(ContainerStack.ARRAY, JsonToken.BEGIN_ARRAY, ARRAY_FIRST);
            case '"' -> this.scanString(false);
            case 't' -> this.scanLiteral("true", JsonToken.TRUE);
            case 'f' -> this.scanLiteral("false", JsonToken.FALSE);
            case 'n' -> this.scanLiteral("null", JsonToken.NULL);
            default -> {
                if (unit == '-' || unit >= '0' && unit <= '9') {
                    this.scanNumber();
                } else {
                    this.failUnexpectedCharacter(start, this.expectedForState());
                }
            }
        }
    }

    /**
     * Opens an array or object after enforcing the configured nesting bound.
     *
     * @param kind internal container kind
     * @param token public opening token
     * @param nextState state inside the new container
     */
    private void openContainer(final byte kind, @NotNull final JsonToken token, final int nextState) {
        final int start = this.position;
        if (this.containers.depth() == this.limits.maxDepth()) {
            final Message message = JsonCodes.DEPTH_LIMIT.template().bind(
                    Arg.number("limit", this.limits.maxDepth()));
            this.fail(JsonCodes.DEPTH_LIMIT, start, message);
            return;
        }
        this.advance();
        this.containers.push(kind);
        final int index = this.containers.depth() - 1;
        while (this.names.size() <= index) {
            this.names.add(new NameSet());
        }
        this.names.get(index).clear();
        this.state = nextState;
        this.setPending(token, start, null, null);
    }

    /**
     * Closes the current array and transitions as if one complete value was consumed.
     */
    private void closeArray() {
        final int start = this.position;
        this.advance();
        this.containers.pop();
        this.afterValue();
        this.setPending(JsonToken.END_ARRAY, start, null, null);
    }

    /**
     * Closes the current object, clears duplicate state, and transitions after its value.
     */
    private void closeObject() {
        final int start = this.position;
        final int index = this.containers.depth() - 1;
        this.advance();
        this.names.get(index).clear();
        this.containers.pop();
        this.afterValue();
        this.setPending(JsonToken.END_OBJECT, start, null, null);
    }

    /**
     * Scans one exact lower-case JSON literal.
     *
     * @param literal expected literal text
     * @param token token returned on success
     */
    private void scanLiteral(@NotNull final String literal, @NotNull final JsonToken token) {
        final int start = this.position;
        for (int index = 0; index < literal.length(); index++) {
            if (this.position == this.text.length()) {
                this.failUnexpectedEnd("'" + literal + "'");
                return;
            }
            if (this.text.charAt(this.position) != literal.charAt(index)) {
                this.failUnexpectedCharacter(this.position, "'" + literal + "'");
                return;
            }
            this.advance();
        }
        this.afterValue();
        this.setPending(token, start, null, null);
    }

    /**
     * Scans a maximal number-character run, applies limits, and validates its exact grammar.
     */
    private void scanNumber() {
        final int start = this.position;
        while (this.position < this.text.length()
                && NumberGrammar.isNumberChar(this.text.charAt(this.position))
                && this.position - start <= this.limits.maxNumberLength()) {
            this.advance();
        }
        if (this.position - start > this.limits.maxNumberLength()) {
            this.failLength("number", this.limits.maxNumberLength(), start);
            return;
        }
        final int end = this.position;
        final String problem = NumberGrammar.problem(this.text, start, end);
        if (problem != null) {
            final String run = JsonEscapes.truncate(this.text.substring(start, end), 64);
            final Message message = JsonCodes.INVALID_NUMBER.template().bind(
                    Arg.code("lexeme", run),
                    Arg.text("reason", problem));
            this.fail(JsonCodes.INVALID_NUMBER, start, message);
            return;
        }
        final JsonNumber number = this.discardValues ? null : JsonNumber.ofValidated(this.text.substring(start, end));
        this.afterValue();
        this.setPending(JsonToken.NUMBER, start, null, number);
    }

    /**
     * Scans and optionally decodes one JSON string or object member name.
     *
     * @param name whether a colon and duplicate-name check follow the closing quote
     */
    private void scanString(final boolean name) {
        final int start = this.position;
        this.advance();
        int runStart = this.position;
        final boolean retainValue = name || !this.discardValues;
        StringBuilder decoded = null;
        while (this.position < this.text.length()) {
            final char unit = this.text.charAt(this.position);
            if (unit == '"') {
                final String value;
                if (decoded == null) {
                    value = retainValue ? this.text.substring(runStart, this.position) : null;
                } else {
                    decoded.append(this.text, runStart, this.position);
                    value = decoded.toString();
                }
                this.advance();
                if (name) {
                    this.finishName(start, value);
                } else {
                    this.afterValue();
                    this.setPending(JsonToken.STRING, start, value, null);
                }
                return;
            }
            if (unit < 0x20) {
                final Message message = JsonCodes.CONTROL_CHARACTER.template().bind(
                        Arg.text("codePoint", JsonEscapes.uPlus(unit)));
                this.fail(JsonCodes.CONTROL_CHARACTER, this.position, message);
                return;
            }
            if (unit != '\\') {
                this.advance();
                continue;
            }
            if (retainValue && decoded == null) {
                decoded = new StringBuilder();
            }
            if (decoded != null) {
                decoded.append(this.text, runStart, this.position);
            }
            final int escapeStart = this.position;
            this.advance();
            if (this.position == this.text.length()) {
                this.failUnexpectedEnd("an escape sequence");
                return;
            }
            final char escaped = this.text.charAt(this.position);
            switch (escaped) {
                case '"', '\\', '/' -> {
                    if (decoded != null) {
                        decoded.append(escaped);
                    }
                    this.advance();
                }
                case 'b' -> {
                    if (decoded != null) {
                        decoded.append('\b');
                    }
                    this.advance();
                }
                case 'f' -> {
                    if (decoded != null) {
                        decoded.append('\f');
                    }
                    this.advance();
                }
                case 'n' -> {
                    if (decoded != null) {
                        decoded.append('\n');
                    }
                    this.advance();
                }
                case 'r' -> {
                    if (decoded != null) {
                        decoded.append('\r');
                    }
                    this.advance();
                }
                case 't' -> {
                    if (decoded != null) {
                        decoded.append('\t');
                    }
                    this.advance();
                }
                case 'u' -> {
                    this.advance();
                    int value = 0;
                    for (int digit = 0; digit < 4; digit++) {
                        if (this.position == this.text.length()) {
                            this.failUnexpectedEnd("4 hex digits");
                            return;
                        }
                        final int hex = hexValue(this.text.charAt(this.position));
                        if (hex < 0) {
                            final int end = this.position + Character.charCount(
                                    Character.codePointAt(this.text, this.position));
                            final String sequence = JsonEscapes.truncate(this.text.substring(escapeStart, end), 16);
                            final Message message = JsonCodes.INVALID_ESCAPE.template().bind(
                                    Arg.code("sequence", sequence));
                            this.fail(JsonCodes.INVALID_ESCAPE, escapeStart, message);
                            return;
                        }
                        value = value * 16 + hex;
                        this.advance();
                    }
                    if (decoded != null) {
                        decoded.append((char) value);
                    }
                }
                default -> {
                    final int end = this.position + Character.charCount(
                            Character.codePointAt(this.text, this.position));
                    final String sequence = JsonEscapes.truncate(this.text.substring(escapeStart, end), 16);
                    final Message message = JsonCodes.INVALID_ESCAPE.template().bind(Arg.code("sequence", sequence));
                    this.fail(JsonCodes.INVALID_ESCAPE, escapeStart, message);
                    return;
                }
            }
            runStart = this.position;
        }
        this.failUnexpectedEnd("'\"'");
    }

    /**
     * Validates the colon and duplicate-name policy after one decoded object name.
     *
     * @param start opening-quote offset
     * @param value decoded non-null name
     */
    private void finishName(final int start, @NotNull final String value) {
        this.skipWhitespace();
        if (this.position == this.text.length()) {
            this.failUnexpectedEnd("':'");
            return;
        }
        if (this.text.charAt(this.position) != ':') {
            this.failUnexpectedCharacter(this.position, "':'");
            return;
        }
        this.advance();
        if (this.limits.duplicateKeys() == DuplicateKeyPolicy.REJECT
                && !this.names.get(this.containers.depth() - 1).add(value)) {
            final Message message = JsonCodes.DUPLICATE_NAME.template().bind(
                    Arg.code("name", JsonEscapes.display(value)));
            this.fail(JsonCodes.DUPLICATE_NAME, start, message);
            return;
        }
        this.state = OBJECT_VALUE;
        this.setPending(JsonToken.NAME, start, value, null);
    }

    /**
     * Converts one RFC 8259 ASCII hexadecimal digit without accepting wider Unicode digit classes.
     *
     * @param unit the UTF-16 unit to convert
     * @return a value from zero through fifteen, or {@code -1} for a non-hexadecimal unit
     */
    private static int hexValue(final char unit) {
        if (unit >= '0' && unit <= '9') {
            return unit - '0';
        }
        if (unit >= 'a' && unit <= 'f') {
            return unit - 'a' + 10;
        }
        if (unit >= 'A' && unit <= 'F') {
            return unit - 'A' + 10;
        }
        return -1;
    }

    /**
     * Advances grammar state after one complete scalar or closed container.
     */
    private void afterValue() {
        this.state = switch (this.containers.peek()) {
            case ContainerStack.ARRAY -> ARRAY_NEXT;
            case ContainerStack.OBJECT -> OBJECT_NEXT;
            default -> AFTER_TOP;
        };
    }

    /**
     * Skips only RFC 8259 space, tab, line feed and carriage return.
     */
    private void skipWhitespace() {
        while (this.position < this.text.length()) {
            final char unit = this.text.charAt(this.position);
            if (unit != ' ' && unit != '\t' && unit != '\n' && unit != '\r') {
                return;
            }
            this.advance();
        }
    }

    /**
     * Advances one UTF-16 unit and polls cancellation on exact interval boundaries.
     *
     * @throws CancelledException if the configured cancellation requests it
     */
    private void advance() {
        this.position++;
        if (this.position >= this.nextCancellationCheck) {
            this.pollCancellation();
            if (this.nextCancellationCheck <= Integer.MAX_VALUE - CANCELLATION_INTERVAL) {
                this.nextCancellationCheck += CANCELLATION_INTERVAL;
            } else {
                this.nextCancellationCheck = Integer.MAX_VALUE;
            }
        }
    }

    /**
     * Performs the mandatory first-operation poll once.
     *
     * @throws CancelledException if cancellation is already requested
     */
    private void pollFirstOperation() {
        if (!this.started) {
            this.started = true;
            this.pollCancellation();
        }
    }

    /**
     * Polls cancellation, makes failure terminal, and preserves the shared exception.
     *
     * @throws CancelledException if cancellation is requested
     */
    private void pollCancellation() {
        try {
            this.cancellation.checkCancelled();
        } catch (final CancelledException exception) {
            this.state = CANCELLED;
            this.pendingToken = null;
            throw exception;
        }
    }

    /**
     * Rejects token or payload operations after cancellation.
     *
     * @throws IllegalStateException if a prior operation observed cancellation
     */
    private void ensureUsable() {
        if (this.state == CANCELLED) {
            throw new IllegalStateException("the reader was cancelled");
        }
    }

    /**
     * Validates the current token for one payload accessor.
     *
     * @param expected required token
     * @param accessor accessor name included in misuse messages
     * @throws IllegalStateException if cancelled or the current token differs
     */
    private void requireCurrent(@NotNull final JsonToken expected, @NotNull final String accessor) {
        this.ensureUsable();
        if (this.currentToken != expected) {
            throw new IllegalStateException(accessor + " requires the current token " + expected + ", but it is "
                    + (this.currentToken == null ? "NONE" : this.currentToken));
        }
    }

    /**
     * Stores a successfully scanned or terminal token in the peek cache.
     *
     * @param token scanned token
     * @param offset token start offset
     * @param string decoded name or string payload
     * @param number exact number payload
     */
    private void setPending(@NotNull final JsonToken token,
            final int offset,
            @Nullable final String string,
            @Nullable final JsonNumber number) {
        this.pendingToken = token;
        this.pendingOffset = offset;
        this.pendingDepth = this.containers.depth();
        this.pendingString = string;
        this.pendingNumber = number;
    }

    /**
     * Reports an unexpected character with code or Unicode notation as appropriate.
     *
     * @param offset offending UTF-16 offset
     * @param expected fixed grammar expectation text
     */
    private void failUnexpectedCharacter(final int offset, @NotNull final String expected) {
        final int codePoint = Character.codePointAt(this.text, offset);
        final Arg character = JsonEscapes.isPrintableAscii(codePoint)
                ? Arg.code("character", new String(Character.toChars(codePoint)))
                : Arg.text("character", JsonEscapes.uPlus(codePoint));
        final Message message = JsonCodes.UNEXPECTED_CHARACTER.template().bind(
                character,
                Arg.text("expected", expected));
        this.fail(JsonCodes.UNEXPECTED_CHARACTER, offset, message);
    }

    /**
     * Reports input exhaustion with one fixed expectation.
     *
     * @param expected fixed grammar expectation text
     */
    private void failUnexpectedEnd(@NotNull final String expected) {
        final Message message = JsonCodes.UNEXPECTED_END.template().bind(Arg.text("expected", expected));
        this.fail(JsonCodes.UNEXPECTED_END, this.text.length(), message);
    }

    /**
     * Reports a text or number length overflow.
     *
     * @param part {@code text} or {@code number}
     * @param limit configured character limit
     * @param offset error anchor offset
     */
    private void failLength(@NotNull final String part, final int limit, final int offset) {
        final Message message = JsonCodes.LENGTH_LIMIT.template().bind(
                Arg.text("part", part),
                Arg.number("limit", limit));
        this.fail(JsonCodes.LENGTH_LIMIT, offset, message);
    }

    /**
     * Makes one error terminal and exposes it as the pending token.
     *
     * @param code specific JSON code
     * @param offset UTF-16 anchor offset
     * @param message fully bound structured message
     */
    private void fail(@NotNull final JsonCodes code, final int offset, @NotNull final Message message) {
        this.error = new JsonError(code, offset, message);
        this.state = FAILED;
        this.setPending(JsonToken.ERROR, offset, null, null);
    }

    /**
     * Returns the exact expectation for an input-ending or invalid value position.
     *
     * @return one stable diagnostic argument text
     */
    @NotNull
    private String expectedForState() {
        return switch (this.state) {
            case VALUE_TOP, ARRAY_VALUE, OBJECT_VALUE -> "a value";
            case ARRAY_FIRST -> "a value or ']'";
            case ARRAY_NEXT -> "',' or ']'";
            case OBJECT_FIRST -> "a member name or '}'";
            case OBJECT_NAME -> "a member name";
            case OBJECT_NEXT -> "',' or '}'";
            default -> "a value";
        };
    }
}
