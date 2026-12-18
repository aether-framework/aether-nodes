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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies scalar/table shape conflicts and recovery after clears.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShapeTest {

    /**
     * Shared layer.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("a value with a later descendant reports one conflict while the descendant resolves")
    void reportsValueAndTableConflict() {
        final Span scalarSite = Span.of(0, 0, 1);
        final Span descendantSite = Span.of(0, 4, 7);
        final LayeredConfig layered = LayeredConfig.builder()
                .define(definition(ConfigPath.of("a"), 1, scalarSite))
                .define(definition(ConfigPath.of("a", "b"), 2, descendantSite))
                .build();
        final ConfigResolution resolution = layered.resolve();
        final Diagnostic diagnostic = resolution.diagnostics().get(0);
        final ResolvedEntry scalar = resolution.config().find(ConfigPath.of("a"));

        assertAll(
                () -> assertThat(resolution.diagnostics().codeIds()).containsExactly("AN1021"),
                () -> assertThat(diagnostic.anchorSpan()).isEqualTo(descendantSite),
                () -> assertThat(diagnostic.labels()).hasSize(2),
                () -> assertThat(Objects.requireNonNull(diagnostic.labels().get(0).message()).toPlainString())
                        .isEqualTo("used as a table here"),
                () -> assertThat(Objects.requireNonNull(diagnostic.labels().get(1).message()).toPlainString())
                        .isEqualTo("set to 1 here"),
                () -> assertThat(scalar.value()).isInstanceOf(UnknownValue.class),
                () -> assertThat(scalar.provenance().kind()).isEqualTo(ConfigProvenance.Kind.CONFLICT),
                () -> assertThat(resolution.config().integer("a", "b")).isEqualTo(2L));
    }

    @Test
    @DisplayName("a nested scalar chain reports conflicts in first-definition order")
    void reportsEveryConflictingScalarInOrder() {
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .set(USER, ConfigPath.of("a", "b"), IntegerValue.of(2), null)
                .set(USER, ConfigPath.of("a", "b", "c"), IntegerValue.of(3), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).hasSize(2)
                        .allMatch(diagnostic -> diagnostic.code().id().equals("AN1021")),
                () -> assertThat(resolution.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly(
                                "`a` is set both as a value and as a table",
                                "`a.b` is set both as a value and as a table"),
                () -> assertThat(resolution.config().integer("a", "b", "c")).isEqualTo(3L));
    }

    @Test
    @DisplayName("a clear that removes the scalar also removes its shape conflict")
    void clearRemovesShapeConflict() {
        final ConfigResolution resolution = LayeredConfig.builder()
                .set(USER, ConfigPath.of("a"), IntegerValue.of(1), null)
                .clear(USER, ConfigPath.of("a"), null)
                .set(USER, ConfigPath.of("a", "b"), IntegerValue.of(2), null)
                .build()
                .resolve();

        assertAll(
                () -> assertThat(resolution.diagnostics()).isEmpty(),
                () -> assertThat(resolution.configOrThrow().find(ConfigPath.of("a"))).isNull(),
                () -> assertThat(resolution.config().integer("a", "b")).isEqualTo(2L));
    }

    /**
     * Creates one key-located scalar definition.
     *
     * @param path definition path
     * @param value integer payload
     * @param keySite key location
     * @return a new unsequenced definition
     */
    @NotNull
    private static Definition definition(@NotNull final ConfigPath path,
            final long value,
            @NotNull final Span keySite
    ) {
        return Definition.builder(path, IntegerValue.of(value))
                .layer(USER)
                .keySite(keySite)
                .build();
    }
}
