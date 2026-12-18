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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.merge.MergeContext;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies call-scoped merge context validation, reporting, closure, and engine outcome checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MergeContextTest {

    /**
     * Shared layer.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    /**
     * Shared path.
     */
    @NotNull
    private static final ConfigPath X = ConfigPath.of("x");

    @Test
    @DisplayName("valueOf rejects a structurally equal definition that is not a candidate")
    void rejectsNonCandidateByIdentity() {
        final Definition foreign = Definition.builder(X, IntegerValue.of(1)).layer(USER).build();
        final MergeStrategy strategy = context -> {
            context.valueOf(foreign);
            return MergeOutcome.winner(context.candidates().getFirst());
        };

        assertThatIllegalArgumentException().isThrownBy(() -> oneLeaf().resolve(options(strategy)));
    }

    @Test
    @DisplayName("every context accessor rejects use after the merge call returns")
    void closesContextAfterReturn() {
        final AtomicReference<MergeContext> captured = new AtomicReference<>();
        final MergeStrategy strategy = context -> {
            captured.set(context);
            return MergeOutcome.winner(context.candidates().getFirst());
        };
        oneLeaf().resolve(options(strategy)).configOrThrow();
        final MergeContext context = captured.get();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(context::path)
                        .withMessage("merge context used after its merge call returned"),
                () -> assertThatIllegalStateException().isThrownBy(context::candidates),
                () -> assertThatIllegalStateException().isThrownBy(context::diagnostics),
                () -> assertThatIllegalStateException().isThrownBy(context::limits),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> context.valueOf(oneLeaf().definitions().getFirst())));
    }

    @Test
    @DisplayName("context reporting methods validate empty foreign and blank inputs")
    void validatesReportingArguments() {
        final Definition foreign = Definition.builder(X, IntegerValue.of(9)).layer(USER).build();
        final MergeStrategy strategy = context -> {
            assertAll(
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> context.reportConflict(List.of())),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> context.reportConflict(List.of(foreign))),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> context.reportUnsupported(context.candidates().getFirst(), " ")),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> context.reportUnsupported(foreign, "custom")));
            return MergeOutcome.winner(context.candidates().getFirst());
        };

        oneLeaf().resolve(options(strategy)).configOrThrow();
    }

    @Test
    @DisplayName("reportConflict sorts occurrences and chooses the latest candidate as primary")
    void sortsConflictDefinitions() {
        final Span firstSite = Span.of(0, 0, 1);
        final Span lastSite = Span.of(0, 4, 5);
        final LayeredConfig layered = LayeredConfig.builder()
                .define(definition(1, firstSite))
                .define(definition(2, lastSite))
                .build();
        final MergeStrategy strategy = context -> {
            final List<Definition> reversed = List.of(
                    context.candidates().getLast(), context.candidates().getFirst());
            return MergeOutcome.conflict(context.reportConflict(reversed), reversed);
        };
        final ConfigResolution resolution = layered.resolve(options(strategy));

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1020"),
                () -> assertThat(resolution.diagnostics().get(0).anchorSpan()).isEqualTo(lastSite),
                () -> assertThat(resolution.diagnostics().get(0).labels().getFirst().span()).isEqualTo(lastSite),
                () -> assertThat(resolution.config().find(X).provenance().contributors())
                        .containsExactly(layered.definitions().get(0), layered.definitions().get(1)));
    }

    @Test
    @DisplayName("a locationless primary converts located supporting occurrences into notes")
    void fallsBackToLocatedNotes() {
        final Span firstSite = Span.of(0, 0, 1);
        final LayeredConfig layered = LayeredConfig.builder()
                .define(definition(1, firstSite))
                .define(definition(2, null))
                .build();
        final MergeStrategy strategy = context -> MergeOutcome.conflict(
                context.reportConflict(context.candidates()), context.candidates());
        final ConfigResolution resolution = layered.resolve(options(strategy));

        assertAll(
                () -> assertThat(resolution.diagnostics().get(0).labels()).isEmpty(),
                () -> assertThat(resolution.diagnostics().get(0).notes())
                        .anyMatch(note -> note.isLocated()
                                && note.labels().getFirst().span().equals(firstSite)));
    }

    @Test
    @DisplayName("valueOf exposes the poisoned effective value without changing the definition")
    void exposesNestingLimitSubstitution() {
        final ListValue nested = ListValue.of(ListValue.of(IntegerValue.of(1)));
        final MergeStrategy strategy = context -> {
            final Definition candidate = context.candidates().getFirst();
            assertAll(
                    () -> assertThat(candidate.value()).isSameAs(nested),
                    () -> assertThat(context.valueOf(candidate)).isInstanceOf(UnknownValue.class));
            return MergeOutcome.winner(candidate);
        };
        final ResolveOptions options = ResolveOptions.builder()
                .mergePolicy(MergePolicy.of(strategy))
                .limits(ConfigLimits.defaults().withMaxValueNesting(1))
                .build();
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, X, nested, null)
                .build()
                .resolve(options);

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1026"),
                () -> assertThat(resolution.config().value(X)).isInstanceOf(UnknownValue.class));
    }

    @Test
    @DisplayName("the engine rejects winners outside candidates and joins the diagnostic fork")
    void rejectsForeignWinnerAndJoinsFork() {
        final Definition foreign = Definition.builder(X, IntegerValue.of(9)).layer(USER).build();
        final Diagnostics diagnostics = Diagnostics.create();
        final MergeStrategy strategy = context -> MergeOutcome.winner(foreign);

        assertThatIllegalStateException()
                .isThrownBy(() -> oneLeaf().resolve(options(strategy), diagnostics, Cancellation.NONE))
                .withMessageContaining("winner that is not a candidate");
        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("the engine rejects merged lists that do not partition candidates")
    void rejectsIncompletePartition() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, X, IntegerValue.of(1), null)
                .set(USER, X, IntegerValue.of(2), null)
                .build();
        final MergeStrategy strategy = context -> {
            final Definition winner = context.candidates().getLast();
            return MergeOutcome.merged(
                    context.valueOf(winner),
                    ConfigProvenance.Kind.ACCUMULATED,
                    winner,
                    List.of(winner),
                    List.of());
        };

        assertThatIllegalStateException().isThrownBy(() -> layered.resolve(options(strategy)))
                .withMessageContaining("do not partition every candidate");
    }

    @Test
    @DisplayName("the engine rejects a conflict proof from another collector")
    void rejectsForeignConflictProof() {
        final Diagnostics foreign = Diagnostics.create();
        final ErrorReported proof = foreign.error(
                KitConfigCodes.CONFLICTING_VALUES, null, Arg.code("path", "x"));
        final MergeStrategy strategy = context -> MergeOutcome.conflict(proof, context.candidates());

        assertThatIllegalStateException().isThrownBy(() -> oneLeaf().resolve(options(strategy)))
                .withMessageContaining("proof not vouched for");
        assertThat(foreign.finish().codeIds()).containsExactly("AN1020");
    }

    @Test
    @DisplayName("a strategy runtime exception propagates unchanged after the fork is joined")
    void propagatesRuntimeExceptionAndJoinsFork() {
        final RuntimeException failure = new RuntimeException("strategy failed");
        final Diagnostics diagnostics = Diagnostics.create();
        final MergeStrategy strategy = context -> {
            throw failure;
        };

        assertThatThrownBy(() -> oneLeaf().resolve(options(strategy), diagnostics, Cancellation.NONE))
                .isSameAs(failure);
        assertThat(diagnostics.finish()).isEmpty();
    }

    /**
     * Creates one simple configuration.
     *
     * @return a one-leaf configuration
     */
    @NotNull
    private static LayeredConfig oneLeaf() {
        return LayeredConfig.builder().set(USER, X, IntegerValue.of(1), null).build();
    }

    /**
     * Creates one located scalar definition.
     *
     * @param value integer payload
     * @param valueSite optional value site
     * @return an unsequenced definition
     */
    @NotNull
    private static Definition definition(final long value, @Nullable final Span valueSite) {
        return Definition.builder(X, IntegerValue.of(value))
                .layer(USER)
                .valueSite(valueSite)
                .build();
    }

    /**
     * Creates resolution options selecting one strategy.
     *
     * @param strategy default strategy
     * @return immutable options
     */
    @NotNull
    private static ResolveOptions options(@NotNull final MergeStrategy strategy) {
        return ResolveOptions.builder().mergePolicy(MergePolicy.of(strategy)).build();
    }
}
