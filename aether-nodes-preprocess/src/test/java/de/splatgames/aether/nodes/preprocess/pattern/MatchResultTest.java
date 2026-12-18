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

import de.splatgames.aether.nodes.lex.TokenBuffer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies match-result validation and defensive collection copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatchResultTest {

    @Test
    @DisplayName("matched results require a non-negative rule and bindings")
    void validatesMatched() {
        final TokenBuffer input = MiniRules.tokens("a");
        final MatchResult.Matched matched = (MatchResult.Matched) MiniRules.macro(
                "m", MiniRules.rule("$x:tt", "$x")).match(input, 0, input.size() - 1);

        assertAll(
                () -> assertThat(new MatchResult.Matched(2, matched.bindings()).rule()).isEqualTo(2),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.Matched(-1, matched.bindings())),
                () -> assertThatNullPointerException().isThrownBy(() -> new MatchResult.Matched(0, null)));
    }

    @Test
    @DisplayName("failure and ambiguity collections are non-empty immutable snapshots")
    void snapshotsCollections() {
        final List<MatchResult.RuleFailure> failures = new ArrayList<>();
        failures.add(new MatchResult.RuleFailure(0, 3, "IDENT"));
        final MatchResult.NoMatch noMatch = new MatchResult.NoMatch(failures);
        final List<String> options = new ArrayList<>(List.of("$x:tt"));
        final MatchResult.Ambiguous ambiguous = new MatchResult.Ambiguous(1, 2, options);
        failures.clear();
        options.clear();

        assertAll(
                () -> assertThat(noMatch.failures()).containsExactly(
                        new MatchResult.RuleFailure(0, 3, "IDENT")),
                () -> assertThat(ambiguous.options()).containsExactly("$x:tt"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MatchResult.NoMatch(List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.Ambiguous(0, 0, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> new MatchResult.NoMatch(null)));
    }

    @Test
    @DisplayName("result rendering stays shallow and bounds expectation text")
    void rendersBoundedSummaries() {
        final TokenBuffer input = MiniRules.tokens("a");
        final MatchResult.Matched matched = (MatchResult.Matched) MiniRules.macro(
                "m", MiniRules.rule("$x:tt", "$x")).match(input, 0, input.size() - 1);
        final MatchResult.RuleFailure failure = new MatchResult.RuleFailure(
                0, 3, "x".repeat(70));

        assertAll(
                () -> assertThat(matched.toString()).isEqualTo("Matched[rule=0, 1 bindings]"),
                () -> assertThat(new MatchResult.NoMatch(List.of(failure)).toString())
                        .isEqualTo("NoMatch[1 failures]"),
                () -> assertThat(new MatchResult.Ambiguous(1, 2, List.of("a", "b")).toString())
                        .isEqualTo("Ambiguous[rule=1, position=2, 2 options]"),
                () -> assertThat(new MatchResult.TooManyStates(1, 2, 16).toString())
                        .isEqualTo("TooManyStates[rule=1, position=2, limit=16]"),
                () -> assertThat(failure.toString()).isEqualTo(
                        "RuleFailure[rule=0, position=3, "
                                + "expected=xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx…]"));
    }

    @Test
    @DisplayName("indices limits and expectation text reject invalid values")
    void validatesScalarComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.Ambiguous(-1, 0, List.of("x"))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.Ambiguous(0, -1, List.of("x"))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.TooManyStates(0, 0, 15)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new MatchResult.RuleFailure(0, 0, "")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new MatchResult.RuleFailure(0, 0, null)));
    }
}
