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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigLimits;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.Operation;
import de.splatgames.aether.nodes.kit.config.Priority;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredComputation;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies all built-in merge strategies through complete resolution calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MergeStrategiesTest {

    /**
     * Shared layer.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    /**
     * Shared leaf path.
     */
    @NotNull
    private static final ConfigPath X = ConfigPath.of("x");

    /**
     * Verifies ordered set-and-append folding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("lastWins")
    final class LastWins {

        @Test
        @DisplayName("append without a set starts a list and list values contribute element-wise")
        void appendsElementWise() {
            final ConfigResolution resolution = LayeredConfig.builder()
                    .append(USER, X, StringValue.of("a"), null)
                    .append(USER, X, ListValue.of(StringValue.of("b"), StringValue.of("c")), null)
                    .build()
                    .resolve();
            final ResolvedEntry entry = resolution.configOrThrow().find(X);

            assertAll(
                    () -> assertThat(listValues(entry.value())).containsExactly(
                            StringValue.of("a"), StringValue.of("b"), StringValue.of("c")),
                    () -> assertThat(entry.provenance().kind()).isEqualTo(ConfigProvenance.Kind.ACCUMULATED),
                    () -> assertThat(entry.provenance().contributors()).hasSize(2));
        }

        @Test
        @DisplayName("an over-deep append contribution remains one unknown list element")
        void retainsUnknownAppendContributionAsListElement() {
            final ListValue overDeep = ListValue.of(ListValue.of(ListValue.of(IntegerValue.of(2))));
            final ConfigLimits limits = ConfigLimits.defaults().withMaxValueNesting(2);
            final ConfigResolution resolution = resolve(LayeredConfig.builder()
                    .set(USER, X, ListValue.of(IntegerValue.of(1)), null)
                    .append(USER, X, overDeep, null)
                    .build(), MergeStrategy.lastWins(), limits);

            assertAll(
                    () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1026"),
                    () -> assertThat(resolution.config().find(X).provenance().kind())
                            .isEqualTo(ConfigProvenance.Kind.ACCUMULATED),
                    () -> assertThat(listValues(resolution.config().value(X)).get(0)).isEqualTo(IntegerValue.of(1)),
                    () -> assertThat(listValues(resolution.config().value(X)).get(1)).isInstanceOf(UnknownValue.class));
        }

        @Test
        @DisplayName("a whole initial list remains intact when a later append reaches the element limit")
        void retainsWholeInitialListAfterLaterLimitDiagnostic() {
            final ConfigLimits limits = ConfigLimits.defaults().withMaxListElements(3);
            final ConfigResolution resolution = resolve(LayeredConfig.builder()
                    .set(USER, X, ListValue.of(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3), IntegerValue.of(4)), null)
                    .append(USER, X, IntegerValue.of(5), null)
                    .build(), MergeStrategy.lastWins(), limits);

            assertAll(
                    () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1027"),
                    () -> assertThat(listValues(resolution.config().value(X))).containsExactly(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3), IntegerValue.of(4)));
        }

        @Test
        @DisplayName("append forces a deferred base before checking or extending it")
        void forcesDeferredBaseForAppend() {
            final int[] listComputations = {0};
            final DeferredValue list = DeferredValue.of(context -> {
                listComputations[0]++;
                return ListValue.of(IntegerValue.of(1));
            });
            final ConfigResolution extended = LayeredConfig.builder()
                    .set(USER, X, list, null)
                    .append(USER, X, IntegerValue.of(2), null)
                    .build()
                    .resolve();
            final int[] scalarComputations = {0};
            final DeferredValue scalar = DeferredValue.of(context -> {
                scalarComputations[0]++;
                return StringValue.of("base");
            });
            final ConfigResolution rejected = LayeredConfig.builder()
                    .set(USER, X, scalar, null)
                    .append(USER, X, StringValue.of("later"), null)
                    .build()
                    .resolve();

            assertAll(
                    () -> assertThat(extended.diagnostics()).isEmpty(),
                    () -> assertThat(listValues(extended.config().value(X))).containsExactly(
                            IntegerValue.of(1), IntegerValue.of(2)),
                    () -> assertThat(extended.config().find(X).provenance().kind())
                            .isEqualTo(ConfigProvenance.Kind.ACCUMULATED),
                    () -> assertThat(listComputations[0]).isEqualTo(1),
                    () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1022"),
                    () -> assertThat(rejected.diagnostics().get(0).message().toPlainString()).isEqualTo(
                            "cannot append to `x`: the current value has type string, not list"),
                    () -> assertThat(rejected.config().value(X)).isInstanceOf(UnknownValue.class),
                    () -> assertThat(scalarComputations[0]).isEqualTo(1));
        }

        @Test
        @DisplayName("overridden deferred candidates are never computed")
        void lastWinsNeverForcesOverriddenCandidates() {
            final int[] computations = {0};
            final DeferredValue deferred = DeferredValue.of(context -> {
                computations[0]++;
                throw new AssertionError("an overridden candidate must not be computed");
            });
            final ConfigResolution direct = LayeredConfig.builder()
                    .set(USER, X, deferred, null)
                    .set(USER, X, IntegerValue.of(1), null)
                    .build()
                    .resolve();
            final ConfigResolution afterAppend = LayeredConfig.builder()
                    .set(USER, X, deferred, null)
                    .append(USER, X, IntegerValue.of(2), null)
                    .set(USER, X, IntegerValue.of(3), null)
                    .build()
                    .resolve();
            final ConfigResolution deferredAppend = LayeredConfig.builder()
                    .set(USER, X, ListValue.of(IntegerValue.of(1)), null)
                    .append(USER, X, deferred, null)
                    .set(USER, X, IntegerValue.of(3), null)
                    .build()
                    .resolve();

            assertAll(
                    () -> assertThat(direct.diagnostics()).isEmpty(),
                    () -> assertThat(direct.config().integer("x")).isEqualTo(1L),
                    () -> assertThat(direct.config().find(X).provenance().kind())
                            .isEqualTo(ConfigProvenance.Kind.OVERRIDDEN),
                    () -> assertThat(afterAppend.diagnostics()).isEmpty(),
                    () -> assertThat(afterAppend.config().integer("x")).isEqualTo(3L),
                    () -> assertThat(afterAppend.config().find(X).provenance().overridden()).hasSize(2),
                    () -> assertThat(deferredAppend.diagnostics()).isEmpty(),
                    () -> assertThat(deferredAppend.config().integer("x")).isEqualTo(3L),
                    () -> assertThat(deferredAppend.config().find(X).provenance().overridden())
                            .extracting(Definition::value)
                            .containsExactly(deferred, ListValue.of(IntegerValue.of(1))),
                    () -> assertThat(computations[0]).isZero());
        }

        @Test
        @DisplayName("redundancy lint does not inspect deferred current or previous values")
        void lastWinsSkipsRedundancyForDeferred() {
            final Diagnostics warnings = Diagnostics.create(DiagnosticPolicy.builder()
                    .level("redundant-definition", LintLevel.WARN)
                    .build());
            final int[] previousComputations = {0};
            final LayeredConfig previousDeferred = LayeredConfig.builder()
                    .set(USER, X, DeferredValue.of(context -> {
                        previousComputations[0]++;
                        return IntegerValue.of(1);
                    }), null)
                    .set(USER, X, IntegerValue.of(1), null)
                    .build();
            final ConfigResolution previousResult = previousDeferred.resolve(
                    ResolveOptions.defaults(), warnings, Cancellation.NONE);
            warnings.finish();

            final Diagnostics winnerWarnings = Diagnostics.create(DiagnosticPolicy.builder()
                    .level("redundant-definition", LintLevel.WARN)
                    .build());
            final int[] winnerComputations = {0};
            final LayeredConfig winnerDeferred = LayeredConfig.builder()
                    .set(USER, X, IntegerValue.of(1), null)
                    .set(USER, X, DeferredValue.of(context -> {
                        winnerComputations[0]++;
                        return IntegerValue.of(1);
                    }), null)
                    .build();
            final ConfigResolution winnerResult = winnerDeferred.resolve(
                    ResolveOptions.defaults(), winnerWarnings, Cancellation.NONE);
            winnerWarnings.finish();

            assertAll(
                    () -> assertThat(previousResult.diagnostics()).isEmpty(),
                    () -> assertThat(previousResult.config().integer("x")).isEqualTo(1L),
                    () -> assertThat(previousComputations[0]).isZero(),
                    () -> assertThat(winnerResult.diagnostics()).isEmpty(),
                    () -> assertThat(winnerResult.config().integer("x")).isEqualTo(1L),
                    () -> assertThat(winnerComputations[0]).isEqualTo(1));
        }

        @Test
        @DisplayName("append onto a scalar poisons once and a later set recovers")
        void reportsCannotAppendAndRecovers() {
            final ConfigResolution poisoned = LayeredConfig.builder()
                    .set(USER, X, StringValue.of("base"), null)
                    .append(USER, X, StringValue.of("a"), null)
                    .append(USER, X, StringValue.of("b"), null)
                    .build()
                    .resolve();
            final ConfigResolution recovered = LayeredConfig.builder()
                    .set(USER, X, StringValue.of("base"), null)
                    .append(USER, X, StringValue.of("a"), null)
                    .set(USER, X, StringValue.of("recovered"), null)
                    .build()
                    .resolve();

            assertAll(
                    () -> assertThat(poisoned.diagnostics().codeIds()).containsExactly("AN1022"),
                    () -> assertThat(poisoned.diagnostics().get(0).message().toPlainString()).isEqualTo(
                            "cannot append to `x`: the current value has type string, not list"),
                    () -> assertThat(poisoned.config().value(X)).isInstanceOf(UnknownValue.class),
                    () -> assertThat(recovered.diagnostics().codeIds()).containsExactly("AN1022"),
                    () -> assertThat(recovered.config().string("x")).isEqualTo("recovered"),
                    () -> assertThat(recovered.config().find(X).provenance().kind())
                            .isEqualTo(ConfigProvenance.Kind.OVERRIDDEN));
        }

        @Test
        @DisplayName("redundant-definition lint performs no suppressed emission by default and warns when enabled")
        void respectsRedundantDefinitionLint() {
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, IntegerValue.of(1), null)
                    .set(USER, X, IntegerValue.of(1), null)
                    .build();
            final Diagnostics defaults = Diagnostics.create();
            final ConfigResolution silent = layered.resolve(ResolveOptions.defaults(), defaults, Cancellation.NONE);
            final Diagnostics warnings = Diagnostics.create(DiagnosticPolicy.builder()
                    .level("redundant-definition", LintLevel.WARN)
                    .build());
            final ConfigResolution warned = layered.resolve(ResolveOptions.defaults(), warnings, Cancellation.NONE);

            assertAll(
                    () -> assertThat(silent.diagnostics()).isEmpty(),
                    () -> assertThat(defaults.suppressedCount()).isZero(),
                    () -> assertThat(warned.diagnostics().codeIds()).containsExactly("AN1029"));
            defaults.finish();
            warnings.finish();
        }
    }

    /**
     * Verifies list accumulation and its resource limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("accumulate")
    final class Accumulate {

        @Test
        @DisplayName("a clear discards prior contributions")
        void accumulatesOnlyAfterClear() {
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, StringValue.of("a"), null)
                    .set(USER, X, StringValue.of("b"), null)
                    .clear(USER, X, null)
                    .set(USER, X, StringValue.of("c"), null)
                    .build();
            final ResolvedEntry entry = resolve(layered, MergeStrategy.accumulate(), ConfigLimits.defaults())
                    .configOrThrow().find(X);

            assertAll(
                    () -> assertThat(listValues(entry.value())).containsExactly(StringValue.of("c")),
                    () -> assertThat(entry.provenance().contributors())
                            .containsExactly(layered.definitions().get(3)));
        }

        @Test
        @DisplayName("every deferred accumulation candidate is forced in candidate order")
        void accumulateForcesEveryCandidate() {
            final int[] computations = {0};
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, DeferredValue.of(context -> {
                        computations[0]++;
                        return ListValue.of(IntegerValue.of(1), IntegerValue.of(2));
                    }), null)
                    .set(USER, X, DeferredValue.of(context -> {
                        computations[0]++;
                        return IntegerValue.of(3);
                    }), null)
                    .build();

            final ConfigResolution resolution = resolve(
                    layered, MergeStrategy.accumulate(), ConfigLimits.defaults());

            assertAll(
                    () -> assertThat(resolution.diagnostics()).isEmpty(),
                    () -> assertThat(listValues(resolution.config().value(X))).containsExactly(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3)),
                    () -> assertThat(computations[0]).isEqualTo(2));
        }

        @Test
        @DisplayName("the latest unknown poisons the accumulated result")
        void unknownCandidatePoisonsResult() {
            final UnknownValue first = UnknownValue.of("first");
            final UnknownValue second = UnknownValue.of("second");
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, first, null)
                    .set(USER, X, IntegerValue.of(1), null)
                    .set(USER, X, second, null)
                    .build();

            assertThat(resolve(layered, MergeStrategy.accumulate(), ConfigLimits.defaults()).config().value(X))
                    .isSameAs(second);
        }

        @Test
        @DisplayName("a whole initial list is retained without applying the accumulation limit")
        void preservesWholeInitialListBeyondLimit() {
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, ListValue.of(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3), IntegerValue.of(4)), null)
                    .build();

            final ConfigResolution resolution = resolve(
                    layered, MergeStrategy.accumulate(), ConfigLimits.defaults().withMaxListElements(3));

            assertAll(
                    () -> assertThat(listValues(resolution.config().value(X))).containsExactly(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3), IntegerValue.of(4)),
                    () -> assertThat(resolution.diagnostics()).isEmpty());
        }

        @Test
        @DisplayName("list accumulation accepts the exact limit and drops later elements after one diagnostic")
        void enforcesListLimitOnce() {
            final LayeredConfig layered = LayeredConfig.builder()
                    .set(USER, X, ListValue.of(IntegerValue.of(1), IntegerValue.of(2)), null)
                    .set(USER, X, ListValue.of(IntegerValue.of(3), IntegerValue.of(4)), null)
                    .build();
            final ConfigResolution resolution = resolve(
                    layered, MergeStrategy.accumulate(), ConfigLimits.defaults().withMaxListElements(3));

            assertAll(
                    () -> assertThat(listValues(resolution.config().value(X))).containsExactly(
                            IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3)),
                    () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1027"));
        }
    }

    /**
     * Verifies greatest-priority grouping.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("priorities")
    final class Priorities {

        @Test
        @DisplayName("the greatest priority group unifies and lower groups are overridden")
        void selectsGreatestPriorityGroup() {
            final LayeredConfig layered = LayeredConfig.builder()
                    .define(definition(1, Priority.NORMAL, Operation.SET))
                    .define(definition(2, Priority.of(5), Operation.SET))
                    .define(definition(2, Priority.of(5), Operation.SET))
                    .build();
            final ResolvedEntry entry = resolve(layered, MergeStrategy.priorities(), ConfigLimits.defaults())
                    .configOrThrow().find(X);

            assertAll(
                    () -> assertThat(entry.value()).isEqualTo(IntegerValue.of(2)),
                    () -> assertThat(entry.provenance().kind()).isEqualTo(ConfigProvenance.Kind.UNIFIED),
                    () -> assertThat(entry.provenance().contributors()).hasSize(2),
                    () -> assertThat(entry.provenance().overridden()).hasSize(1));
        }

        @Test
        @DisplayName("only a multi-candidate greatest-priority group is forced")
        void prioritiesForcesOnlyTopGroup() {
            final int[] lowerComputations = {0};
            final Definition lower = Definition.builder(X, DeferredValue.of(context -> {
                        lowerComputations[0]++;
                        throw new AssertionError("an overridden priority group must not be computed");
                    }))
                    .operation(Operation.SET)
                    .layer(USER)
                    .priority(Priority.NORMAL)
                    .build();
            final LayeredConfig layered = LayeredConfig.builder()
                    .define(lower)
                    .define(definition(2, Priority.of(5), Operation.SET))
                    .define(definition(2, Priority.of(5), Operation.SET))
                    .build();

            final ConfigResolution resolution = resolve(
                    layered, MergeStrategy.priorities(), ConfigLimits.defaults());

            assertAll(
                    () -> assertThat(resolution.diagnostics()).isEmpty(),
                    () -> assertThat(resolution.config().integer("x")).isEqualTo(2L),
                    () -> assertThat(resolution.config().find(X).provenance().overridden()).hasSize(1),
                    () -> assertThat(resolution.config().find(X).provenance().overridden().getFirst().value())
                            .isSameAs(lower.value()),
                    () -> assertThat(lowerComputations[0]).isZero());
        }

        @Test
        @DisplayName("append is unsupported and conflicting top-priority values are diagnosed")
        void rejectsAppendAndConflicts() {
            final LayeredConfig append = LayeredConfig.builder()
                    .define(definition(1, Priority.NORMAL, Operation.APPEND))
                    .build();
            final LayeredConfig conflict = LayeredConfig.builder()
                    .define(definition(1, Priority.of(5), Operation.SET))
                    .define(definition(2, Priority.of(5), Operation.SET))
                    .build();

            assertAll(
                    () -> assertThat(resolve(append, MergeStrategy.priorities(), ConfigLimits.defaults())
                            .diagnostics().codeIds()).containsExactly("AN1028"),
                    () -> assertThat(resolve(conflict, MergeStrategy.priorities(), ConfigLimits.defaults())
                            .diagnostics().codeIds()).containsExactly("AN1020"));
        }
    }

    /**
     * Verifies all-candidate agreement.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    @DisplayName("unify")
    final class Unify {

        @Test
        @DisplayName("unknowns do not conflict with one known value and all unknowns choose the latest")
        void handlesUnknownValues() {
            final UnknownValue first = UnknownValue.of("first");
            final UnknownValue last = UnknownValue.of("last");
            final LayeredConfig mixed = LayeredConfig.builder()
                    .set(USER, X, IntegerValue.of(1), null)
                    .set(USER, X, first, null)
                    .set(USER, X, IntegerValue.of(1), null)
                    .build();
            final LayeredConfig unknowns = LayeredConfig.builder()
                    .set(USER, X, first, null)
                    .set(USER, X, last, null)
                    .build();

            assertAll(
                    () -> assertThat(resolve(mixed, MergeStrategy.unify(), ConfigLimits.defaults()).config().value(X))
                            .isEqualTo(IntegerValue.of(1)),
                    () -> assertThat(resolve(mixed, MergeStrategy.unify(), ConfigLimits.defaults()).diagnostics())
                            .isEmpty(),
                    () -> assertThat(resolve(
                            unknowns, MergeStrategy.unify(), ConfigLimits.defaults()).config().value(X))
                            .isSameAs(last));
        }

        @Test
        @DisplayName("duplicate values after the reporting bound do not claim omitted distinct values")
        void omitsNoFalseTruncationNote() {
            final LayeredConfig.Builder builder = LayeredConfig.builder();
            for (int index = 0; index < UnifyStrategy.MAX_REPORTED; index++) {
                builder.set(USER, X, IntegerValue.of(index), null);
            }
            builder.set(USER, X, IntegerValue.of(0), null);

            final ConfigResolution resolution = resolve(
                    builder.build(), MergeStrategy.unify(), ConfigLimits.defaults());

            assertThat(resolution.diagnostics().get(0).notes())
                    .extracting(note -> note.message().toPlainString())
                    .doesNotContain("further definitions with other values are not listed");
        }

        @Test
        @DisplayName("deferred candidates are forced per definition before unification")
        void unifyComparesForcedDeferredValues() {
            final int[] agreeingComputations = {0};
            final LayeredConfig agreeing = LayeredConfig.builder()
                    .set(USER, X, DeferredValue.of(context -> {
                        agreeingComputations[0]++;
                        return IntegerValue.of(1);
                    }), null)
                    .set(USER, X, DeferredValue.of(context -> {
                        agreeingComputations[0]++;
                        return IntegerValue.of(1);
                    }), null)
                    .build();
            final int[] conflictingComputations = {0};
            final LayeredConfig conflicting = LayeredConfig.builder()
                    .set(USER, X, DeferredValue.of(context -> {
                        conflictingComputations[0]++;
                        return IntegerValue.of(1);
                    }), null)
                    .set(USER, X, DeferredValue.of(context -> {
                        conflictingComputations[0]++;
                        return IntegerValue.of(2);
                    }), null)
                    .build();
            final int[] sharedComputations = {0};
            final DeferredComputation shared = context -> {
                sharedComputations[0]++;
                return IntegerValue.of(3);
            };
            final LayeredConfig repeatedComputation = LayeredConfig.builder()
                    .set(USER, X, DeferredValue.of(shared), null)
                    .set(USER, X, DeferredValue.of(shared), null)
                    .build();

            final ConfigResolution agreed = resolve(agreeing, MergeStrategy.unify(), ConfigLimits.defaults());
            final ConfigResolution conflicted = resolve(
                    conflicting, MergeStrategy.unify(), ConfigLimits.defaults());
            final ConfigResolution repeated = resolve(
                    repeatedComputation, MergeStrategy.unify(), ConfigLimits.defaults());

            assertAll(
                    () -> assertThat(agreed.diagnostics()).isEmpty(),
                    () -> assertThat(agreed.config().integer("x")).isEqualTo(1L),
                    () -> assertThat(agreeingComputations[0]).isEqualTo(2),
                    () -> assertThat(conflicted.diagnostics().codeIds()).containsExactly("AN1020"),
                    () -> assertThat(conflicted.diagnostics().get(0).notes())
                            .extracting(note -> note.message().toPlainString())
                            .contains("set to 2 here", "also set to 1 here"),
                    () -> assertThat(conflicted.config().value(X)).isInstanceOf(UnknownValue.class),
                    () -> assertThat(conflictingComputations[0]).isEqualTo(2),
                    () -> assertThat(repeated.diagnostics()).isEmpty(),
                    () -> assertThat(repeated.config().integer("x")).isEqualTo(3L),
                    () -> assertThat(sharedComputations[0]).isEqualTo(2));
        }

        @Test
        @DisplayName("distinct known values conflict and diagnostic listings remain bounded")
        void boundsConflictReporting() {
            final LayeredConfig.Builder builder = LayeredConfig.builder();
            for (int index = 0; index < 20; index++) {
                builder.set(USER, X, IntegerValue.of(index), null);
            }
            final ConfigResolution resolution = resolve(
                    builder.build(), MergeStrategy.unify(), ConfigLimits.defaults());

            assertAll(
                    () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1020"),
                    () -> assertThat(resolution.diagnostics().get(0).notes())
                            .extracting(note -> note.message().toPlainString())
                            .contains("further definitions with other values are not listed"),
                    () -> assertThat(resolution.config().value(X)).isInstanceOf(UnknownValue.class));
        }
    }

    /**
     * Resolves a configuration with one selected default strategy.
     *
     * @param layered input configuration
     * @param strategy default strategy
     * @param limits resolution limits
     * @return resolution result
     */
    @NotNull
    private static ConfigResolution resolve(@NotNull final LayeredConfig layered,
            @NotNull final MergeStrategy strategy,
            @NotNull final ConfigLimits limits
    ) {
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .limits(limits)
                .build();
        return layered.resolve(options);
    }

    /**
     * Creates one definition for the shared leaf.
     *
     * @param value integer payload
     * @param priority order priority
     * @param operation contribution operation
     * @return a new definition
     */
    @NotNull
    private static Definition definition(final long value,
            @NotNull final Priority priority,
            @NotNull final Operation operation
    ) {
        return Definition.builder(X, IntegerValue.of(value))
                .operation(operation)
                .layer(USER)
                .priority(priority)
                .build();
    }

    /**
     * Extracts values from a resolved list.
     *
     * @param value expected list value
     * @return element payloads in order
     */
    @NotNull
    private static List<ConfigValue> listValues(@NotNull final ConfigValue value) {
        final ListValue list = (ListValue) value;
        final List<ConfigValue> values = new ArrayList<>();
        for (final ListValue.Element element : list.elements()) {
            values.add(element.value());
        }
        return values;
    }
}
