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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered NFA matching, local ambiguity, fragment bounds, bindings, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternMacroTest {

    @Test
    @DisplayName("adjacent fragment alternatives report local ambiguity in creation order")
    void reportsFragmentAmbiguity() {
        final MatchResult ident = match("$($i:ident)* $j:ident", "a");
        final MatchResult trees = match("$($t:tt)* $l:tt", "a b");

        assertAll(
                () -> assertThat(ident).isEqualTo(new MatchResult.Ambiguous(
                        0, 0, List.of("$i:ident", "$j:ident"))),
                () -> assertThat(trees).isEqualTo(new MatchResult.Ambiguous(
                        0, 0, List.of("$t:tt", "$l:tt"))));
    }

    @Test
    @DisplayName("two repetition partitions that finish together report completion ambiguity")
    void reportsCompletionAmbiguity() {
        final TokenBuffer input = MiniRules.tokens("x");
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$(x)* $(x)*", ""));

        assertThat(macro.match(input, 0, input.size() - 1)).isEqualTo(
                new MatchResult.Ambiguous(0, input.size() - 1, List.of("end of macro input")));
    }

    @Test
    @DisplayName("rule selection stops at the first match and never skips an ambiguous rule")
    void selectsRulesInOrder() {
        final PatternMacro selected = MiniRules.macro(
                "m", MiniRules.rule("a", ""), MiniRules.rule("$x:tt", "$x"));
        final PatternMacro stopped = MiniRules.macro(
                "m", MiniRules.rule("$($i:ident)* $j:ident", ""), MiniRules.rule("$x:tt", "$x"));
        final TokenBuffer a = MiniRules.tokens("a");
        final TokenBuffer b = MiniRules.tokens("b");

        assertAll(
                () -> assertThat(((MatchResult.Matched) selected.match(a, 0, a.size() - 1)).rule()).isZero(),
                () -> assertThat(((MatchResult.Matched) selected.match(b, 0, b.size() - 1)).rule()).isEqualTo(1),
                () -> assertThat(stopped.match(a, 0, a.size() - 1))
                        .isInstanceOf(MatchResult.Ambiguous.class));
    }

    @Test
    @DisplayName("optional and separated repetitions honor cardinality and trailing separators")
    void matchesRepetitions() {
        final PatternMacro optional = MiniRules.macro("m", MiniRules.rule("$(a)?", ""));
        final PatternMacro separated = MiniRules.macro("m", MiniRules.rule("$($x:tt),*", ""));
        final TokenBuffer twice = MiniRules.tokens("a a");
        final TokenBuffer list = MiniRules.tokens("a,b,c");
        final TokenBuffer trailing = MiniRules.tokens("a,");
        final TokenBuffer empty = MiniRules.tokens("");
        final MatchResult.Matched listMatch = (MatchResult.Matched) separated.match(
                list, 0, list.size() - 1);
        final MatchResult.Matched emptyMatch = (MatchResult.Matched) separated.match(
                empty, 0, empty.size() - 1);

        assertAll(
                () -> assertThat(optional.match(twice, 0, twice.size() - 1))
                        .isInstanceOf(MatchResult.NoMatch.class),
                () -> assertThat(listMatch.bindings().count("x")).isEqualTo(3),
                () -> assertThat(listMatch.bindings().get("x", 0).text()).isEqualTo("a"),
                () -> assertThat(listMatch.bindings().get("x", 1).text()).isEqualTo("b"),
                () -> assertThat(listMatch.bindings().get("x", 2).text()).isEqualTo("c"),
                () -> assertThat(trailingFailure(separated, trailing).expected()).isEqualTo("$x:tt"),
                () -> assertThat(emptyMatch.bindings().count("x")).isZero());
    }

    @Test
    @DisplayName("duplicate expectations do not consume the distinct-description limit")
    void boundsOnlyDistinctFailureExpectations() {
        final PatternMacro macro = MiniRules.macro(
                "m", MiniRules.rule("$(a)? $(b)? $(c)? $(d)? $(e)? a", ""));
        final TokenBuffer input = MiniRules.tokens("z");

        assertThat(trailingFailure(macro, input).expected()).isEqualTo("`a`, `b`, `c`, `d`, `e`");
    }

    @Test
    @Timeout(60)
    @DisplayName("token-tree repetition over sibling groups uses linear cancellation work")
    void matchesSiblingGroupsWithLinearWork() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$($x:tt)*", ""));
        final TokenBuffer tokens = MiniRules.tokens("() ".repeat(8_000));
        final AtomicLong polls = new AtomicLong();
        final Cancellation counting = () -> {
            polls.incrementAndGet();
            return false;
        };

        final MatchResult result = macro.match(tokens, 0, tokens.size() - 1, counting);

        assertAll(
                () -> assertThat(result).isInstanceOf(MatchResult.Matched.class),
                () -> assertThat(polls.get()).as("cancellation polls while matching 8,000 sibling groups")
                        .isLessThan(16_100L));
    }

    @Test
    @DisplayName("delimiter matchers distinguish families and reject unbalanced invocation contents")
    void matchesDelimiterFamiliesAndBalance() {
        final PatternMacro parens = MiniRules.macro("m", MiniRules.rule("($x:tt)", "$x"));
        final PatternMacro any = MiniRules.macro("m", new MacroRule(
                List.of(MatcherNode.Delimited.of(null,
                        List.of(MatcherNode.Bind.of("x", Fragment.tokenTree())))),
                List.of(), MiniRules.tokens(""), null));
        final TokenBuffer brackets = MiniRules.tokens("[a]");
        final TokenBuffer braces = MiniRules.tokens("{a}");
        final TokenBuffer unbalanced = MiniRules.tokens("[");

        assertAll(
                () -> assertThat(parens.match(brackets, 0, brackets.size() - 1))
                        .isInstanceOf(MatchResult.NoMatch.class),
                () -> assertThat(any.match(brackets, 0, brackets.size() - 1))
                        .isInstanceOf(MatchResult.Matched.class),
                () -> assertThat(any.match(braces, 0, braces.size() - 1))
                        .isInstanceOf(MatchResult.Matched.class),
                () -> assertThat(((MatchResult.NoMatch) any.match(
                        unbalanced, 0, unbalanced.size() - 1)).failures().getFirst())
                        .isEqualTo(new MatchResult.RuleFailure(0, 0, "balanced delimiters")));
    }

    @Test
    @DisplayName("unbalanced matching reports the first delimiter in input order")
    void reportsFirstUnbalancedDelimiterInInputOrder() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", ""));
        final TokenBuffer tokens = MiniRules.tokens("( ]");

        assertThat(macro.match(tokens, 0, tokens.size() - 1)).isEqualTo(new MatchResult.NoMatch(List.of(
                new MatchResult.RuleFailure(0, 0, "balanced delimiters"))));
    }

    @Test
    @DisplayName("fragment ends inside a group fail while out-of-range returns throw")
    void enforcesFragmentReturnContract() {
        final PatternMacro inside = macroWithFragment(Fragment.of("inside", (window, cancellation) -> 2));
        final PatternMacro empty = macroWithFragment(new ResultFragment("empty", 0));
        final PatternMacro outside = macroWithFragment(new ResultFragment("outside", 4));
        final TokenBuffer group = MiniRules.tokens("[a]");

        assertAll(
                () -> assertThat(inside.match(group, 0, group.size() - 1))
                        .isInstanceOf(MatchResult.NoMatch.class),
                () -> assertThat(empty.match(group, 0, group.size() - 1))
                        .isInstanceOf(MatchResult.NoMatch.class),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> outside.match(group, 0, group.size() - 1))
                        .withMessage("fragment outside returned 4 outside [0, 3]"));
    }

    @Test
    @DisplayName("nested repetition bindings expose literal counts coordinates and slices")
    void exposesNestedBindings() {
        final PatternMacro macro = MiniRules.macro(
                "m", MiniRules.rule("$($a:tt $($b:tt),*);*", ""));
        final TokenBuffer input = MiniRules.tokens("x 1,2;y 3");
        final Bindings bindings = ((MatchResult.Matched) macro.match(
                input, 0, input.size() - 1)).bindings();

        assertAll(
                () -> assertThat(bindings.names()).containsExactly("a", "b"),
                () -> assertThat(bindings.depth("a")).isEqualTo(1),
                () -> assertThat(bindings.depth("b")).isEqualTo(2),
                () -> assertThat(bindings.count("a")).isEqualTo(2),
                () -> assertThat(bindings.count("b", 0)).isEqualTo(2),
                () -> assertThat(bindings.count("b", 1)).isEqualTo(1),
                () -> assertThat(bindings.count("b", 4)).isZero(),
                () -> assertThat(bindings.get("a", 0).text()).isEqualTo("x"),
                () -> assertThat(bindings.get("a", 1).text()).isEqualTo("y"),
                () -> assertThat(bindings.get("b", 0, 1).text()).isEqualTo("2"),
                () -> assertThat(bindings.get("b", 4, 0)).isNull(),
                () -> assertThat(bindings.depth("missing")).isEqualTo(-1),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> bindings.get("a")).withMessageContaining("coordinates"),
                () -> assertThat(bindings.toString()).isEqualTo("Bindings[2 names]"));
    }

    @Test
    @DisplayName("a depth-zero binding has no repetition count level")
    void rejectsCountForDepthZeroBinding() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", ""));
        final TokenBuffer input = MiniRules.tokens("a");
        final Bindings bindings = ((MatchResult.Matched) macro.match(
                input, 0, input.size() - 1)).bindings();

        assertThatIllegalArgumentException().isThrownBy(() -> bindings.count("x"))
                .withMessageContaining("fewer than 0");
    }

    @Test
    @DisplayName("cancelled matching stops before exact work or a fragment callback")
    void cancelsBeforeRuleWork() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final TokenBuffer input = MiniRules.tokens("a");
        final PatternMacro exact = MiniRules.macro("m", MiniRules.rule("a", ""));
        final PatternMacro fragment = MiniRules.macro("m", MiniRules.rule("$x:tt", "$x"));

        assertAll(
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(
                        () -> exact.match(input, 0, input.size() - 1, source.token())),
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(
                        () -> fragment.match(input, 0, input.size() - 1, source.token())));
    }

    @Test
    @DisplayName("an empty matcher matches an empty raw range")
    void matchesEmptyRange() {
        final TokenBuffer input = MiniRules.tokens("a");
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("", ""));

        assertThat(macro.match(input, 0, 0)).isInstanceOf(MatchResult.Matched.class);
    }

    @Test
    @DisplayName("the per-position state limit is inclusive and reports the first overflowing position")
    void boundsMatcherStates() {
        final MacroRule atLimit = MiniRules.rule(
                "$(a)? $(a)? $(a)? $(a)? $(a)? $(a)? $(a)? b", "");
        final MacroRule overLimit = MiniRules.rule(
                "$(a)? $(a)? $(a)? $(a)? $(a)? $(a)? $(a)? $(a)? b", "");
        final Diagnostics diagnostics = Diagnostics.create();
        final PatternMacro accepted = PatternMacro.builder("m")
                .rule(atLimit)
                .maxMatchStates(16)
                .build(diagnostics);
        final PatternMacro refused = PatternMacro.builder("m")
                .rule(overLimit)
                .maxMatchStates(16)
                .build(diagnostics);
        final TokenBuffer input = MiniRules.tokens("b");

        assertAll(
                () -> assertThat(accepted.match(input, 0, input.size() - 1))
                        .isInstanceOf(MatchResult.Matched.class),
                () -> assertThat(refused.match(input, 0, input.size() - 1))
                        .isEqualTo(new MatchResult.TooManyStates(0, 0, 16)));
    }

    /**
     * Matches one fixture matcher against complete input.
     *
     * @param matcher matcher text
     * @param input input text
     * @return total match result
     */
    @NotNull
    private static MatchResult match(@NotNull final String matcher, @NotNull final String input) {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule(matcher, ""));
        final TokenBuffer tokens = MiniRules.tokens(input);
        return macro.match(tokens, 0, tokens.size() - 1);
    }

    /**
     * Returns the only failure from a one-rule macro.
     *
     * @param macro macro to match
     * @param input complete input
     * @return the rule failure
     */
    @NotNull
    private static MatchResult.RuleFailure trailingFailure(@NotNull final PatternMacro macro,
            @NotNull final TokenBuffer input) {
        return ((MatchResult.NoMatch) macro.match(input, 0, input.size() - 1)).failures().getFirst();
    }

    /**
     * Builds a one-binding macro around a custom fragment.
     *
     * @param fragment fragment under test
     * @return validated macro
     */
    @NotNull
    private static PatternMacro macroWithFragment(@NotNull final Fragment fragment) {
        return MiniRules.macro("m", new MacroRule(
                List.of(MatcherNode.Bind.of("x", fragment)),
                List.of(), MiniRules.tokens(""), null));
    }

    /**
     * Returns one configured raw end index for fragment-contract tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ResultFragment implements Fragment {

        /**
         * Stores the diagnostic name.
         */
        @NotNull
        private final String name;

        /**
         * Stores the raw result.
         */
        private final int result;

        /**
         * Creates one fixed-result fragment.
         *
         * @param name the fragment name
         * @param result the raw returned index
         */
        private ResultFragment(@NotNull final String name, final int result) {
            this.name = name;
            this.result = result;
        }

        /**
         * Returns the configured name.
         *
         * @return the fragment name
         */
        @NotNull
        @Override
        public String name() {
            return this.name;
        }

        /**
         * Returns the configured raw result without inspecting input.
         *
         * @param tokens ignored token input
         * @param start ignored start
         * @param end ignored end
         * @param cancellation ignored cancellation
         * @return the configured result
         */
        @Override
        public int match(@NotNull final de.splatgames.aether.nodes.lex.TokenInput tokens,
                final int start,
                final int end,
                @NotNull final Cancellation cancellation) {
            return this.result;
        }
    }
}
