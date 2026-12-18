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

package de.splatgames.aether.nodes.parse.grammar;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.RecoveryScope;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Supplies enum-typed conveniences and bounded recovery loops for a hand-written recursive-descent grammar.
 *
 * <p>A language subclasses the base, declares ordinary grammar methods and creates one grammar object for each
 * {@link Parser}. Enum constants are mapped by the supplied {@link EnumKinds}; open-registry kinds remain available
 * through the overloads that accept {@link SyntaxKind}. Every operation delegates to the same event parser, so a
 * grammar can start in value mode and later add markers without changing its token decisions or recovery behaviour.
 *
 * <h2>Usage</h2>
 * The grammar factory passed to the parsing driver creates the subclass for the parser owned by that invocation:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=signatureParser :
 * final ParseResult<Signature> result = Parsing.parse(
 *         tokens, parser -> new SignatureParser(parser, KINDS),
 *         SignatureParser::signature);
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Recovery and termination</h2>
 * {@link #separated(Enum, Enum, KindSet, Supplier)} and
 * {@link #repeatUntil(KindSet, KindSet, Runnable, String)} consume at least one significant token per continuing
 * iteration. A matching element callback that consumes nothing raises {@link
 * de.splatgames.aether.nodes.parse.GrammarException} with {@code AN0290} rather than spinning. The wrapped parser
 * enforces fuel, event and repeated-error limits and polls cancellation at bounded intervals. The callbacks may use
 * nested recovery scopes; scopes opened by these helpers are closed even when a callback throws.
 *
 * <h2>Lifecycle and thread safety</h2>
 * An instance is single-use and confined to the thread that drives its parser. It retains only the parser and immutable
 * enum binding. Reusing it after parser finalization fails with the parser's {@link IllegalStateException} contract.
 *
 * @param <E> the enum that declares the language's built-in syntax kinds
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser
 * @see EnumKinds
 */
public abstract class ParserBase<E extends Enum<E> & KindDeclaration> {

    /**
     * Message used when list recovery wraps a token that is not an element or boundary.
     */
    @NotNull
    private static final String UNEXPECTED_ELEMENT = "unexpected token in list";

    /**
     * Single-use event parser receiving every grammar operation.
     */
    @NotNull
    private final Parser parser;

    /**
     * Enum-to-kind binding from the parser's registry.
     */
    @NotNull
    private final EnumKinds<E> kinds;

    /**
     * Creates a grammar facade for one parser and one enum binding from the same registry.
     *
     * @param parser the single-use parser to drive
     * @param kinds the enum binding used by typed overloads
     * @throws NullPointerException if {@code parser} or {@code kinds} is {@code null}
     * @throws IllegalArgumentException if {@code kinds} belongs to a registry other than the parser vocabulary
     */
    @SuppressWarnings("ReferenceEquality")
    protected ParserBase(@NotNull final Parser parser, @NotNull final EnumKinds<E> kinds) {
        this.parser = Objects.requireNonNull(parser, "parser");
        this.kinds = Objects.requireNonNull(kinds, "kinds");
        if (this.kinds.registry() != this.parser.vocabulary().registry()) {
            throw new IllegalArgumentException("kinds belong to a foreign registry");
        }
    }

    /**
     * Returns the single-use parser driven by the grammar.
     *
     * @return the exact parser supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    protected final Parser parser() {
        return this.parser;
    }

    /**
     * Returns the enum binding used by typed grammar operations.
     *
     * @return the exact binding supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    protected final EnumKinds<E> kinds() {
        return this.kinds;
    }

    /**
     * Maps a declaration constant to its registry-owned syntax kind.
     *
     * @param constant the enum declaration constant
     * @return the syntax kind at the constant's ordinal
     * @throws NullPointerException if {@code constant} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    protected final SyntaxKind kind(@NotNull final E constant) {
        return this.kinds.kind(constant);
    }

    /**
     * Creates an immutable registry-bound set from declaration constants.
     *
     * <p>Duplicate constants collapse to one member.
     *
     * @param first the first declaration constant
     * @param rest additional declaration constants
     * @return a new kind set containing all supplied constants
     * @throws NullPointerException if {@code first}, {@code rest} or an element of {@code rest} is {@code null}
     */
    @NotNull
    @SafeVarargs
    @Contract(value = "_, _ -> new", pure = true)
    protected final KindSet set(@NotNull final E first, @NotNull final E... rest) {
        return this.kinds.setOf(first, rest);
    }

    /**
     * Converts the current significant kind to its declaration constant and burns one parser fuel unit.
     *
     * <p>The result is {@code null} for a plugin or foreign kind not declared by {@code E}. At EOF the result is the
     * EOF constant when the enum declares the vocabulary's EOF kind; otherwise it is {@code null}. The method consumes
     * nothing.
     *
     * @return the current declaration constant, or {@code null} when no enum constant represents the current kind
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @Nullable
    protected final E current() {
        return this.kinds.constant(this.parser.current());
    }

    /**
     * Tests the current token against a declaration constant, records it as expected and burns one fuel unit.
     *
     * @param kind the declaration constant to test
     * @return {@code true} when the current kind matches
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean at(@NotNull final E kind) {
        return this.parser.at(this.kind(kind));
    }

    /**
     * Tests the current token against an open-registry kind, records it as expected and burns one fuel unit.
     *
     * @param kind the syntax kind to test
     * @return {@code true} when the current kind matches
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean at(@NotNull final SyntaxKind kind) {
        return this.parser.at(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Tests whether the current kind belongs to a set, records every member as expected and burns one fuel unit.
     *
     * @param kinds the registry-bound set to test
     * @return {@code true} when the current kind is a member
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if {@code kinds} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean atAny(@NotNull final KindSet kinds) {
        return this.parser.atAny(Objects.requireNonNull(kinds, "kinds"));
    }

    /**
     * Reports whether the cursor is at final EOF without burning fuel or consuming input.
     *
     * @return {@code true} exactly at the EOF significant position
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean atEof() {
        return this.parser.atEof();
    }

    /**
     * Consumes a matching declaration kind without adding it to the expected-token set.
     *
     * <p>The test burns one fuel unit. EOF is never consumed.
     *
     * @param kind the declaration constant to consume
     * @return {@code true} when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the test exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean eat(@NotNull final E kind) {
        return this.parser.eat(this.kind(kind));
    }

    /**
     * Consumes a matching open-registry kind without adding it to the expected-token set.
     *
     * <p>The test burns one fuel unit. EOF is never consumed.
     *
     * @param kind the syntax kind to consume
     * @return {@code true} when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the test exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean eat(@NotNull final SyntaxKind kind) {
        return this.parser.eat(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Consumes a required declaration kind or reports {@code AN0200} without consuming on mismatch.
     *
     * @param kind the required declaration constant
     * @return {@code true} when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean expect(@NotNull final E kind) {
        return this.parser.expect(this.kind(kind));
    }

    /**
     * Consumes a required open-registry kind or reports {@code AN0200} without consuming on mismatch.
     *
     * @param kind the required syntax kind
     * @return {@code true} when a matching non-EOF token was consumed
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final boolean expect(@NotNull final SyntaxKind kind) {
        return this.parser.expect(Objects.requireNonNull(kind, "kind"));
    }

    /**
     * Consumes the current non-EOF significant token with its original kind.
     *
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0290} when called at EOF
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final void bump() {
        this.parser.bump();
    }

    /**
     * Consumes and returns a required declaration token or a missing-token sentinel after reporting {@code AN0200}.
     *
     * @param kind the required declaration constant
     * @return the matched token, or a zero-width token whose index is {@code -1}
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final Token take(@NotNull final E kind) {
        return this.parser.take(this.kind(kind));
    }

    /**
     * Consumes a required token and returns its exact spelling.
     *
     * <p>A mismatch reports {@code AN0200}, consumes nothing and returns the empty string. A matched zero-width token
     * also has an empty spelling; callers distinguish a missing token through diagnostics when that distinction
     * matters. Reading a matched token is linear in its UTF-16 length and burns no fuel beyond the required-kind test.
     *
     * @param kind the required declaration constant
     * @return the exact matched spelling, or the empty string for a missing token
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final String takeText(@NotNull final E kind) {
        final Token token = this.take(kind);
        return token.isMissing() ? "" : this.parser.tokens().text(token.index());
    }

    /**
     * Consumes a required token and decodes its spelling as an unsigned-shape decimal {@code long} literal.
     *
     * <p>The accepted spelling is one or more ASCII decimal digits without a sign, prefix, suffix or separator. A
     * language lexes a sign separately and applies it after decoding. Consequently {@link Long#MIN_VALUE} cannot be
     * represented directly: the magnitude {@code 9223372036854775808} reports {@code AN0103}. Languages needing
     * separators, another radix, unsigned bits or arbitrary precision use {@link IntegerLiterals} directly.
     *
     * <p>A missing token has already reported {@code AN0200}; it consumes nothing, returns {@code 0} and adds no
     * literal diagnostic. Overflow reports {@code AN0103}, an invalid digit (including a separator) reports
     * {@code AN0111}, and an empty spelling reports {@code AN0104}. Every diagnostic labels the
     * complete token span and bypasses parser cascade suppression. The syntax error stores the parser position after
     * the consumed literal.
     *
     * <p>Both a successfully decoded zero and every failure return {@code 0}; diagnostics distinguish those outcomes.
     * Decoding performs one linear scan over the token spelling and allocates no arbitrary-precision value.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=takeLongLiteral :
     * final ParseResult<Long> result = Parsing.parse(
     *         tokens("9223372036854775808"), parser -> new SignatureParser(parser, KINDS),
     *         SignatureParser::number);
     * return result.diagnostics().getFirst().message().toPlainString();
     * }
     * <!-- @formatter:on -->
     *
     * @param kind the required declaration constant
     * @return the decoded non-negative value, or {@code 0} after a missing or malformed literal
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final long takeLong(@NotNull final E kind) {
        final Token token = this.take(kind);
        if (token.isMissing()) {
            return 0L;
        }
        final TokenInput tokens = this.parser.tokens();
        final String text = tokens.text(token.index());
        final IntegerResult result = IntegerLiterals.parseLong(text, 0, text.length(), 10, -1, false);
        final Span literalSpan = Span.of(tokens.unitId(token.index()), token.start(), token.end());
        return switch (result) {
            case IntegerResult.Value(final long bits) -> bits;
            case IntegerResult.Overflow(_) -> {
                final Message message = LexCodes.INTEGER_TOO_LARGE.template().bind(Arg.type("type", "long"));
                this.report(LexCodes.INTEGER_TOO_LARGE, message, literalSpan);
                yield 0L;
            }
            case IntegerResult.Malformed(final int offset, final IntegerResult.Problem problem) -> {
                switch (problem) {
                    case INVALID_DIGIT -> {
                        final int codePoint = text.codePointAt(offset);
                        final String digit = new String(Character.toChars(codePoint));
                        final Message message = LexCodes.INVALID_DIGIT.template().bind(
                                Arg.code("digit", digit), Arg.number("radix", 10));
                        this.report(LexCodes.INVALID_DIGIT, message, literalSpan);
                    }
                    case MISPLACED_SEPARATOR -> this.report(
                            LexCodes.MISPLACED_SEPARATOR,
                            LexCodes.MISPLACED_SEPARATOR.template().bind(), literalSpan);
                    case EMPTY -> this.report(
                            LexCodes.MALFORMED_NUMBER,
                            LexCodes.MALFORMED_NUMBER.template().bind(), literalSpan);
                }
                yield 0L;
            }
        };
    }

    /**
     * Opens a marker at the current significant position.
     *
     * @return a fresh event marker or the shared inert value-mode marker
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final Marker open() {
        return this.parser.open();
    }

    /**
     * Completes a marker with an enum-declared node kind.
     *
     * @param marker the open marker to complete
     * @param kind the declaration constant for the node kind
     * @return the completed marker ending at the current position
     * @throws NullPointerException if {@code marker} or {@code kind} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0292} if the kind is not a node or the
     *         marker is no longer open
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final CompletedMarker complete(@NotNull final Marker marker, @NotNull final E kind) {
        return Objects.requireNonNull(marker, "marker").complete(this.kind(kind));
    }

    /**
     * Records a cascade-suppressible {@code AN0201} diagnostic without consuming input.
     *
     * @param message the complete lower-case diagnostic message
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final void error(@NotNull final String message) {
        this.parser.error(Objects.requireNonNull(message, "message"));
    }

    /**
     * Records cascade-suppressible {@code AN0201} and consumes one unexpected token in an error node.
     *
     * <p>At EOF the diagnostic is recorded without consuming.
     *
     * @param message the complete lower-case diagnostic message
     * @throws NullPointerException if {@code message} is {@code null}
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final void bumpError(@NotNull final String message) {
        this.parser.bumpError(Objects.requireNonNull(message, "message"));
    }

    /**
     * Records a diagnostic with the grammar's own code, labelled at one source span.
     *
     * <p>This is how a language or kit reports a code it declares itself: {@link #error(String)} and
     * {@link #bumpError(String)} only ever report the framework's generic syntax error. The diagnostic carries
     * {@code span} as its primary label and goes through {@link Parser#report(Diagnostic)}, so it is never
     * cascade-suppressed and does not suppress later parser errors. It is still counted by the repeated-error bound and
     * removed by checkpoint rewind. Nothing is consumed.
     *
     * <p>{@code span} names its source unit explicitly, because a grammar reading included text can report on a unit
     * other than the current one. For offsets in the unit being parsed, {@code Span.of(parser().currentSpan().unit(),
     * start, end)} builds it. After {@link #take(Enum)}, {@link #reportAt(DiagnosticCode, Message, Token)} labels the
     * taken token directly.
     *
     * @param code the diagnostic code, typically a constant of the grammar's own code enum
     * @param message the message bound from the template of {@code code}
     * @param span the source range the primary label covers
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code code} is retired or the message is longer than 65,536 UTF-16 units
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final void report(@NotNull final DiagnosticCode code, @NotNull final Message message,
                                @NotNull final Span span) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(span, "span");
        this.parser.report(Diagnostic.builder(code, message).label(Label.primary(span)).build());
    }

    /**
     * Returns the current significant token's source span and burns one parser fuel unit.
     *
     * <p>The operation delegates to {@link Parser#currentSpan()} and takes constant time.
     *
     * @return a half-open span in the current token's source unit
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0291} when the lookup exhausts fuel
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final Span currentSpan() {
        return this.parser.currentSpan();
    }

    /**
     * Returns the source span represented by a token produced by the wrapped parser.
     *
     * <p>A matched token uses its indexed input token's source unit and exact offsets. The input index and offsets must
     * still identify the same token in the parser's effective input; a parser-dependent relex keeps every consumed
     * prefix token stable. Matched tokens remain resolvable after parser finalization because the input remains
     * available.
     *
     * <p>For a missing token the result is the zero-width insertion point that {@link #take(Enum)} reported, in the
     * unit
     * of the parser's current insertion point. Called before the cursor moves on, it equals the {@code AN0200} label
     * exactly; after the cursor has crossed into another source unit of a multi-unit input the unit is that of the new
     * insertion point. Resolving a missing token after parser finalization is not permitted. The operation consumes
     * nothing, burns no fuel and takes constant time.
     *
     * @param token the matched or missing token produced by the wrapped parser
     * @return the token's half-open source span
     * @throws NullPointerException if {@code token} is {@code null}
     * @throws IllegalArgumentException if a matched token's index or offsets do not identify the parser's input token
     * @throws IllegalStateException if {@code token} is missing and the parser was finished
     */
    @NotNull
    @Contract(pure = true)
    protected final Span span(@NotNull final Token token) {
        Objects.requireNonNull(token, "token");
        if (token.isMissing()) {
            return Span.of(this.parser.insertionSpan().unit(), token.start(), token.end());
        }
        final TokenInput tokens = this.parser.tokens();
        final int index = token.index();
        if (index >= tokens.size()
                || tokens.start(index) != token.start()
                || tokens.end(index) != token.end()) {
            throw new IllegalArgumentException("token does not belong to this parser's input: " + token);
        }
        return Span.of(tokens.unitId(index), token.start(), token.end());
    }

    /**
     * Records a diagnostic with the grammar's own code, labelled at a matched or missing token.
     *
     * <p>The diagnostic has the same cascade, rewind and repeated-error semantics as
     * {@link #report(DiagnosticCode, Message, Span)}. A missing token labels the zero-width insertion point used by its
     * preceding {@code AN0200}; the language diagnostic remains unsuppressed. Nothing is consumed and no fuel is
     * burned.
     *
     * @param code the diagnostic code, typically a constant of the grammar's own code enum
     * @param message the message bound from the template of {@code code}
     * @param token the matched or missing token to label
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code code} is retired, the message is longer than 65,536 UTF-16 units or a
     *         matched token does not identify the parser's input token
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws IllegalStateException if the parser was finished
     */
    protected final void reportAt(@NotNull final DiagnosticCode code, @NotNull final Message message,
                                  @NotNull final Token token) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(token, "token");
        this.report(code, message, this.span(token));
    }

    /**
     * Pushes cumulative recovery boundaries until the returned scope closes.
     *
     * @param kinds the boundary set from the parser's registry
     * @return a new open recovery scope intended for try-with-resources
     * @throws NullPointerException if {@code kinds} is {@code null}
     * @throws IllegalArgumentException if {@code kinds} belongs to another registry
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final RecoveryScope recoverAt(@NotNull final KindSet kinds) {
        return this.parser.recoverAt(Objects.requireNonNull(kinds, "kinds"));
    }

    /**
     * Enters one guarded recursive grammar level or skips an over-deep balanced group.
     *
     * @return a live scope, or an overflowed scope after recording {@code AN0202} visibly at most once per parse and
     *         skipping input
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0293} after too many diagnostics at one
     *         position without reaching a lower grammar-nesting depth
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0206} when event recording exceeds its
     *         limit
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested while scanning a group
     * @throws IllegalStateException if the parser was finished
     */
    @NotNull
    protected final NestingScope nest() {
        return this.parser.nest();
    }

    /**
     * Parses {@code element (separator element)* separator?} without consuming the closing token.
     *
     * <p>The loop records the closing kind before the separator so an EOF after an element reports them in that order.
     * A missing separator before another element reports {@code AN0200} and continues. Stray tokens, including repeated
     * separators, are wrapped one at a time in error nodes; recovery stops at an ancestor boundary. A callback result
     * of {@code null} is omitted, so every later element moves up one index: a grammar that reads the result by
     * position, such as the n-th parameter, returns a placeholder for a malformed element instead. The returned list
     * is an unmodifiable copy and never contains {@code null}. An unexpected close bracket other than {@code close}
     * ends
     * the list as a recovery boundary and is not consumed.
     *
     * <p>The closer wins when {@code separator} and {@code close} name the same kind. Work is linear in the number of
     * remaining significant tokens plus callback work; parser lookups and consumption perform bounded cancellation
     * polling.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=separatedList :
     * final ParseResult<List<String>> result = Parsing.parse(
     *         tokens("(x, y, z)"), parser -> new SignatureParser(parser, KINDS),
     *         SignatureParser::names);
     * return String.join("/", result.valueOrThrow());
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> the retained element value type
     * @param separator the declaration kind between elements
     * @param close the declaration kind that ends the list without being consumed
     * @param elementFirst the registry-bound FIRST set for an element
     * @param element the callback that parses one element and may return {@code null} to omit it
     * @return an unmodifiable non-null list in source order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code elementFirst} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0290} when a matching element callback
     *         and separator consume no input
     * @throws de.splatgames.aether.nodes.parse.GrammarException when parser fuel, event or repeated-error limits are
     *         exhausted
     * @throws IllegalStateException if the parser was finished
     * @throws RuntimeException if {@code element} throws; the exception propagates unchanged
     */
    @NotNull
    protected final <T> @Unmodifiable List<T> separated(@NotNull final E separator,
            @NotNull final E close,
            @NotNull final KindSet elementFirst,
            @NotNull final Supplier<? extends @Nullable T> element) {
        Objects.requireNonNull(separator, "separator");
        Objects.requireNonNull(close, "close");
        Objects.requireNonNull(elementFirst, "elementFirst");
        Objects.requireNonNull(element, "element");
        final SyntaxKind closeKind = this.kind(close);
        final SyntaxKind separatorKind = this.kind(separator);
        final KindSet elementScope = KindSet.of(closeKind, separatorKind);
        final List<T> values = new ArrayList<>();
        while (!this.parser.atEof() && !this.parser.at(closeKind)) {
            final int mark = this.parser.position();
            if (this.parser.atAny(elementFirst)) {
                try (final RecoveryScope _ = this.parser.recoverAt(elementScope)) {
                    final T value = element.get();
                    if (value != null) {
                        values.add(value);
                    }
                }
            } else if (!this.parser.recover(UNEXPECTED_ELEMENT)) {
                break;
            } else {
                continue;
            }
            if (this.parser.at(closeKind)) {
                break;
            }
            if (!this.parser.eat(separatorKind)) {
                this.parser.expect(separatorKind);
                if (this.parser.atEof() || this.parser.atRecovery()) {
                    break;
                }
                if (!this.parser.atAny(elementFirst) && !this.parser.recover(UNEXPECTED_ELEMENT)) {
                    break;
                }
            }
            this.parser.requireAdvanced(mark);
        }
        return List.copyOf(values);
    }

    /**
     * Repeats an element until EOF, a terminator or an ancestor recovery boundary.
     *
     * <p>An empty terminator set means until EOF. A token outside {@code elementFirst} is wrapped in one error node
     * with {@code unexpectedMessage} unless recovery identifies a boundary. Every close bracket is such a boundary, so
     * a close bracket that is neither a terminator nor an element start reports the accumulated {@code AN0200}, remains
     * unconsumed and ends the loop for an enclosing delimited construct to handle. A file-level loop with no enclosing
     * construct must instead include unmatched closers in {@code elementFirst} and wrap them through
     * {@link #bumpError(String)}, or drive a loop directly with {@link #atEof()}, {@link #bumpError(String)} and
     * {@link Parser#requireAdvanced(int)}. Otherwise finalization treats the remaining input as trailing input and
     * reports {@code AN0203}.
     *
     * <p>Each continuing matching callback must consume a token; otherwise {@code AN0290} is raised. Work is linear in
     * the remaining significant tokens plus callback work, and the parser polls cancellation at bounded intervals.
     *
     * @param terminators kinds that stop the loop without being consumed
     * @param elementFirst the registry-bound FIRST set for an element
     * @param element the callback that parses one element
     * @param unexpectedMessage the complete message used for a recovered unexpected token
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a kind set belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException with {@code AN0290} when a matching callback consumes
     *         no
     *         input
     * @throws de.splatgames.aether.nodes.parse.GrammarException when parser fuel, event or repeated-error limits are
     *         exhausted
     * @throws IllegalStateException if the parser was finished
     * @throws RuntimeException if {@code element} throws; the exception propagates unchanged
     */
    protected final void repeatUntil(@NotNull final KindSet terminators, @NotNull final KindSet elementFirst,
                                     @NotNull final Runnable element, @NotNull final String unexpectedMessage) {
        Objects.requireNonNull(terminators, "terminators");
        Objects.requireNonNull(elementFirst, "elementFirst");
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(unexpectedMessage, "unexpectedMessage");
        while (!this.parser.atEof() && !this.parser.atAny(terminators)) {
            final int mark = this.parser.position();
            if (this.parser.atAny(elementFirst)) {
                try (final RecoveryScope _ = this.parser.recoverAt(terminators)) {
                    element.run();
                }
            } else if (!this.parser.recover(unexpectedMessage)) {
                break;
            } else {
                continue;
            }
            this.parser.requireAdvanced(mark);
        }
    }

    /**
     * Parses one guarded delimited region and reports whether recursion may proceed.
     *
     * <p>The nesting guard is entered while the cursor still stands on {@code open}. On overflow the parser records
     * {@code AN0202} visibly at most once per parse, records later overflows as suppressed syntax errors and skips the
     * balanced group; the method performs no further operation and returns {@code false}. Otherwise required delimiters
     * report {@code AN0200} when absent, elements are parsed with
     * {@link #repeatUntil(KindSet, KindSet, Runnable, String)}, and the method returns {@code true} even when a
     * delimiter was missing.
     *
     * @param open the required opening declaration kind
     * @param close the required closing declaration kind
     * @param elementFirst the registry-bound FIRST set for an element
     * @param element the callback that parses one element
     * @param unexpectedMessage the complete message used for a recovered unexpected token
     * @return {@code false} only when the nesting guard handled an overflow
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code elementFirst} belongs to another registry
     * @throws de.splatgames.aether.nodes.parse.GrammarException when parser progress, fuel, event or repeated-error
     *         limits are exhausted
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested while scanning a group
     * @throws IllegalStateException if the parser was finished
     * @throws RuntimeException if {@code element} throws; the exception propagates unchanged
     */
    protected final boolean delimited(@NotNull final E open, @NotNull final E close,
                                      @NotNull final KindSet elementFirst, @NotNull final Runnable element,
                                      @NotNull final String unexpectedMessage) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        Objects.requireNonNull(elementFirst, "elementFirst");
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(unexpectedMessage, "unexpectedMessage");
        try (NestingScope scope = this.parser.nest()) {
            if (scope.overflowed()) {
                return false;
            }
            this.parser.expect(this.kind(open));
            this.repeatUntil(this.set(close), elementFirst, element, unexpectedMessage);
            this.parser.expect(this.kind(close));
            return true;
        }
    }

    /**
     * Returns a bounded summary containing the concrete grammar name and parser cursor state.
     *
     * @return the simple subclass name followed by the wrapped parser summary
     */
    @NotNull
    @Override
    public String toString() {
        return this.getClass().getSimpleName() + "[" + this.parser + "]";
    }
}
