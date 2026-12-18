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

package de.splatgames.aether.nodes.driver.cli;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies option-set membership, ordering, spelling validation, and width selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OptionSetTest {

    @Test
    @DisplayName("keys use long-name order while declarations retain identity membership")
    void sortsKeysAndUsesIdentityMembership() {
        final OptionKey<String> zed = OptionKey.value("--zed", ValueParser.string()).build();
        final OptionKey<String> alpha = OptionKey.value("--alpha", ValueParser.string()).build();
        final OptionSet set = OptionSet.builder().add(zed).add(alpha).build();
        final OptionKey<String> foreign = OptionKey.value("--zed", ValueParser.string()).build();

        assertAll(
                () -> assertThat(set.keys()).containsExactly(alpha, zed),
                () -> assertThat(set.contains(zed)).isTrue(),
                () -> assertThat(set.contains(foreign)).isFalse(),
                () -> assertThat(set.toString()).isEqualTo("OptionSet[2 options]"),
                () -> assertThat(set.defaults().optionSet()).isSameAs(set),
                () -> assertThat(set.defaults().occurrences()).isEmpty(),
                () -> assertThat(set.defaults().operands()).isEmpty());
    }

    @Test
    @DisplayName("standard returns the declared standard option set")
    void returnsStandardSet() {
        assertThat(OptionSet.standard()).isSameAs(StandardOptions.ALL);
    }

    @Test
    @DisplayName("help width accepts only bounded ASCII decimal columns")
    void selectsHelpWidth() {
        assertAll(
                () -> assertThat(OptionSet.helpWidth(Map.of())).isEqualTo(80),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "39"))).isEqualTo(80),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "40"))).isEqualTo(40),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "400"))).isEqualTo(400),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "401"))).isEqualTo(80),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "abc"))).isEqualTo(80),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "-50"))).isEqualTo(80),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "0100"))).isEqualTo(100),
                () -> assertThat(OptionSet.helpWidth(Map.of("COLUMNS", "1234567890"))).isEqualTo(80));
    }

    @Test
    @DisplayName("builders reject duplicate identities and cross-key spellings")
    void rejectsDuplicateKeysAndSpellings() {
        final OptionKey<String> output = OptionKey.value("--output", ValueParser.string()).alias("-o").build();
        final OptionKey<String> alias = OptionKey.value("--other", ValueParser.string()).alias("-o").build();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().add(output).add(output)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().add(output).add(alias))
                        .withMessageContaining("-o"));
    }

    @Test
    @DisplayName("generated negations cannot collide with declared spellings")
    void rejectsNegationCollisions() {
        final OptionKey<Boolean> flag = OptionKey.flag("--feature").build();
        final OptionKey<String> negation = OptionKey.value("--no-feature", ValueParser.string()).build();
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OptionSet.builder().add(flag).add(negation))
                .withMessageContaining("--no-feature");
    }

    @Test
    @DisplayName("adjacent short letters cannot collide with aliases or each other")
    void rejectsAdjacentCollisions() {
        final OptionKey<String> warn = OptionKey.value("--warn", ValueParser.string())
                .adjacentShort('W').build();
        final OptionKey<String> allow = OptionKey.value("--allow", ValueParser.string())
                .adjacentShort('W').build();
        final OptionKey<String> alias = OptionKey.value("--other", ValueParser.string()).alias("-W").build();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().add(warn).add(allow)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().add(warn).add(alias)));
    }

    @Test
    @DisplayName("conflicts require distinct member keys")
    void validatesConflicts() {
        final OptionKey<Boolean> first = OptionKey.flag("--first").build();
        final OptionKey<Boolean> second = OptionKey.flag("--second").build();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().conflicts(first, first)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> OptionSet.builder().add(first).conflicts(first, second).build())
                        .withMessageContaining("must belong"));
    }

    @Test
    @DisplayName("addAll copies keys and conflicts")
    void copiesSets() {
        final OptionKey<Boolean> first = OptionKey.flag("--first").build();
        final OptionKey<Boolean> second = OptionKey.flag("--second").build();
        final OptionSet source = OptionSet.builder()
                .add(first).add(second).conflicts(first, second).build();
        final OptionSet copied = OptionSet.builder().addAll(source).build();

        final ParseOutcome result = copied.parse(ExpandedArguments.of(List.of("--first", "--second")));
        assertThat(result).isInstanceOf(ParseOutcome.Invalid.class);
    }

    @Test
    @DisplayName("equivalent conflict declarations produce one diagnostic")
    void deduplicatesEquivalentConflicts() {
        final OptionSet extended = OptionSet.builder()
                .addAll(StandardOptions.ALL)
                .conflicts(StandardOptions.PRINT_PLAN, StandardOptions.WATCH)
                .build();

        final ParseOutcome.Invalid result = (ParseOutcome.Invalid) extended.parse(
                ExpandedArguments.of(List.of("--watch", "--print-plan")));
        assertAll(
                () -> assertThat(result.diagnostics().all()).hasSize(1),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("options `--watch` and `--print-plan` cannot be combined"));
    }

    @Test
    @DisplayName("build is terminal")
    void enforcesSingleUseBuilder() {
        final OptionSet.Builder builder = OptionSet.builder();
        final OptionSet built = builder.build();
        assertThat(built.keys()).isEmpty();
        assertAll(
                () -> assertThatThrownBy(builder::build).isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> builder.add(StandardOptions.HELP))
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("reference arguments reject null")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> OptionSet.builder().add(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionSet.builder().addAll(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> OptionSet.builder().conflicts(null, StandardOptions.HELP)),
                () -> assertThatNullPointerException().isThrownBy(() -> StandardOptions.ALL.contains(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> OptionSet.helpWidth(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> StandardOptions.ALL.parse(null)));
    }
}
