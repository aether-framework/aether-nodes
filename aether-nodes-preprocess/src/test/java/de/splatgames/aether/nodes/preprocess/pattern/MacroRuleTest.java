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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies macro-rule snapshots, vocabulary checks, output ranges, and iterative validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MacroRuleTest {

    @Test
    @DisplayName("construction snapshots node lists and renders top-level counts")
    void snapshotsLists() {
        final TokenBuffer definition = MiniRules.tokens("a");
        final List<MatcherNode> matcher = new ArrayList<>();
        final List<TranscriberNode> transcriber = new ArrayList<>();
        matcher.add(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), "a"));
        transcriber.add(new TranscriberNode.Copy(0, 1));
        final MacroRule rule = new MacroRule(matcher, transcriber, definition, null);
        matcher.clear();
        transcriber.clear();

        assertAll(
                () -> assertThat(rule.matcher()).hasSize(1),
                () -> assertThat(rule.transcriber()).hasSize(1),
                () -> assertThat(rule.toString()).isEqualTo("MacroRule[1 matcher nodes, 1 transcriber nodes]"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new MacroRule(null, List.of(), definition, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new MacroRule(List.of(), null, definition, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new MacroRule(List.of(), List.of(), null, null)));
    }

    @Test
    @DisplayName("matcher literals must be significant non-delimiters from the definition vocabulary")
    void validatesMatcherKindsAndPairs() {
        final TokenBuffer definition = MiniRules.tokens("a");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MacroRule(
                        List.of(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.WHITESPACE))),
                        List.of(), definition, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MacroRule(
                        List.of(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.EOF))),
                        List.of(), definition, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MacroRule(
                        List.of(MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.L_PAREN))),
                        List.of(), definition, null))
                        .withMessageContaining("delimiters are matched with Delimited"));
    }

    @Test
    @DisplayName("definition copies exclude EOF and output delimiters name significant tokens")
    void validatesTranscriberRanges() {
        final TokenBuffer definition = MiniRules.tokens("( a )");
        final int eof = definition.size() - 1;

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MacroRule(
                        List.of(), List.of(new TranscriberNode.Copy(0, eof + 1)), definition, null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new MacroRule(
                        List.of(), List.of(new TranscriberNode.DelimitedOut(1, 4, List.of())), definition, null)),
                () -> assertThat(new MacroRule(
                        List.of(), List.of(new TranscriberNode.DelimitedOut(0, 4, List.of())), definition, null)
                        .transcriber()).hasSize(1));
    }

    @Test
    @DisplayName("one hundred thousand nested matcher and output nodes validate on a small stack")
    void validatesDeepRulesOnSmallStack() throws InterruptedException {
        MatcherNode matcher = MatcherNode.Exact.of(MiniRules.kind(MiniRules.Kind.IDENT), "a");
        TranscriberNode output = new TranscriberNode.Var("x", null);
        for (int index = 0; index < 100_000; index++) {
            matcher = MatcherNode.Delimited.of(MiniRules.PARENS, List.of(matcher));
            output = new TranscriberNode.RepeatOut(List.of(output), null, null);
        }
        final MatcherNode matcherRoot = matcher;
        final TranscriberNode outputRoot = output;
        final TokenBuffer definition = MiniRules.tokens("a");
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                new MacroRule(List.of(matcherRoot), List.of(outputRoot), definition, null);
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "macro-rule-small-stack", 256 * 1_024L);

        thread.start();
        thread.join(60_000);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep rule worker terminated").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }
}
