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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser option defaults, immutable copies, limits and summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParseOptionsTest {

    /**
     * No-op observer identity used by copy tests.
     */
    private static final ParseTracer TRACER = new ParseTracer() {
    };

    @Test
    @DisplayName("defaults expose every documented literal setting")
    void exposesDefaults() {
        final ParseOptions options = ParseOptions.defaults();

        assertAll(
                () -> assertThat(options.treeMode()).isSameAs(TreeMode.NONE),
                () -> assertThat(options.fuel()).isEqualTo(1_000_000),
                () -> assertThat(options.maxEvents()).isEqualTo(2_147_483_000),
                () -> assertThat(options.maxNesting()).isEqualTo(512),
                () -> assertThat(options.repeatedErrorThreshold()).isEqualTo(50),
                () -> assertThat(options.relexing()).isFalse(),
                () -> assertThat(options.grammarBugPolicy()).isSameAs(GrammarBugPolicy.REPORT),
                () -> assertThat(options.tracer()).isNull(),
                () -> assertThat(options.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(options.emitsLexDiagnostics()).isTrue(),
                () -> assertThat(options.partialInput()).isFalse(),
                () -> assertThat(options.debug()).isFalse(),
                () -> assertThat(options.toString()).isEqualTo("ParseOptions[mode=NONE]"));
    }

    @Test
    @DisplayName("tree and testing factories change only their documented settings")
    void createsPresets() {
        final ParseOptions tree = ParseOptions.tree();
        final ParseOptions tests = ParseOptions.forTests();

        assertAll(
                () -> assertThat(tree.treeMode()).isSameAs(TreeMode.EVENTS),
                () -> assertThat(tree.fuel()).isEqualTo(ParseOptions.DEFAULT_FUEL),
                () -> assertThat(tree.maxNesting()).isEqualTo(ParseOptions.DEFAULT_MAX_NESTING),
                () -> assertThat(tree.repeatedErrorThreshold())
                        .isEqualTo(ParseOptions.DEFAULT_REPEATED_ERROR_THRESHOLD),
                () -> assertThat(tree.relexing()).isFalse(),
                () -> assertThat(tests.treeMode()).isSameAs(TreeMode.NONE),
                () -> assertThat(tests.fuel()).isEqualTo(ParseOptions.TEST_FUEL),
                () -> assertThat(tests.grammarBugPolicy()).isSameAs(GrammarBugPolicy.THROW),
                () -> assertThat(tests.debug()).isTrue(),
                () -> assertThat(tests.toString())
                        .isEqualTo("ParseOptions[mode=NONE, fuel=10000, policy=THROW, debug]"));
    }

    @Test
    @DisplayName("every copy method returns a distinct instance and leaves defaults unchanged")
    void copiesEverySetting() {
        final ParseOptions defaults = ParseOptions.defaults();
        final Cancellation cancellation = () -> false;
        final ParseOptions changed = defaults.withTreeMode(TreeMode.EVENTS)
                .withFuel(32)
                .withMaxEvents(2_048)
                .withMaxNesting(7)
                .withRepeatedErrorThreshold(3)
                .withRelexing(true)
                .withGrammarBugPolicy(GrammarBugPolicy.THROW)
                .withTracer(TRACER)
                .withCancellation(cancellation)
                .withLexDiagnostics(false)
                .withPartialInput(true)
                .withDebug(true);

        assertAll(
                () -> assertThat(changed).isNotSameAs(defaults),
                () -> assertThat(changed.treeMode()).isSameAs(TreeMode.EVENTS),
                () -> assertThat(changed.fuel()).isEqualTo(32),
                () -> assertThat(changed.maxEvents()).isEqualTo(2_048),
                () -> assertThat(changed.maxNesting()).isEqualTo(7),
                () -> assertThat(changed.repeatedErrorThreshold()).isEqualTo(3),
                () -> assertThat(changed.relexing()).isTrue(),
                () -> assertThat(changed.grammarBugPolicy()).isSameAs(GrammarBugPolicy.THROW),
                () -> assertThat(changed.tracer()).isSameAs(TRACER),
                () -> assertThat(changed.cancellation()).isSameAs(cancellation),
                () -> assertThat(changed.emitsLexDiagnostics()).isFalse(),
                () -> assertThat(changed.partialInput()).isTrue(),
                () -> assertThat(changed.debug()).isTrue(),
                () -> assertThat(defaults.treeMode()).isSameAs(TreeMode.NONE),
                () -> assertThat(changed.toString()).isEqualTo(
                        "ParseOptions[mode=EVENTS, fuel=32, maxEvents=2048, maxNesting=7, "
                                + "repeatedErrorThreshold=3, relexing, policy=THROW, tracer, cancellation, "
                                + "noLexDiagnostics, partialInput, debug]"));
    }

    @Test
    @DisplayName("withTracer accepts null to clear an installed tracer")
    void clearsTracer() {
        final ParseOptions installed = ParseOptions.defaults().withTracer(TRACER);
        final ParseOptions cleared = installed.withTracer(null);

        assertThat(cleared.tracer()).isNull();
        assertThat(installed.tracer()).isSameAs(TRACER);
    }

    @Test
    @DisplayName("fuel and event limits reject values immediately outside their supported ranges")
    void validatesLimits() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL - 1))
                        .withMessageContaining("16"),
                () -> assertThat(ParseOptions.defaults().withFuel(ParseOptions.MIN_FUEL).fuel())
                        .isEqualTo(ParseOptions.MIN_FUEL),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults().withMaxEvents(ParseOptions.MIN_MAX_EVENTS - 1))
                        .withMessageContaining("1024"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults().withMaxEvents(ParseOptions.DEFAULT_MAX_EVENTS + 1))
                        .withMessageContaining("2147483000"),
                () -> assertThat(ParseOptions.defaults()
                        .withMaxNesting(ParseOptions.MIN_MAX_NESTING).maxNesting())
                        .isEqualTo(ParseOptions.MIN_MAX_NESTING),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults()
                                .withMaxNesting(ParseOptions.MIN_MAX_NESTING - 1))
                        .withMessageContaining("[1, 1000000]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults()
                                .withMaxNesting(ParseOptions.MAX_MAX_NESTING + 1))
                        .withMessageContaining("1000001"),
                () -> assertThat(ParseOptions.defaults()
                        .withRepeatedErrorThreshold(ParseOptions.MAX_REPEATED_ERROR_THRESHOLD)
                        .repeatedErrorThreshold()).isEqualTo(ParseOptions.MAX_REPEATED_ERROR_THRESHOLD),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults().withRepeatedErrorThreshold(1))
                        .withMessageContaining("[2, 10000]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ParseOptions.defaults().withRepeatedErrorThreshold(10_001))
                        .withMessageContaining("10001"));
    }

    @Test
    @DisplayName("non-null option references reject null with their parameter names")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ParseOptions.defaults().withTreeMode(null))
                        .withMessage("mode"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ParseOptions.defaults().withGrammarBugPolicy(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ParseOptions.defaults().withCancellation(null))
                        .withMessage("cancellation"));
    }
}
