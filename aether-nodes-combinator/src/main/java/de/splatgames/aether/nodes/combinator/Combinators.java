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

package de.splatgames.aether.nodes.combinator;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.Token;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.grammar.OperatorTable;
import de.splatgames.aether.nodes.parse.grammar.PrattValues;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Creates leaf, choice, reference, expression and empty-success forms used to assemble typed grammars.
 *
 * <h2>Usage</h2>
 * A grammar is ordinary Java object construction. No lambda is invoked until parsing begins.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=combinatorGrammar :
 * final Syntax<String> qualifiedName = IDENT.then(
 *         DOT.then(IDENT).many(),
 *         (head, tail) -> head + String.join("", tail));
 * final Syntax<List<String>> names = qualifiedName.then(
 *         COMMA.then(qualifiedName).many(),
 *         (first, rest) -> {
 *             final List<String> all = new ArrayList<>();
 *             all.add(first);
 *             all.addAll(rest);
 *             return List.copyOf(all);
 *         });
 * final Grammar<List<String>> grammar = Grammar.of(VOCABULARY, names);
 * return grammar.parse(tokens("a.b,c")).valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Token leaves accept only significant, non-EOF token kinds. Graph-wide registry checks, reference validation, FIRST
 * computation, left-recursion detection and deterministic-choice conflicts are performed by {@link Grammar#of}.
 * Choice and custom-parser arrays and sets are retained immutably; caller mutation cannot alter a constructed grammar.
 *
 * <h2>Thread safety</h2>
 * Every returned facade is immutable except for the documented set-once state of {@link SyntaxRef}. Factory methods are
 * thread-safe and retain user functions for invocation on parsing threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Grammar
 * @see Syntax
 */
@ApiStatus.Experimental
public final class Combinators {

    /**
     * Prevents utility-class construction.
     */
    private Combinators() {
        throw new AssertionError("no instances");
    }

    /**
     * Matches one token of {@code kind} and returns its indexed token value.
     *
     * <p>A mismatch records {@code AN0200}, consumes nothing and yields an absent grammar value. The returned token
     * keeps the raw input index and source range supplied by the core parser.
     *
     * @param kind the significant non-EOF token kind to match
     * @return a new consuming token syntax
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is a node, trivia or EOF kind
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Syntax<Token> token(@NotNull final SyntaxKind kind) {
        requireConsumableToken(kind, "token");
        return new SyntaxForm<>(new Node.TokenNode(kind));
    }

    /**
     * Matches one token of {@code kind} and returns its exact source spelling.
     *
     * <p>A mismatch records {@code AN0200}, consumes nothing and yields an absent grammar value. Text is read from the
     * indexed token input only after a successful match.
     *
     * @param kind the significant non-EOF token kind to match
     * @return a new consuming text syntax
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is a node, trivia or EOF kind
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Syntax<String> text(@NotNull final SyntaxKind kind) {
        requireConsumableToken(kind, "text");
        return new SyntaxForm<>(new Node.TextNode(kind));
    }

    /**
     * Matches an identifier kind by spelling, remaps it to {@code kind} and returns the remapped token.
     *
     * <p>The contextual spelling is a guarded FIRST entry. In {@link #anyOf(Syntax, Syntax[])}, a matching contextual
     * guard wins over an alternative that accepts the identifier kind without a spelling guard. Different spellings on
     * the same identifier kind do not conflict.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorContextual :
     * final Syntax<String> property = Combinators.anyOf(
     *         Combinators.contextual(kind(TK.IDENT), "get", kind(TK.GET)).map(token -> "keyword"),
     *         Combinators.text(kind(TK.IDENT)).map(name -> "identifier:" + name));
     * return Grammar.of(VOCABULARY, property).parse(tokens("get")).valueOrThrow();
     * }
     * <!-- @formatter:on -->
     *
     * @param identifier the significant source token kind carrying the spelling
     * @param text the non-empty contextual spelling
     * @param kind the significant token kind recorded and returned on a match
     * @return a new consuming contextual-token syntax
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if either kind is a node, trivia or EOF kind, if {@code text} is empty, or if a
     *         fixed spelling of {@code kind} differs from {@code text}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Syntax<Token> contextual(@NotNull final SyntaxKind identifier, @NotNull final String text,
                                            @NotNull final SyntaxKind kind) {
        Objects.requireNonNull(identifier, "identifier");
        requireConsumableToken(identifier, "contextual identifier");
        Objects.requireNonNull(text, "text");
        requireConsumableToken(kind, "contextual kind");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("contextual text must not be empty");
        }
        final String fixedText = kind.fixedText();
        if (fixedText != null && !fixedText.equals(text)) {
            throw new IllegalArgumentException("contextual text " + Node.quote(text) + " differs from fixed text "
                    + Node.quote(fixedText) + " of " + kind.qualifiedName());
        }
        return new SyntaxForm<>(new Node.ContextualNode(identifier, text, kind));
    }

    /**
     * Selects one alternative by precomputed FIRST dispatch without backtracking.
     *
     * <p>At least one alternative is required. Shared unguarded FIRST kinds and identical contextual guards are
     * rejected by {@link Grammar#of}; use {@link #attemptAnyOf(Syntax, Syntax[])} when alternatives intentionally share
     * a prefix.
     * A contextual guard wins over an unguarded alternative of the same identifier kind when its spelling matches.
     *
     * @param <T> the common result type
     * @param first the first consuming alternative
     * @param rest the remaining consuming alternatives in dispatch order
     * @return a new consuming deterministic choice
     * @throws NullPointerException if {@code first}, {@code rest} or an element of {@code rest} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    @SafeVarargs
    public static <T> Syntax<T> anyOf(@NotNull final Syntax<? extends T> first,
                                       @NotNull final Syntax<? extends T>... rest) {
        return choice(false, first, rest);
    }

    /**
     * Selects among alternatives with checkpointed backtracking when several can start at the current token.
     *
     * <p>Candidates are tried in caller order. Every candidate except the last runs in a checkpoint and succeeds only
     * if it records no syntax-error entry, including a cascade-suppressed entry or an entry reported at WARNING or NOTE
     * severity. A failed branch is rewound completely before the next candidate. Nested speculative checkpoints share
     * the parser's fuel budget, so excessive backtracking follows the configured grammar-bug policy. Deterministic
     * {@link #anyOf(Syntax, Syntax[])} is preferred when FIRST sets are disjoint.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorAttempt :
     * final Syntax<String> call = IDENT.followedBy(LP).followedBy(RP).map(name -> "call:" + name);
     * final Syntax<String> member = IDENT.followedBy(DOT).then(IDENT,
     *         (ignored, name) -> "member:" + name);
     * final Grammar<String> grammar = Grammar.of(VOCABULARY, Combinators.attemptAnyOf(call, member));
     * return grammar.parse(tokens("value.name")).valueOrThrow();
     * }
     * <!-- @formatter:on -->
     *
     * @param <T> the common result type
     * @param first the first consuming alternative
     * @param rest the remaining consuming alternatives in attempt order
     * @return a new consuming speculative choice
     * @throws NullPointerException if {@code first}, {@code rest} or an element of {@code rest} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    @SafeVarargs
    public static <T> Syntax<T> attemptAnyOf(@NotNull final Syntax<? extends T> first,
                                              @NotNull final Syntax<? extends T>... rest) {
        return choice(true, first, rest);
    }

    /**
     * Creates an unnamed set-once forward reference.
     *
     * <p>Grammar compilation assigns unnamed references deterministic discovery-order names such as {@code ref1}.
     *
     * @param <T> the referenced value type
     * @return a new unset consuming reference
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static <T> SyntaxRef<T> ref() {
        return new SyntaxRef<>(null);
    }

    /**
     * Creates a named set-once forward reference.
     *
     * @param <T> the referenced value type
     * @param name the non-blank single-line name used in descriptions and definition errors
     * @return a new unset consuming reference
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank or contains CR or LF
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <T> SyntaxRef<T> ref(@NotNull final String name) {
        OptionalSyntax.validateLabel(name, "name");
        return new SyntaxRef<>(name);
    }

    /**
     * Creates a consuming Pratt expression from an operator table, atom syntax and value callbacks.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorExpression :
     * final OperatorTable table = OperatorTable.builder(TK.KINDS)
     *         .infixLeft(1, TK.BINARY, TK.PLUS)
     *         .infixLeft(2, TK.BINARY, TK.STAR)
     *         .build();
     * final Syntax<Long> number = Combinators.text(kind(TK.NUMBER)).map(Long::parseLong);
     * final PrattValues<Long> values = (operator, left, right) ->
     *         operator.id() == kind(TK.PLUS).id()
     *                 ? (left == null ? 0 : left) + (right == null ? 0 : right)
     *                 : (left == null ? 0 : left) * (right == null ? 0 : right);
     * final Grammar<Long> grammar = Grammar.of(VOCABULARY,
     *         Combinators.expression(table, number, values));
     * final ParseResult<Long> result = grammar.parse(tokens("1 + 2 * 3"));
     * final Long value = result.value();
     * return value == null ? 0 : value;
     * }
     * <!-- @formatter:on -->
     *
     * <p>Prefix operators are parsed before {@code atom}; infix, postfix, delimited and ternary operators then follow
     * the table's precedence and associativity. The behavior is that of
     * {@link de.splatgames.aether.nodes.parse.grammar.Pratt#evaluateWithNodes(Parser, OperatorTable,
     * de.splatgames.aether.nodes.parse.grammar.Pratt.ValueAtom, PrattValues)} with the atom syntax used as
     * its value callback. In value mode no event markers are opened. In event mode every operator application is
     * recorded with the node kind declared by the table, and events from {@code atom} remain inside those nodes.
     *
     * <p>The callbacks receive only present operands, including present {@code null} values. If any operand is missing,
     * the corresponding reduction callback is not called and the expression value is absent. A callback may return a
     * present {@code null}. Callback defaults for roles declared by the table may throw {@link IllegalStateException};
     * user exceptions propagate unchanged.
     *
     * <p>FIRST consists of the atom's FIRST set plus {@link OperatorTable#prefixOperators()}. A table from another kind
     * registry and left recursion through the atom are rejected by {@link Grammar#of}. Missing operands report
     * {@code AN0200} with the table's operand label or {@code expression}; non-associative chains report {@code AN0204}
     * once per chain and still reduce left to right.
     *
     * <p>Each expression entry consumes one parser nesting level. Nested expression atoms recurse on the parser thread
     * and remain bounded by the configured maximum nesting; operator chains themselves are iterative. While an atom
     * runs, operator tokens are recovery boundaries for loops and delimited syntax nested inside it. Recovery can
     * therefore stop at an operator before a malformed nested delimiter; that delimiter is absent and the operator
     * remains unconsumed.
     *
     * <p>On JDK 25.0.3 for Linux x86-64, four ordinary tiered-JIT probes after twenty 256-level warm-up parses first
     * overflowed between 610 and 728 nested parentheses on platform threads with a requested 1 MiB stack. The default
     * 512-level limit completed in every probe and leaves stack space for overflow reporting and unwinding under those
     * conditions. Higher limits require a larger stack, such as through
     * {@link de.splatgames.aether.nodes.parse.Parsing#onLargeStack(long, java.util.function.Supplier)}.
     *
     * @param <V> the expression value type
     * @param table the immutable operator table controlling parsing and operator node kinds
     * @param atom the consuming primary-expression syntax
     * @param values callbacks that combine present operand values
     * @return a new consuming expression syntax
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException at parse time if a declared operator role has no value callback
     * @see OperatorTable
     * @see PrattValues
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    @SuppressWarnings("unchecked")
    public static <V> Syntax<V> expression(@NotNull final OperatorTable table,
                                           @NotNull final Syntax<? extends V> atom,
                                           @NotNull final PrattValues<V> values) {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(atom, "atom");
        Objects.requireNonNull(values, "values");
        return new SyntaxForm<>(new Node.ExpressionNode(table, atom.node,
                (PrattValues<Object>) (PrattValues<?>) values));
    }

    /**
     * Creates syntax that succeeds without consuming and produces {@code value}.
     *
     * <p>A present null is allowed and remains distinct internally from an absent match. A grammar rooted at
     * {@code succeed(null)} has no error but {@link de.splatgames.aether.nodes.parse.ParseResult#valueOrThrow()} cannot
     * distinguish that null value and therefore throws {@link IllegalStateException}.
     *
     * @param <T> the produced value type
     * @param value the value produced on every run, possibly {@code null}
     * @return a new empty-success syntax
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static <T> OptionalSyntax<T> succeed(@Nullable final T value) {
        return new OptionalForm<>(new Node.SucceedNode(value));
    }

    /**
     * Creates a consuming escape hatch backed by a user parser function and an explicit FIRST set.
     *
     * <p>The function runs only when the current significant kind belongs to {@code first}. It must consume at least
     * one significant token and leave markers, expectation scopes and checkpoints balanced. Returning without progress
     * raises {@code AN0290} through the core parser's grammar-bug policy. Reporting any diagnostic inside a non-final
     * {@link #attemptAnyOf(Syntax, Syntax[])} candidate rejects and rewinds that candidate, regardless of severity. A
     * returned value may be {@code null}; user exceptions propagate unchanged.
     *
     * @param <T> the produced value type
     * @param first the non-empty significant-token FIRST set
     * @param parse the user function run on a matching parsing thread
     * @return a new consuming custom syntax
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code first} is empty or contains EOF, trivia or a node kind
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <T> Syntax<T> custom(@NotNull final KindSet first,
                                       @NotNull final Function<? super Parser, ? extends T> parse) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(parse, "parse");
        if (first.isEmpty()) {
            throw new IllegalArgumentException("custom first set must not be empty");
        }
        for (final SyntaxKind kind : first.toList()) {
            if (!kind.isToken() || kind.isEof() || kind.isTrivia()) {
                throw new IllegalArgumentException("custom(...) needs consumable token kinds: "
                        + kind.qualifiedName());
            }
        }
        return new SyntaxForm<>(new Node.CustomNode(first, eraseParserFunction(parse)));
    }

    /**
     * Creates a choice after validating and copying caller-owned varargs.
     *
     * @param <T> the common result type
     * @param speculative whether candidates may backtrack
     * @param first the first alternative
     * @param rest the remaining alternatives
     * @return the immutable choice facade
     * @throws NullPointerException if an argument or alternative is {@code null}
     */
    @NotNull
    private static <T> Syntax<T> choice(final boolean speculative, @NotNull final Syntax<? extends T> first,
                                         @NotNull final Syntax<? extends T>[] rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(rest, "rest");
        final Node[] alternatives = new Node[rest.length + 1];
        alternatives[0] = first.node;
        for (int index = 0; index < rest.length; index++) {
            final Syntax<? extends T> alternative = Objects.requireNonNull(rest[index], "rest[" + index + "]");
            alternatives[index + 1] = alternative.node;
        }
        return new SyntaxForm<>(new Node.ChoiceNode(alternatives, speculative));
    }

    /**
     * Requires a token kind that can occur as a parser-visible significant token.
     *
     * @param kind the kind to inspect
     * @param operation the factory name used in the exception
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the kind is not consumable
     */
    private static void requireConsumableToken(@NotNull final SyntaxKind kind,
                                                @NotNull final String operation) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(operation, "operation");
        if (!kind.isToken() || kind.isEof() || kind.isTrivia()) {
            throw new IllegalArgumentException(operation + "(...) needs a consumable token kind: "
                    + kind.qualifiedName());
        }
    }

    /**
     * Erases a typed parser function for storage in the non-generic graph.
     *
     * @param <T> the produced value type
     * @param parse the typed function
     * @return the same function viewed through object values
     */
    @NotNull
    private static <T> Function<Parser, Object> eraseParserFunction(
            @NotNull final Function<? super Parser, ? extends T> parse) {
        return parse::apply;
    }
}
