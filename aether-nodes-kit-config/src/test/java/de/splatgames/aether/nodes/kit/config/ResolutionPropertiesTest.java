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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises deterministic resolution invariants over fixed seeded random cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolutionPropertiesTest {

    /**
     * Shared property path.
     */
    @NotNull
    private static final ConfigPath X = ConfigPath.of("x");

    /**
     * Number of generated cases per property.
     */
    private static final int CASES = 200;

    @Test
    @DisplayName("unify is permutation-invariant when definition order keys are distinct")
    void unifyIgnoresInsertionPermutationForDistinctOrderKeys() {
        final SplittableRandom random = new SplittableRandom(0x554E494659L);
        for (int testCase = 0; testCase < CASES; testCase++) {
            final int size = 2 + random.nextInt(5);
            final List<Definition> definitions = new ArrayList<>();
            for (int index = 0; index < size; index++) {
                definitions.add(Definition.builder(X, IntegerValue.of(index))
                        .layer(Layer.of("layer-" + index, index))
                        .priority(Priority.NORMAL)
                        .site(Span.of(0, index * 2, index * 2 + 1))
                        .build());
            }
            final List<Definition> permuted = shuffled(definitions, random.split());
            final ConfigResolution first = resolve(definitions, MergeStrategy.unify());
            final ConfigResolution second = resolve(permuted, MergeStrategy.unify());

            assertThat(second.config().value(X)).as("value in case %s", testCase)
                    .isEqualTo(first.config().value(X));
            assertThat(contributorKeys(second.config().find(X))).as("contributors in case %s", testCase)
                    .containsExactlyElementsOf(contributorKeys(first.config().find(X)));
            assertThat(first.diagnostics().codeIds()).as("diagnostic codes in case %s", testCase)
                    .containsExactly("AN1020");
            assertThat(second.diagnostics().codeIds()).as("diagnostic codes in case %s", testCase)
                    .containsExactlyElementsOf(first.diagnostics().codeIds());
            assertThat(second.diagnostics().get(0).message().toPlainString())
                    .as("diagnostic message in case %s", testCase)
                    .isEqualTo(first.diagnostics().get(0).message().toPlainString());
            assertThat(second.diagnostics().get(0).labels()).as("diagnostic label spans in case %s", testCase)
                    .extracting(label -> label.span())
                    .containsExactlyElementsOf(first.diagnostics().get(0).labels().stream()
                            .map(label -> label.span())
                            .toList());
        }
    }

    @Test
    @DisplayName("unify keeps value sameness and diagnostic codes when every rank ties")
    void unifyEqualRanksKeepsSemanticResult() {
        final SplittableRandom random = new SplittableRandom(0x455155414CL);
        for (int testCase = 0; testCase < CASES; testCase++) {
            final int size = 2 + random.nextInt(5);
            final List<Definition> definitions = new ArrayList<>();
            for (int index = 0; index < size; index++) {
                definitions.add(Definition.builder(X, IntegerValue.of(random.nextInt(3)))
                        .layer(Layer.of("same-rank-" + index, 0))
                        .build());
            }
            final ConfigResolution first = resolve(definitions, MergeStrategy.unify());
            final ConfigResolution second = resolve(shuffled(definitions, random.split()), MergeStrategy.unify());

            assertThat(second.config().value(X).sameAs(first.config().value(X)))
                    .as("semantic value in case %s", testCase).isTrue();
            assertThat(second.diagnostics().codeIds()).as("codes in case %s", testCase)
                    .containsExactlyElementsOf(first.diagnostics().codeIds());
        }
    }

    @Test
    @DisplayName("lastWins always chooses the greatest surviving order key without append")
    void lastWinsSelectsGreatestOrderKey() {
        final SplittableRandom random = new SplittableRandom(0x4C415354L);
        for (int testCase = 0; testCase < CASES; testCase++) {
            final LayeredConfig.Builder builder = LayeredConfig.builder();
            final int size = 1 + random.nextInt(10);
            for (int index = 0; index < size; index++) {
                builder.define(randomDefinition(random, index));
            }
            final LayeredConfig layered = builder.build();
            final Definition expected = Collections.max(layered.definitions(), Definition::compareOrder);
            final ResolvedEntry actual = layered.resolve().configOrThrow().find(X);

            assertThat(actual.provenance().winner()).as("winner in case %s", testCase).isSameAs(expected);
        }
    }

    @Test
    @DisplayName("clear removes exactly candidates whose order key is not greater")
    void clearFiltersByOrderKey() {
        final SplittableRandom random = new SplittableRandom(0x434C454152L);
        for (int testCase = 0; testCase < CASES; testCase++) {
            final LayeredConfig.Builder builder = LayeredConfig.builder();
            final int size = 1 + random.nextInt(8);
            for (int index = 0; index < size; index++) {
                builder.define(randomDefinition(random, index));
            }
            builder.define(Definition.builder(X, de.splatgames.aether.nodes.kit.config.value.NullValue.INSTANCE)
                    .operation(Operation.CLEAR)
                    .layer(Layer.of("clear", random.nextInt(-2, 3)))
                    .priority(Priority.of(random.nextInt(-2, 3)))
                    .build());
            final LayeredConfig layered = builder.build();
            final Definition clear = layered.definitions().getLast();
            final List<Definition> survivors = layered.definitions().stream()
                    .filter(definition -> definition.operation() == Operation.SET)
                    .filter(definition -> definition.compareOrder(clear) > 0)
                    .sorted(Definition::compareOrder)
                    .toList();
            final ResolvedEntry entry = layered.resolve().config().find(X);

            if (survivors.isEmpty()) {
                assertThat(entry).as("absent entry in case %s", testCase).isNull();
                assertThat(layered.resolve().config().clearedBy(X)).as("clear in case %s", testCase).isSameAs(clear);
            } else {
                assertThat(entry.provenance().winner()).as("surviving winner in case %s", testCase)
                        .isSameAs(survivors.getLast());
                assertThat(entry.provenance().contributors()).containsExactly(survivors.getLast());
                assertThat(entry.provenance().overridden())
                        .containsExactlyElementsOf(survivors.reversed().subList(1, survivors.size()));
            }
        }
    }

    @Test
    @DisplayName("repeated resolution and accumulation remain deterministic")
    void repeatedResolutionAndAccumulationAreDeterministic() {
        final SplittableRandom random = new SplittableRandom(0x44455445524DL);
        for (int testCase = 0; testCase < CASES; testCase++) {
            final LayeredConfig.Builder builder = LayeredConfig.builder();
            final int before = random.nextInt(5);
            for (int index = 0; index < before; index++) {
                builder.set(Layer.DEFAULT, X, IntegerValue.of(index), null);
            }
            builder.clear(Layer.DEFAULT, X, null);
            final int expected = random.nextInt(8);
            for (int index = 0; index < expected; index++) {
                builder.set(Layer.DEFAULT, X, IntegerValue.of(index), null);
            }
            final LayeredConfig layered = builder.build();
            final ConfigResolution baseline = resolve(layered.definitions(), MergeStrategy.accumulate());
            for (int repeat = 0; repeat < 100; repeat++) {
                final ConfigResolution repeated = layered.resolve(ResolveOptions.builder()
                        .mergePolicy(MergePolicy.of(MergeStrategy.accumulate()))
                        .build());
                assertThat(repeated.config()).as("config case %s repeat %s", testCase, repeat)
                        .isEqualTo(baseline.config());
                assertThat(repeated.diagnostics().all()).as("diagnostics case %s repeat %s", testCase, repeat)
                        .containsExactlyElementsOf(baseline.diagnostics().all());
            }
            final ConfigValue value = baseline.config().value(X);
            final int count = value == null ? 0 : ((ListValue) value).elements().size();
            assertThat(count).as("accumulated count in case %s", testCase).isEqualTo(expected);
        }
    }

    /**
     * Builds one randomized set definition.
     *
     * @param random deterministic random source
     * @param value integer payload
     * @return a new unsequenced definition
     */
    @NotNull
    private static Definition randomDefinition(@NotNull final SplittableRandom random, final int value) {
        return Definition.builder(X, IntegerValue.of(value))
                .layer(Layer.of("layer-" + value, random.nextInt(-2, 3)))
                .priority(Priority.of(random.nextInt(-2, 3)))
                .build();
    }

    /**
     * Resolves supplied definitions using one strategy.
     *
     * @param definitions definitions in insertion order
     * @param strategy default strategy
     * @return immutable resolution result
     */
    @NotNull
    private static ConfigResolution resolve(@NotNull final List<Definition> definitions,
            @NotNull final MergeStrategy strategy
    ) {
        final LayeredConfig layered = LayeredConfig.builder().defineAll(definitions).build();
        return layered.resolve(ResolveOptions.builder().mergePolicy(MergePolicy.of(strategy)).build());
    }

    /**
     * Copies and shuffles definitions with Fisher-Yates.
     *
     * @param definitions source order
     * @param random deterministic random source
     * @return a shuffled copy
     */
    @NotNull
    private static List<Definition> shuffled(@NotNull final List<Definition> definitions,
            @NotNull final SplittableRandom random
    ) {
        final List<Definition> copy = new ArrayList<>(definitions);
        for (int index = copy.size() - 1; index > 0; index--) {
            final int other = random.nextInt(index + 1);
            final Definition held = copy.get(index);
            copy.set(index, copy.get(other));
            copy.set(other, held);
        }
        return copy;
    }

    /**
     * Describes contributors without insertion sequence.
     *
     * @param entry resolved entry
     * @return sorted semantic contributor keys
     */
    @NotNull
    private static List<String> contributorKeys(@NotNull final ResolvedEntry entry) {
        return entry.provenance().contributors().stream()
                .map(definition -> definition.layer().rank() + ":" + definition.priority() + ":" + definition.value())
                .sorted()
                .toList();
    }
}
