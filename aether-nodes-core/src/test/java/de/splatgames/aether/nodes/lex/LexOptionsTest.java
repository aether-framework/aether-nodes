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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable lexer option defaults, copies and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexOptionsTest {

    @Test
    @DisplayName("defaults return one shared complete immutable setting set")
    void hasSharedDefaults() {
        final LexOptions options = LexOptions.defaults();

        assertAll(
                () -> assertThat(LexOptions.defaults()).isSameAs(options),
                () -> assertThat(options.rangeStart()).isZero(),
                () -> assertThat(options.rangeEnd()).isEqualTo(-1),
                () -> assertThat(options.hasRange()).isFalse(),
                () -> assertThat(options.initialModes().depth()).isEqualTo(1),
                () -> assertThat(options.initialModes().top()).isInstanceOf(DefaultMode.class),
                () -> assertThat(options.states()).isNull(),
                () -> assertThat(options.recordsStates()).isFalse(),
                () -> assertThat(options.recordsLookahead()).isFalse(),
                () -> assertThat(options.maxTokens()).isEqualTo(67_108_864),
                () -> assertThat(options.maxModeDepth()).isEqualTo(256),
                () -> assertThat(options.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(options.contractPolicy()).isSameAs(GrammarBugPolicy.REPORT));
    }

    @Test
    @DisplayName("every copy operation returns a new value and leaves defaults unchanged")
    void copiesEverySetting() {
        final LexOptions defaults = LexOptions.defaults();
        final ModeStack modes = TestLexers.baseModes();
        final ModeTable table = ModeTable.create(modes);
        final Cancellation cancellation = () -> false;

        final LexOptions ranged = defaults.withRange(2, 9);
        final LexOptions initial = defaults.withInitialModes(modes);
        final LexOptions states = defaults.withStates(table);
        final LexOptions noStates = states.withoutStates();
        final LexOptions lookahead = defaults.withLookahead(true);
        final LexOptions tokens = defaults.withMaxTokens(17);
        final LexOptions depth = defaults.withMaxModeDepth(3);
        final LexOptions cancelled = defaults.withCancellation(cancellation);
        final LexOptions policy = defaults.withContractPolicy(GrammarBugPolicy.THROW);

        assertAll(
                () -> assertThat(ranged).isNotSameAs(defaults),
                () -> assertThat(ranged.rangeStart()).isEqualTo(2),
                () -> assertThat(ranged.rangeEnd()).isEqualTo(9),
                () -> assertThat(ranged.hasRange()).isTrue(),
                () -> assertThat(initial.initialModes()).isSameAs(modes),
                () -> assertThat(states.states()).isSameAs(table),
                () -> assertThat(states.recordsStates()).isTrue(),
                () -> assertThat(noStates.states()).isNull(),
                () -> assertThat(noStates).isNotSameAs(defaults),
                () -> assertThat(lookahead.recordsLookahead()).isTrue(),
                () -> assertThat(tokens.maxTokens()).isEqualTo(17),
                () -> assertThat(depth.maxModeDepth()).isEqualTo(3),
                () -> assertThat(cancelled.cancellation()).isSameAs(cancellation),
                () -> assertThat(policy.contractPolicy()).isSameAs(GrammarBugPolicy.THROW),
                () -> assertThat(defaults.hasRange()).isFalse(),
                () -> assertThat(defaults.recordsStates()).isFalse(),
                () -> assertThat(defaults.recordsLookahead()).isFalse());
    }

    @Test
    @DisplayName("copy operations allocate even when their values match")
    void alwaysAllocatesCopies() {
        final LexOptions defaults = LexOptions.defaults();

        assertAll(
                () -> assertThat(defaults.withRange(0, LexOptions.TO_END)).isNotSameAs(defaults),
                () -> assertThat(defaults.withInitialModes(defaults.initialModes())).isNotSameAs(defaults),
                () -> assertThat(defaults.withLookahead(false)).isNotSameAs(defaults),
                () -> assertThat(defaults.withMaxTokens(defaults.maxTokens())).isNotSameAs(defaults),
                () -> assertThat(defaults.withMaxModeDepth(defaults.maxModeDepth())).isNotSameAs(defaults),
                () -> assertThat(defaults.withCancellation(Cancellation.NONE)).isNotSameAs(defaults),
                () -> assertThat(defaults.withContractPolicy(GrammarBugPolicy.REPORT)).isNotSameAs(defaults));
    }

    @Test
    @DisplayName("range validation accepts the sentinel and rejects negative or reversed ranges")
    void validatesRanges() {
        final LexOptions defaults = LexOptions.defaults();

        assertAll(
                () -> assertThat(defaults.withRange(4, LexOptions.TO_END).rangeEnd())
                        .isEqualTo(LexOptions.TO_END),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withRange(-1, 2))
                        .withMessageContaining("[-1, 2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withRange(2, -2))
                        .withMessageContaining("[2, -2)"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withRange(3, 2))
                        .withMessageContaining("[3, 2)"));
    }

    @Test
    @DisplayName("numeric limits accept both boundaries and reject one outside each boundary")
    void validatesLimits() {
        final LexOptions defaults = LexOptions.defaults();

        assertAll(
                () -> assertThat(defaults.withMaxTokens(1).maxTokens()).isEqualTo(1),
                () -> assertThat(defaults.withMaxTokens(LexOptions.MAX_TOKENS_LIMIT).maxTokens())
                        .isEqualTo(2_147_483_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withMaxTokens(0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withMaxTokens(Integer.MAX_VALUE)),
                () -> assertThat(defaults.withMaxModeDepth(1).maxModeDepth()).isEqualTo(1),
                () -> assertThat(defaults.withMaxModeDepth(LexOptions.MAX_MODE_DEPTH_LIMIT).maxModeDepth())
                        .isEqualTo(65_536),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withMaxModeDepth(0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> defaults.withMaxModeDepth(65_537)));
    }

    @Test
    @DisplayName("reference copy methods reject null by parameter name")
    void rejectsNullReferences() {
        final LexOptions defaults = LexOptions.defaults();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withInitialModes(null)).withMessage("modes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withStates(null)).withMessage("table"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withCancellation(null)).withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> defaults.withContractPolicy(null)).withMessage("policy"));
    }

    @Test
    @DisplayName("string form describes a custom cancellation source deterministically")
    void describesCustomCancellationDeterministically() {
        final Cancellation cancellation = () -> false;

        assertThat(LexOptions.defaults().withCancellation(cancellation).toString())
                .contains("cancellation=Cancellation.configured")
                .doesNotContain(cancellation.getClass().getName());
    }

    @Test
    @DisplayName("string form names every setting and remains bounded")
    void describesEverySetting() {
        final LexOptions options = LexOptions.defaults().withRange(1, 4).withLookahead(true)
                .withMaxTokens(7).withMaxModeDepth(2).withContractPolicy(GrammarBugPolicy.THROW);

        assertThat(options.toString())
                .startsWith("LexOptions[range=1..4, modes=")
                .contains("states=none", "lookahead=true", "maxTokens=7", "maxModeDepth=2",
                        "cancellation=Cancellation.NONE", "contractPolicy=THROW")
                .hasSizeLessThanOrEqualTo(1_024);
    }
}
