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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;

/**
 * Pairs one matcher with the transcriber and definition tokens used after a successful match.
 *
 * <p>Construction validates structural API invariants: literal kinds and delimiter pairs belong to the definition
 * vocabulary, literals are significant non-delimiter tokens, and every output-copy index excludes EOF. Semantic
 * definition errors such as duplicate binders, invalid repetition depths, and follow-set violations are diagnostics
 * emitted by {@link PatternMacro.Builder#build(de.splatgames.aether.nodes.diagnostic.report.Diagnostics)}.
 *
 * <p>Both node lists are copied. Validation walks arbitrary nesting iteratively. Values are immutable and thread-safe
 * when the supplied definition token input is immutable.
 *
 * @param matcher the top-level matcher sequence
 * @param transcriber the top-level output sequence
 * @param definitionTokens the token input referenced by copy nodes
 * @param definition the optional definition-time diagnostic anchor
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatternMacro
 */
@ApiStatus.Experimental
public record MacroRule(@NotNull @Unmodifiable List<MatcherNode> matcher,
        @NotNull @Unmodifiable List<TranscriberNode> transcriber,
        @NotNull TokenInput definitionTokens,
        @Nullable Span definition) {

    /**
     * Snapshots both node lists and validates vocabulary and range invariants iteratively.
     *
     * @throws NullPointerException if a required component or a node-list element is {@code null}
     * @throws IllegalArgumentException if a kind or pair belongs to another registry, a literal is not a significant
     *         non-delimiter token, a pair is not configured by the vocabulary, a copy includes EOF, or an output
     *         delimiter index names trivia
     */
    @SuppressWarnings("RequireJavadocComplete")
    public MacroRule {
        matcher = List.copyOf(Objects.requireNonNull(matcher, "matcher"));
        transcriber = List.copyOf(Objects.requireNonNull(transcriber, "transcriber"));
        Objects.requireNonNull(definitionTokens, "definitionTokens");
        validateMatcher(matcher, definitionTokens.vocabulary());
        validateTranscriber(transcriber, definitionTokens);
    }

    /**
     * Validates all literal matcher kinds and delimiter pairs with an explicit stack.
     *
     * @param roots the top-level matcher sequence
     * @param vocabulary the definition vocabulary
     * @throws IllegalArgumentException if a matcher node violates vocabulary invariants
     */
    private static void validateMatcher(@NotNull final List<MatcherNode> roots,
            @NotNull final Vocabulary vocabulary) {
        final ArrayDeque<MatcherNode> pending = new ArrayDeque<>();
        pushReverse(roots, pending);
        while (!pending.isEmpty()) {
            final MatcherNode node = pending.pop();
            if (node instanceof MatcherNode.Exact exact) {
                validateExact(exact, vocabulary);
            } else if (node instanceof MatcherNode.Delimited delimited) {
                final BracketPair pair = delimited.pair();
                if (pair != null) {
                    requireRegistry(pair.open(), vocabulary);
                    requireRegistry(pair.close(), vocabulary);
                    if (!vocabulary.brackets().contains(pair)) {
                        throw new IllegalArgumentException(
                                "delimiter pair " + pair.open().name() + ".." + pair.close().name()
                                        + " is not configured by the definition vocabulary");
                    }
                }
                pushReverse(delimited.body(), pending);
            } else if (node instanceof MatcherNode.Repeat repeat) {
                if (repeat.separator() != null) {
                    validateExact(repeat.separator(), vocabulary);
                }
                pushReverse(repeat.body(), pending);
            }
        }
    }

    /**
     * Validates one exact matcher as a significant non-delimiter token of the definition vocabulary.
     *
     * @param exact the matcher to validate
     * @param vocabulary the definition vocabulary
     * @throws IllegalArgumentException if the exact matcher violates a kind invariant
     */
    private static void validateExact(@NotNull final MatcherNode.Exact exact,
            @NotNull final Vocabulary vocabulary) {
        final SyntaxKind kind = exact.kind();
        requireRegistry(kind, vocabulary);
        if (!kind.isToken() || kind.isTrivia() || kind == vocabulary.eof()) {
            throw new IllegalArgumentException("exact matcher kind " + kind.name() + " is not a significant token");
        }
        if (vocabulary.isOpenBracket(kind.id()) || vocabulary.isCloseBracket(kind.id())) {
            throw new IllegalArgumentException("delimiters are matched with Delimited: " + kind.name());
        }
    }

    /**
     * Requires one kind to belong to the definition vocabulary's registry.
     *
     * @param kind the kind to inspect
     * @param vocabulary the definition vocabulary
     * @throws IllegalArgumentException if registries differ
     */
    private static void requireRegistry(@NotNull final SyntaxKind kind,
            @NotNull final Vocabulary vocabulary) {
        if (kind.registry() != vocabulary.registry()) {
            throw new IllegalArgumentException(
                    "kind " + kind.qualifiedName() + " belongs to another kind registry");
        }
    }

    /**
     * Validates every definition-token range and delimiter output index with an explicit stack.
     *
     * @param roots the top-level transcriber sequence
     * @param tokens the definition token input
     * @throws IllegalArgumentException if a node includes EOF or a delimiter index names trivia
     */
    private static void validateTranscriber(@NotNull final List<TranscriberNode> roots,
            @NotNull final TokenInput tokens) {
        final int eof = tokens.size() - 1;
        final ArrayDeque<TranscriberNode> pending = new ArrayDeque<>();
        pushTranscriberReverse(roots, pending);
        while (!pending.isEmpty()) {
            final TranscriberNode node = pending.pop();
            if (node instanceof TranscriberNode.Copy copy) {
                requireCopyBound(copy, eof);
            } else if (node instanceof TranscriberNode.RepeatOut repeat) {
                if (repeat.separator() != null) {
                    requireCopyBound(repeat.separator(), eof);
                }
                pushTranscriberReverse(repeat.body(), pending);
            } else if (node instanceof TranscriberNode.DelimitedOut delimited) {
                if (delimited.close() >= eof) {
                    throw new IllegalArgumentException("output delimiter range includes definition EOF");
                }
                if (tokens.kind(delimited.open()).isTrivia() || tokens.kind(delimited.close()).isTrivia()) {
                    throw new IllegalArgumentException("output delimiter indices must name significant tokens");
                }
                pushTranscriberReverse(delimited.body(), pending);
            }
        }
    }

    /**
     * Requires a copy's exclusive end not to pass the definition EOF index.
     *
     * @param copy the copy range
     * @param eof the excluded EOF index
     * @throws IllegalArgumentException if the copy includes EOF or lies beyond the input
     */
    private static void requireCopyBound(@NotNull final TranscriberNode.Copy copy, final int eof) {
        if (copy.to() > eof) {
            throw new IllegalArgumentException("definition copy range includes EOF: ["
                    + copy.from() + ", " + copy.to() + ")");
        }
    }

    /**
     * Pushes matcher nodes in reverse order to preserve pre-order traversal.
     *
     * @param nodes the child sequence
     * @param pending the work stack
     */
    private static void pushReverse(@NotNull final List<MatcherNode> nodes,
            @NotNull final ArrayDeque<MatcherNode> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(nodes.get(index));
        }
    }

    /**
     * Pushes transcriber nodes in reverse order to preserve pre-order traversal.
     *
     * @param nodes the child sequence
     * @param pending the work stack
     */
    private static void pushTranscriberReverse(@NotNull final List<TranscriberNode> nodes,
            @NotNull final ArrayDeque<TranscriberNode> pending) {
        for (int index = nodes.size() - 1; index >= 0; index--) {
            pending.push(nodes.get(index));
        }
    }

    /**
     * Returns a shallow count summary without traversing recursive nodes.
     *
     * @return the top-level matcher and transcriber node counts
     */
    @NotNull
    @Override
    public String toString() {
        return "MacroRule[" + this.matcher.size() + " matcher nodes, "
                + this.transcriber.size() + " transcriber nodes]";
    }
}
