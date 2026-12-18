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
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.IterationOnlyList;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies builder sequencing, precedence, count limits, normalization, and snapshot behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LayeredConfigTest {

    /**
     * System layer used by precedence scenarios.
     */
    @NotNull
    private static final Layer SYSTEM = Layer.of("system", 0);

    /**
     * User layer used by precedence scenarios.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    /**
     * Shared test path.
     */
    @NotNull
    private static final ConfigPath A = ConfigPath.of("a");

    @Test
    @DisplayName("greater layer and sequence keys win while provenance retains overridden definitions")
    void resolvesLayerAndSequencePrecedence() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(SYSTEM, A, IntegerValue.of(2), null)
                .set(USER, A, IntegerValue.of(1), null)
                .set(USER, A, IntegerValue.of(3), null)
                .build();

        final ResolvedEntry entry = layered.resolve().configOrThrow().find(A);

        assertAll(
                () -> assertThat(entry).isNotNull(),
                () -> assertThat(entry.value()).isEqualTo(IntegerValue.of(3)),
                () -> assertThat(entry.provenance().kind()).isEqualTo(ConfigProvenance.Kind.OVERRIDDEN),
                () -> assertThat(entry.provenance().winner()).isSameAs(layered.definitions().get(2)),
                () -> assertThat(entry.provenance().overridden()).containsExactly(
                        layered.definitions().get(1), layered.definitions().get(0)));
    }

    @Test
    @DisplayName("force priority outranks a later user layer")
    void forcePriorityWinsAcrossLayers() {
        final Definition forced = Definition.builder(A, IntegerValue.of(2))
                .layer(SYSTEM)
                .priority(Priority.FORCE)
                .build();
        final LayeredConfig layered = LayeredConfig.builder()
                .define(forced)
                .set(USER, A, IntegerValue.of(1), null)
                .build();

        assertThat(layered.resolve().configOrThrow().integer("a")).isEqualTo(2L);
    }

    @Test
    @DisplayName("replace clears the previous scalar before setting a table")
    void replaceAvoidsShapeConflict() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, A, IntegerValue.of(1), null)
                .replace(USER, A, de.splatgames.aether.nodes.kit.config.value.TableValue.builder()
                        .put("b", IntegerValue.of(2))
                        .build(), null)
                .build();
        final ConfigResolution resolution = layered.resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.configOrThrow().integer("a", "b")).isEqualTo(2L),
                () -> assertThat(layered.definitions()).extracting(Definition::operation)
                        .containsExactly(Operation.SET, Operation.CLEAR, Operation.SET));
    }

    @Test
    @DisplayName("a builder count limit records one diagnostic and a limited result")
    void reportsBuilderCountLimit() {
        final ConfigLimits limits = ConfigLimits.defaults().withMaxDefinitions(3);
        final LayeredConfig layered = LayeredConfig.builder()
                .limits(limits)
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("b"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("c"), IntegerValue.of(3), null)
                .set(USER, ConfigPath.of("d"), IntegerValue.of(4), null)
                .build();
        final ConfigResolution resolution = layered.resolve();

        assertAll(
                () -> assertThat(layered.definitions()).hasSize(3),
                () -> assertThat(resolution.completion()).isEqualTo(ConfigResolution.Completion.LIMIT_EXCEEDED),
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1025"),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("configuration has more than 3 definitions"),
                () -> assertThatThrownBy(resolution::configOrThrow).isInstanceOf(DiagnosticException.class));
    }

    @Test
    @DisplayName("resolution options can select a shorter definition prefix")
    void appliesResolutionCountLimit() {
        final LayeredConfig layered = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("b"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("c"), IntegerValue.of(3), null)
                .build();
        final ResolveOptions options = ResolveOptions.builder()
                .limits(ConfigLimits.defaults().withMaxDefinitions(2))
                .build();
        final ConfigResolution resolution = layered.resolve(options);

        assertAll(
                () -> assertThat(resolution.config().entries()).extracting(ResolvedEntry::path)
                        .containsExactly(ConfigPath.of("a"), ConfigPath.of("b")),
                () -> assertThat(resolution.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("configuration has more than 2 definitions"));
    }

    @Test
    @DisplayName("replace drops both operations when only one count slot remains")
    void keepsReplaceAtomicAtCountBoundary() {
        final LayeredConfig layered = LayeredConfig.builder()
                .limits(ConfigLimits.defaults().withMaxDefinitions(2))
                .set(USER, A, IntegerValue.of(1), null)
                .replace(USER, A, IntegerValue.of(2), null)
                .build();

        assertAll(
                () -> assertThat(layered.definitions()).hasSize(1),
                () -> assertThat(layered.resolve().config().integer("a")).isEqualTo(1L),
                () -> assertThat(layered.toString()).isEqualTo("LayeredConfig[1 definitions, 2 dropped]"));
    }

    @Test
    @DisplayName("retained definitions receive consecutive sequences and imported definitions are resequenced")
    void assignsSequencesFromSpelledPaths() {
        final LayeredConfig source = LayeredConfig.builder()
                .set(USER, ConfigPath.of("Server"), IntegerValue.of(1), null)
                .build();
        final LayeredConfig imported = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("First"), IntegerValue.of(0), null)
                .define(source.definitions().getFirst())
                .build();

        assertAll(
                () -> assertThat(imported.definitions()).extracting(Definition::sequence).containsExactly(0L, 1L),
                () -> assertThat(imported.definitions().get(1).path()).isEqualTo(ConfigPath.of("server")),
                () -> assertThat(imported.definitions().get(1).spelledPath()).isEqualTo(ConfigPath.of("Server")));
    }

    @Test
    @DisplayName("defineAll retains preceding values when a null element is rejected")
    @SuppressWarnings("DataFlowIssue")
    void defineAllReportsNullIndexAfterPartialAddition() {
        final LayeredConfig.Builder builder = LayeredConfig.builder();
        final Definition first = Definition.builder(A, IntegerValue.of(1)).layer(USER).build();

        assertThatNullPointerException()
                .isThrownBy(() -> builder.defineAll(Arrays.asList(first, null)))
                .withMessage("definitions contains null at index 1");
        assertThat(builder.build().definitions()).hasSize(1);
    }

    @Test
    @DisplayName("defineAll iterates a large caller collection without indexed reads")
    void definesLargeIterationOnlyCollection() {
        final List<Definition> definitions = new ArrayList<>(100_000);
        for (int index = 0; index < 100_000; index++) {
            definitions.add(Definition.builder(A, IntegerValue.of(index)).layer(USER).build());
        }
        final IterationOnlyList<Definition> input = new IterationOnlyList<>(definitions);

        final LayeredConfig layered = LayeredConfig.builder().defineAll(input).build();

        assertAll(
                () -> assertThat(layered.definitions()).hasSize(100_000),
                () -> assertThat(input.indexedReads()).isZero(),
                () -> assertThat(layered.definitions().getFirst().sequence()).isZero(),
                () -> assertThat(layered.definitions().getLast().sequence()).isEqualTo(99_999L));
    }

    @Test
    @DisplayName("a table-entry normalizer exception propagates after the diagnostic fork is joined")
    void joinsForkAfterNormalizerFailure() {
        final KeyNormalizer normalizer = segment -> segment.equals("bad") ? "" : segment;
        final LayeredConfig layered = LayeredConfig.builder(normalizer)
                .set(USER, ConfigPath.of("root"), TableValue.builder()
                        .put("bad", IntegerValue.of(1))
                        .build(), null)
                .build();
        final Diagnostics diagnostics = Diagnostics.create();

        assertThatIllegalStateException().isThrownBy(
                () -> layered.resolve(ResolveOptions.defaults(), diagnostics, Cancellation.NONE));
        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("table insertion order participates in resolution-sensitive equality and hashing")
    void distinguishesTableInsertionOrders() {
        final TableValue firstTable = TableValue.builder()
                .put("a", IntegerValue.of(1))
                .put("b", IntegerValue.of(2))
                .build();
        final TableValue secondTable = TableValue.builder()
                .put("b", IntegerValue.of(2))
                .put("a", IntegerValue.of(1))
                .build();
        final LayeredConfig first = LayeredConfig.builder()
                .set(USER, ConfigPath.of("r"), firstTable, null)
                .build();
        final LayeredConfig second = LayeredConfig.builder()
                .set(USER, ConfigPath.of("r"), secondTable, null)
                .build();
        final TableValue upperThenLower = TableValue.builder()
                .put("Port", IntegerValue.of(1))
                .put("port", IntegerValue.of(2))
                .build();
        final TableValue lowerThenUpper = TableValue.builder()
                .put("port", IntegerValue.of(2))
                .put("Port", IntegerValue.of(1))
                .build();
        final LayeredConfig normalizedFirst = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("r"), upperThenLower, null)
                .build();
        final LayeredConfig normalizedSecond = LayeredConfig.builder(KeyNormalizer.asciiLowerCase())
                .set(USER, ConfigPath.of("r"), lowerThenUpper, null)
                .build();

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(first.resolve().configOrThrow().entries()).extracting(ResolvedEntry::path)
                        .containsExactly(ConfigPath.of("r", "a"), ConfigPath.of("r", "b")),
                () -> assertThat(second.resolve().configOrThrow().entries()).extracting(ResolvedEntry::path)
                        .containsExactly(ConfigPath.of("r", "b"), ConfigPath.of("r", "a")),
                () -> assertThat(normalizedFirst).isNotEqualTo(normalizedSecond),
                () -> assertThat(normalizedFirst.resolve().configOrThrow().integer("r", "port")).isEqualTo(2L),
                () -> assertThat(normalizedSecond.resolve().configOrThrow().integer("r", "port")).isEqualTo(1L));
    }

    @Test
    @DisplayName("invalid normalization propagates and snapshots remain reusable and structural")
    void validatesNormalizationAndBuilderReuse() {
        final KeyNormalizer invalid = segment -> "";
        assertThatIllegalStateException().isThrownBy(() -> LayeredConfig.builder(invalid)
                .set(USER, A, IntegerValue.of(1), null));

        final LayeredConfig.Builder builder = LayeredConfig.builder().set(USER, A, IntegerValue.of(1), null);
        final LayeredConfig first = builder.build();
        final LayeredConfig equal = LayeredConfig.builder().set(USER, A, IntegerValue.of(1), null).build();
        builder.set(USER, ConfigPath.of("b"), IntegerValue.of(2), null);
        final LayeredConfig second = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.definitions()).hasSize(1),
                () -> assertThat(second.definitions()).hasSize(2));
    }
}
