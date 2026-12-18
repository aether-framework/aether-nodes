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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.TreeMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Validates and executes one reusable typed combinator grammar over the core parser.
 *
 * <h2>Usage</h2>
 * Grammar creation analyzes the object graph once. Parsing then creates only a thread-confined executor over the shared
 * immutable program.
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
 * <h2>Definition contract</h2>
 * {@link #of(Vocabulary, OptionalSyntax)} performs an iterative graph walk, validates every kind registry and
 * reference, computes FIRST sets, rejects left recursion, and rejects ambiguous {@link Combinators#anyOf} alternatives.
 * It never
 * invokes user mapping, combining or custom-parser functions. Definition cost is linear in graph nodes and registry
 * words plus pairwise checks within deterministic choices.
 *
 * <h2>Parsing contract</h2>
 * All execution lowers onto public {@link Parser} operations, so token events, expectation caps, cascade suppression,
 * fuel, event limits, cancellation and grammar-bug policy are identical to hand-written parsing. A mismatch records
 * core diagnostics and propagates an internal absent value; user functions are never called with absent parts. The
 * resulting
 * parse value is {@code null} when the root is absent. A present null is allowed, but
 * {@link ParseResult#valueOrThrow()} cannot distinguish it from a missing value and throws when no error exists.
 *
 * <p>Decision probes for optional and repeated syntax record their child's expected description only when that child
 * cannot start. The core parser retains at most eight kind-set references and eight labels at one position, so a
 * pathological stack of probes may truncate an expected list under the same caps as a hand-written grammar.
 *
 * <h2>Recovery</h2>
 * Sequences and delimited groups establish cumulative recovery sets from the FIRST sets of what follows. Repetition
 * uses those boundaries to stop before caller-owned input. When the complete follow is known, a loop wraps unexpected
 * non-boundary tokens in error nodes and continues; separated lists also diagnose and tolerate a missing separator
 * before a starting element. A skipped token records a syntax error, so a later EOF mismatch leaves the input
 * {@link de.splatgames.aether.nodes.parse.InputStatus#INVALID} rather than incomplete. EOF, an active recovery token
 * and every closing bracket remain boundaries.
 *
 * <p>Complete-input {@link #parse} and {@link #parseTree(TokenInput, SyntaxKind)} calls treat EOF as the root follow.
 * Partial-input options and {@link #parseWith(Parser)} leave the root follow unknown, so a root-level loop stops rather
 * than consuming a token that may belong to its caller.
 *
 * <h2>Thread safety</h2>
 * A grammar is immutable and thread-safe. Concurrent parse calls use independent executors. Stored user functions are
 * invoked on parsing threads and must be safe for the way the grammar is shared.
 *
 * @param <T> the root value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Combinators
 * @see Parser
 */
@ApiStatus.Experimental
public final class Grammar<T> {

    /**
     * Grammar vocabulary and registry authority.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Immutable analyzed execution program.
     */
    @NotNull
    private final Program program;

    /**
     * Root FIRST kinds including source kinds used by contextual guards.
     */
    @NotNull
    private final KindSet first;

    /**
     * Bounded one-level root shape retained for {@link #toString()}.
     */
    @NotNull
    private final String rootShape;

    /**
     * Creates a reusable grammar from compiled state.
     *
     * @param vocabulary the grammar vocabulary
     * @param program the analyzed program
     * @param rootShape the bounded root shape
     */
    private Grammar(@NotNull final Vocabulary vocabulary, @NotNull final Program program,
                    @NotNull final String rootShape) {
        this.vocabulary = vocabulary;
        this.program = program;
        KindSet rootFirst = program.firstKinds(0);
        for (final Program.Guard guard : program.guards(0)) {
            rootFirst = rootFirst.with(program.registry().kind(guard.kindId));
        }
        this.first = rootFirst;
        this.rootShape = rootShape;
    }

    /**
     * Validates and compiles a typed grammar graph.
     *
     * <p>The root may be empty-matching. All reported graph problems are collected in deterministic order where
     * analysis remains defined and thrown together as {@link GrammarDefinitionException}. No stored user function is
     * invoked.
     *
     * @param <T> the root value type
     * @param vocabulary the vocabulary whose registry owns every grammar kind
     * @param root the optional or consuming root syntax
     * @return a new immutable reusable grammar
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarDefinitionException if references, registries, recursion or deterministic choices are invalid
     * @throws IllegalStateException if an internal analysis invariant is violated
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static <T> Grammar<T> of(@NotNull final Vocabulary vocabulary,
                                    @NotNull final OptionalSyntax<T> root) {
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(root, "root");
        return new Grammar<>(vocabulary, GrammarCompiler.compile(vocabulary, root.node), root.node.toString());
    }

    /**
     * Parses complete input in value mode with production defaults and a private diagnostics collector.
     *
     * <p>Unexpected trailing input records {@code AN0203} unless partial-input mode is selected through the explicit
     * overload. Grammar bugs follow the default report policy; cancellation propagates unchanged.
     *
     * @param tokens the indexed input ending in the grammar vocabulary's EOF kind
     * @return the immutable value-mode parse result
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IllegalArgumentException if the input uses another kind registry
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws RuntimeException if user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    public ParseResult<T> parse(@NotNull final TokenInput tokens) {
        Objects.requireNonNull(tokens, "tokens");
        return this.parse(tokens, ParseOptions.defaults(), Diagnostics.create());
    }

    /**
     * Parses input in value mode with explicit core-parser settings and diagnostic collection.
     *
     * <p>{@link TreeMode#EVENTS} is rejected because value parsing owns no guaranteed top-level marker; use
     * {@link #parseTree(TokenInput, SyntaxKind, ParseOptions, Diagnostics)} when events are required. A root mismatch
     * yields a null value and diagnostics rather than invoking user functions with placeholders.
     *
     * @param tokens the indexed input ending in the grammar vocabulary's EOF kind
     * @param options immutable value-mode parser settings
     * @param diagnostics the open synchronous diagnostics collector
     * @return the immutable parse result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the input uses another registry or options request event mode
     * @throws de.splatgames.aether.nodes.parse.GrammarException when a bug follows a throwing policy
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    @SuppressWarnings("ReferenceEquality")
    public ParseResult<T> parse(@NotNull final TokenInput tokens, @NotNull final ParseOptions options,
                                @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (tokens.vocabulary().registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("tokens use a different kind registry than the grammar");
        }
        if (options.treeMode() == TreeMode.EVENTS) {
            throw new IllegalArgumentException("parse runs in value mode; use parseTree for events");
        }
        return Parsing.parse(tokens, options, diagnostics, parser -> parser,
                parser -> this.run(parser, !options.partialInput()));
    }

    /**
     * Parses complete input in event mode under a grammar-owned root with production tree defaults.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorTree :
     * final ParseResult<List<String>> result = grammar().parseTree(tokens("a,b"), kind(TK.ROOT));
     * return result.events().dump();
     * }
     * <!-- @formatter:on -->
     *
     * @param tokens the indexed input ending in the grammar vocabulary's EOF kind
     * @param root the node kind used for the grammar-owned root marker
     * @return a result carrying both the typed value and parse events
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if input or root uses another registry or {@code root} is not a node kind
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws RuntimeException if user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    public ParseResult<T> parseTree(@NotNull final TokenInput tokens, @NotNull final SyntaxKind root) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(root, "root");
        return this.parseTree(tokens, root, ParseOptions.tree(), Diagnostics.create());
    }

    /**
     * Parses input in event mode under a grammar-owned root with explicit settings and collection.
     *
     * <p>The root marker is completed even when the grammar root has a missing zero-width marked construct, so
     * malformed input still yields a structurally valid event stream. A grammar bug converted under report policy uses
     * the vocabulary error node as the aborted fallback's outer node rather than {@code root}; the fallback remains
     * lossless.
     *
     * @param tokens the indexed input ending in the grammar vocabulary's EOF kind
     * @param root the node kind used for the grammar-owned root marker
     * @param options immutable event-mode parser settings
     * @param diagnostics the open synchronous diagnostics collector
     * @return a result carrying both the typed value and parse events
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if input or root uses another registry, {@code root} is not a node kind, or
     *         options do not request event mode
     * @throws de.splatgames.aether.nodes.parse.GrammarException when a bug follows a throwing policy
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws IllegalStateException if parser finalization detects a structural grammar defect
     * @throws RuntimeException if user code throws; the exception propagates unchanged
     */
    @NotNull
    @CheckReturnValue
    @SuppressWarnings("ReferenceEquality")
    public ParseResult<T> parseTree(@NotNull final TokenInput tokens, @NotNull final SyntaxKind root,
                                    @NotNull final ParseOptions options,
                                    @NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (tokens.vocabulary().registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("tokens use a different kind registry than the grammar");
        }
        if (options.treeMode() != TreeMode.EVENTS) {
            throw new IllegalArgumentException("parseTree requires TreeMode.EVENTS, found " + options.treeMode());
        }
        if (root.registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("root belongs to a foreign registry");
        }
        if (!root.isNode()) {
            throw new IllegalArgumentException("root must be a node kind: " + root.qualifiedName());
        }
        return Parsing.parse(tokens, options, diagnostics, parser -> parser, parser -> {
            final Marker rootMarker = parser.open();
            final T value = this.run(parser, !options.partialInput());
            rootMarker.complete(root);
            return value;
        });
    }

    /**
     * Runs the grammar root at an existing parser's current position without finishing that parser.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorMixing :
     * final Grammar<String> grammar = Grammar.of(VOCABULARY, IDENT);
     * final ParseResult<String> result = Parsing.parse(tokens("name"), parser -> parser,
     *         parser -> grammar.parseWith(parser));
     * return result.valueOrThrow();
     * }
     * <!-- @formatter:on -->
     *
     * <p>The parser's options, current expectations, recovery scopes, fuel and diagnostics remain authoritative. The
     * root follow remains unknown, so root-level loops stop before non-starting input instead of skipping tokens that
     * may belong to the caller. A root mismatch returns {@code null}. User and parser exceptions propagate unchanged.
     *
     * @param parser the active parser on which to execute the root
     * @return the root value, including a present {@code null}, or {@code null} for an absent root
     * @throws NullPointerException if {@code parser} is {@code null}
     * @throws IllegalArgumentException if the parser uses another kind registry
     * @throws IllegalStateException if the parser was already finished
     * @throws de.splatgames.aether.nodes.parse.GrammarException if a grammar bug follows a throwing policy
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     * @throws RuntimeException if user code throws; the exception propagates unchanged
     */
    @Nullable
    @SuppressWarnings("ReferenceEquality")
    public T parseWith(@NotNull final Parser parser) {
        Objects.requireNonNull(parser, "parser");
        if (parser.vocabulary().registry() != this.vocabulary.registry()) {
            throw new IllegalArgumentException("parser uses a different kind registry than the grammar");
        }
        parser.currentIndex();
        return this.run(parser, false);
    }

    /**
     * Returns the root FIRST kinds, including source identifier kinds used by contextual guards.
     *
     * @return an immutable set built against the grammar registry
     */
    @NotNull
    @Contract(pure = true)
    public KindSet first() {
        return this.first;
    }

    /**
     * Returns the vocabulary that supplies the grammar's kind registry and parser policies.
     *
     * @return the exact vocabulary passed to {@link #of(Vocabulary, OptionalSyntax)}
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns a deterministic grammar description without invoking user functions.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=combinatorDescribe :
     * final Grammar<String> grammar = Grammar.of(VOCABULARY,
     *         IDENT.then(DOT.then(IDENT).many(),
     *                 (head, tail) -> head + String.join("", tail)));
     * return grammar.describe();
     * }
     * <!-- @formatter:on -->
     *
     * <p>The first line names {@code root}, followed by references in discovery order. The iterative renderer expands
     * ordinary shared graph nodes as written and caps output at 100,000 UTF-16 units before appending a truncation
     * marker.
     * It never invokes mapping, combining or custom-parser functions.
     *
     * @return the bounded multi-line grammar description without a trailing newline
     */
    @NotNull
    @Contract(pure = true)
    public String describe() {
        return GrammarDescriber.describe(this.program);
    }

    /**
     * Returns a bounded summary without traversing the grammar graph.
     *
     * @return the root shape, node count and reference count
     */
    @NotNull
    @Override
    public String toString() {
        return "Grammar[root=" + this.rootShape + ", nodes=" + this.program.size()
                + ", references=" + this.program.referenceCount() + ']';
    }

    /**
     * Executes the immutable program and casts its erased value to the grammar's root type.
     *
     * @param parser the active core parser
     * @param rootFollowIsEof whether EOF is known to follow the grammar root
     * @return the typed root value or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private T run(@NotNull final Parser parser, final boolean rootFollowIsEof) {
        return (T) new Executor(parser, this.program, rootFollowIsEof).run();
    }
}
