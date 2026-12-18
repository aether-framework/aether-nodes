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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the ordered NFA with a small exhaustive matcher over generated exact-token repetition rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternMatcherReferenceTest {

    /**
     * Fixed seed that makes all generated rules and inputs reproducible.
     */
    private static final long SEED = 0x5EED_CAFEL;

    @Test
    @DisplayName("three hundred generated structured rules agree with exhaustive parse counting")
    void agreesWithExhaustiveReference() {
        final SplittableRandom random = new SplittableRandom(SEED);
        for (int example = 0; example < 300; example++) {
            final List<MatcherNode> matcher = matcher(random, new BinderNames());
            final List<String> input = input(random);
            final String source = String.join(" ", input);
            final TokenBuffer tokens = MiniRules.tokens(source);
            final MacroRule rule = new MacroRule(matcher, List.of(), MiniRules.tokens(""), null);
            final Diagnostics diagnostics = Diagnostics.create();
            final PatternMacro macro = PatternMacro.builder("m")
                    .rule(rule)
                    .maxMatchStates(1_048_576)
                    .build(diagnostics);
            assertThat(macro)
                    .as("example %s builds rule %s", example, matcher)
                    .isNotNull();
            final MatchResult actual = macro.match(tokens, 0, tokens.size() - 1);
            final long parses = parseSequence(matcher, input, 0).stream()
                    .filter(end -> end == input.size())
                    .count();

            if (parses == 0) {
                assertThat(actual)
                        .as("example %s rule %s input %s", example, matcher, source)
                        .isInstanceOf(MatchResult.NoMatch.class);
            } else if (parses == 1) {
                assertThat(actual)
                        .as("example %s rule %s input %s", example, matcher, source)
                        .isInstanceOf(MatchResult.Matched.class);
            } else {
                assertThat(actual)
                        .as("example %s rule %s input %s", example, matcher, source)
                        .isInstanceOf(MatchResult.Ambiguous.class);
            }
        }
    }

    @Test
    @DisplayName("fragment and delimited matcher cases agree with exhaustive parse counting")
    void agreesWithReferenceForFragmentsAndDelimitedGroups() {
        assertReferenceAgreement(
                List.of(MatcherNode.Bind.of("tree", Fragment.tokenTree())), List.of("[", "a", "]"));
        assertReferenceAgreement(
                List.of(MatcherNode.Delimited.of(MiniRules.PARENS,
                        List.of(MatcherNode.Bind.of("tree", Fragment.tokenTree())))),
                List.of("(", "[", "a", "]", ")"));
        assertReferenceAgreement(
                List.of(MatcherNode.Repeat.of(
                        List.of(MatcherNode.Bind.of("identifier", MiniRules.ident())), exact(","),
                        RepeatKind.ZERO_OR_MORE)),
                List.of("a", ",", "b"));
        assertReferenceAgreement(
                List.of(MatcherNode.Delimited.of(MiniRules.PARENS,
                        List.of(MatcherNode.Bind.of("identifier", MiniRules.ident())))),
                List.of("[", "a", "]"));
    }

    /**
     * Confirms the engine result category against exhaustive parsing for one small structured case.
     *
     * @param matcher the matcher sequence under test
     * @param input significant token spellings
     */
    private static void assertReferenceAgreement(@NotNull final List<MatcherNode> matcher,
            @NotNull final List<String> input) {
        final TokenBuffer tokens = MiniRules.tokens(String.join(" ", input));
        final PatternMacro macro = PatternMacro.builder("m")
                .rule(new MacroRule(matcher, List.of(), MiniRules.tokens(""), null))
                .build(Diagnostics.create());
        final MatchResult actual = macro.match(tokens, 0, tokens.size() - 1);
        final long parses = parseSequence(matcher, input, 0).stream()
                .filter(end -> end == input.size())
                .count();

        if (parses == 0) {
            assertThat(actual).isInstanceOf(MatchResult.NoMatch.class);
        } else if (parses == 1) {
            assertThat(actual).isInstanceOf(MatchResult.Matched.class);
        } else {
            assertThat(actual).isInstanceOf(MatchResult.Ambiguous.class);
        }
    }

    /**
     * Generates one small matcher with exact leaves, fragments, groups, and at most two nested repeat levels.
     *
     * @param random deterministic source
     * @param names source of distinct fragment binder names
     * @return matcher sequence
     */
    @NotNull
    private static List<MatcherNode> matcher(@NotNull final SplittableRandom random, @NotNull final BinderNames names) {
        return matcherSequence(random, names, 0);
    }

    /**
     * Generates one non-empty matcher sequence at the supplied nesting level.
     *
     * @param random deterministic source
     * @param names source of distinct fragment binder names
     * @param depth enclosing delimiter and repetition depth
     * @return immutable matcher sequence
     */
    @NotNull
    private static List<MatcherNode> matcherSequence(@NotNull final SplittableRandom random,
            @NotNull final BinderNames names,
            final int depth) {
        final int size = random.nextInt(1, 4);
        final List<MatcherNode> nodes = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            nodes.add(matcherNode(random, names, depth));
        }
        return List.copyOf(nodes);
    }

    /**
     * Generates one matcher node while bounding recursive shape depth.
     *
     * @param random deterministic source
     * @param names source of distinct fragment binder names
     * @param depth enclosing delimiter and repetition depth
     * @return one non-null matcher node
     */
    @NotNull
    private static MatcherNode matcherNode(@NotNull final SplittableRandom random,
            @NotNull final BinderNames names,
            final int depth) {
        final int shape = depth == 2 ? random.nextInt(3) : random.nextInt(5);
        return switch (shape) {
            case 0 -> exact(random.nextInt(3) == 0 ? "," : random.nextBoolean() ? "a" : "b");
            case 1 -> MatcherNode.Bind.of(
                    names.next(), random.nextBoolean() ? Fragment.tokenTree() : MiniRules.ident());
            case 2 -> exact(random.nextBoolean() ? "a" : "b");
            case 3 -> MatcherNode.Delimited.of(MiniRules.PARENS, matcherSequence(random, names, depth + 1));
            case 4 -> repeat(random);
            default -> throw new IllegalStateException("unsupported generated matcher shape " + shape);
        };
    }

    /**
     * Generates one repetition with a non-empty, non-nullable body.
     *
     * @param random deterministic source
     * @return one repeat matcher
     */
    @NotNull
    private static MatcherNode.Repeat repeat(@NotNull final SplittableRandom random) {
        final RepeatKind kind = RepeatKind.values()[random.nextInt(RepeatKind.values().length)];
        final MatcherNode.Exact separator = kind == RepeatKind.ZERO_OR_ONE || random.nextBoolean()
                ? null : exact(",");
        return MatcherNode.Repeat.of(
                List.of(exact(random.nextInt(3) == 0 ? "," : random.nextBoolean() ? "a" : "b")), separator, kind);
    }

    /**
     * Generates up to five balanced token trees from the fixture alphabet.
     *
     * @param random deterministic source
     * @return significant input spellings
     */
    @NotNull
    private static List<String> input(@NotNull final SplittableRandom random) {
        final List<String> tokens = new ArrayList<>();
        final int size = random.nextInt(6);
        for (int index = 0; index < size; index++) {
            appendTree(tokens, random, 0);
        }
        return List.copyOf(tokens);
    }

    /**
     * Appends one leaf or balanced parenthesis tree.
     *
     * @param tokens destination spellings
     * @param random deterministic source
     * @param depth current group depth
     */
    private static void appendTree(@NotNull final List<String> tokens,
            @NotNull final SplittableRandom random,
            final int depth) {
        if (depth < 2 && random.nextInt(4) == 0) {
            tokens.add("(");
            final int children = random.nextInt(3);
            for (int index = 0; index < children; index++) {
                appendTree(tokens, random, depth + 1);
            }
            tokens.add(")");
            return;
        }
        tokens.add(switch (random.nextInt(3)) {
            case 0 -> "a";
            case 1 -> "b";
            default -> ",";
        });
    }

    /**
     * Creates one exact matcher with the fixture kind implied by its spelling.
     *
     * @param text exact spelling
     * @return matcher node
     */
    @NotNull
    private static MatcherNode.Exact exact(@NotNull final String text) {
        return MatcherNode.Exact.of(
                text.equals(",")
                        ? MiniRules.kind(MiniRules.Kind.COMMA)
                        : MiniRules.kind(MiniRules.Kind.IDENT),
                text);
    }

    /**
     * Enumerates every parse end for a matcher suffix, preserving duplicate derivations.
     *
     * @param nodes matcher sequence
     * @param input significant input spellings
     * @param start input start ordinal
     * @return parse ends with one entry per derivation
     */
    @NotNull
    private static List<Integer> parseSequence(@NotNull final List<MatcherNode> nodes,
            @NotNull final List<String> input,
            final int start) {
        List<Integer> positions = List.of(start);
        for (final MatcherNode node : nodes) {
            final List<Integer> next = new ArrayList<>();
            for (final int position : positions) {
                next.addAll(parseNode(node, input, position));
            }
            positions = List.copyOf(next);
            if (positions.isEmpty()) {
                break;
            }
        }
        return positions;
    }

    /**
     * Enumerates every parse end for one generated node.
     *
     * @param node generated exact or repetition node
     * @param input significant input spellings
     * @param start input start ordinal
     * @return parse ends with duplicate derivations retained
     */
    @NotNull
    private static List<Integer> parseNode(@NotNull final MatcherNode node,
            @NotNull final List<String> input,
            final int start) {
        if (node instanceof final MatcherNode.Exact exact) {
            return start < input.size() && input.get(start).equals(exact.text())
                    ? List.of(start + 1) : List.of();
        }
        if (node instanceof final MatcherNode.Bind bind) {
            return parseFragment(bind.fragment(), input, start);
        }
        if (node instanceof final MatcherNode.Delimited delimited) {
            if (start >= input.size() || !"(".equals(input.get(start))
                    || delimited.pair() != null && delimited.pair() != MiniRules.PARENS) {
                return List.of();
            }
            final int end = tokenTreeEnd(input, start);
            if (end < 0) {
                return List.of();
            }
            return parseSequence(delimited.body(), input, start + 1).stream()
                    .filter(position -> position == end - 1)
                    .map(position -> end)
                    .toList();
        }
        final MatcherNode.Repeat repeat = (MatcherNode.Repeat) node;
        final List<Integer> results = new ArrayList<>();
        if (repeat.kind() != RepeatKind.ONE_OR_MORE) {
            results.add(start);
        }
        List<Integer> frontier = List.of(start);
        for (int iteration = 1; iteration <= input.size() + 1; iteration++) {
            final List<Integer> bodyEnds = new ArrayList<>();
            for (final int position : frontier) {
                bodyEnds.addAll(parseSequence(repeat.body(), input, position));
            }
            if (bodyEnds.isEmpty()) {
                break;
            }
            results.addAll(bodyEnds);
            if (repeat.kind() == RepeatKind.ZERO_OR_ONE) {
                break;
            }
            final List<Integer> continuation = new ArrayList<>();
            for (final int position : bodyEnds) {
                if (repeat.separator() == null) {
                    continuation.add(position);
                } else {
                    continuation.addAll(parseNode(repeat.separator(), input, position));
                }
            }
            frontier = List.copyOf(continuation);
            if (frontier.isEmpty()) {
                break;
            }
        }
        return List.copyOf(results);
    }

    /**
     * Enumerates the supported fixture fragments at one token position.
     *
     * @param fragment the fragment to parse
     * @param input significant token spellings
     * @param start input start ordinal
     * @return exclusive fragment ends
     */
    @NotNull
    private static List<Integer> parseFragment(@NotNull final Fragment fragment,
            @NotNull final List<String> input,
            final int start) {
        if (start >= input.size()) {
            return List.of();
        }
        if (fragment.name().equals("tt")) {
            final int end = tokenTreeEnd(input, start);
            return end < 0 ? List.of() : List.of(end);
        }
        if (fragment.name().equals("ident")) {
            return isIdentifier(input.get(start)) ? List.of(start + 1) : List.of();
        }
        throw new IllegalArgumentException("unsupported reference fragment " + fragment.name());
    }

    /**
     * Finds the exclusive end of one complete token tree in a balanced fixture input.
     *
     * @param input significant token spellings
     * @param start input start ordinal
     * @return the exclusive tree end, or {@code -1} for an unbalanced tree
     */
    private static int tokenTreeEnd(@NotNull final List<String> input, final int start) {
        final String token = input.get(start);
        if (!isOpener(token)) {
            return start + 1;
        }
        final List<String> closers = new ArrayList<>();
        for (int index = start; index < input.size(); index++) {
            final String current = input.get(index);
            if (isOpener(current)) {
                closers.add(closerOf(current));
            } else if (!closers.isEmpty() && current.equals(closers.getLast())) {
                closers.removeLast();
                if (closers.isEmpty()) {
                    return index + 1;
                }
            }
        }
        return -1;
    }

    /**
     * Reports whether one fixture spelling opens a delimiter group.
     *
     * @param token fixture token spelling
     * @return {@code true} when the spelling is an opener
     */
    private static boolean isOpener(@NotNull final String token) {
        return token.equals("(") || token.equals("[") || token.equals("{");
    }

    /**
     * Returns the fixture closer paired with an opener spelling.
     *
     * @param opener fixture opener spelling
     * @return the corresponding closer spelling
     */
    @NotNull
    private static String closerOf(@NotNull final String opener) {
        return switch (opener) {
            case "(" -> ")";
            case "[" -> "]";
            case "{" -> "}";
            default -> throw new IllegalArgumentException("not an opener: " + opener);
        };
    }

    /**
     * Reports whether the fixture spelling is an identifier leaf.
     *
     * @param token fixture token spelling
     * @return {@code true} when the spelling is an identifier
     */
    private static boolean isIdentifier(@NotNull final String token) {
        return token.equals("a") || token.equals("b");
    }

    /**
     * Supplies distinct binder names for one generated matcher tree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BinderNames {

        /**
         * Stores the next generated suffix.
         */
        private int next;

        /**
         * Returns one distinct binder name.
         *
         * @return a non-null unique name for this generator
         */
        @NotNull
        private String next() {
            return "v" + this.next++;
        }
    }
}
