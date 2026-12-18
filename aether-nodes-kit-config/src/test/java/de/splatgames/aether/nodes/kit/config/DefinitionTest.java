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

import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies definition building, ordering, sequencing, structural identity, and rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefinitionTest {

    @Test
    @DisplayName("builder defaults create an unsequenced set in the default layer")
    void buildsDefaults() {
        final ConfigPath path = ConfigPath.of("server", "port");
        final IntegerValue value = IntegerValue.of(8080);
        final Definition definition = Definition.builder(path, value).build();

        assertAll(
                () -> assertThat(definition.path()).isSameAs(path),
                () -> assertThat(definition.spelledPath()).isSameAs(path),
                () -> assertThat(definition.value()).isSameAs(value),
                () -> assertThat(definition.operation()).isEqualTo(Operation.SET),
                () -> assertThat(definition.layer()).isEqualTo(Layer.DEFAULT),
                () -> assertThat(definition.priority()).isEqualTo(Priority.NORMAL),
                () -> assertThat(definition.sequence()).isEqualTo(-1),
                () -> assertThat(definition.site()).isNull(),
                () -> assertThat(definition.keySite()).isNull(),
                () -> assertThat(definition.valueSite()).isNull(),
                () -> assertThat(definition.description()).isNull());
    }

    @Test
    @DisplayName("every builder setter is retained in the built definition")
    void retainsBuilderSettings() {
        final Layer layer = Layer.of("user", 10);
        final Priority priority = Priority.of(5);
        final Span site = Span.of(0, 1, 9);
        final Span keySite = Span.of(0, 1, 4);
        final Span valueSite = Span.of(0, 7, 9);
        final Definition definition = Definition.builder(ConfigPath.of("a"), StringValue.of("b"))
                .operation(Operation.APPEND)
                .layer(layer)
                .priority(priority)
                .site(site)
                .keySite(keySite)
                .valueSite(valueSite)
                .description("source")
                .build();

        assertAll(
                () -> assertThat(definition.operation()).isEqualTo(Operation.APPEND),
                () -> assertThat(definition.layer()).isSameAs(layer),
                () -> assertThat(definition.priority()).isSameAs(priority),
                () -> assertThat(definition.site()).isEqualTo(site),
                () -> assertThat(definition.keySite()).isEqualTo(keySite),
                () -> assertThat(definition.valueSite()).isEqualTo(valueSite),
                () -> assertThat(definition.description()).isEqualTo("source"));
    }

    @Test
    @DisplayName("builder rejects null required values and null ordering setters")
    void rejectsNullRequiredValues() {
        final Definition.Builder builder = Definition.builder(ConfigPath.of("a"), IntegerValue.of(1));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Definition.builder(null, IntegerValue.of(1)))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Definition.builder(ConfigPath.of("a"), null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.operation(null))
                        .withMessage("operation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.layer(null))
                        .withMessage("layer"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.priority(null))
                        .withMessage("priority"));
    }

    @Test
    @DisplayName("clear requires configuration null while append accepts a table")
    void validatesOperationValueCombination() {
        final Definition clear = Definition.builder(ConfigPath.of("a"), NullValue.INSTANCE)
                .operation(Operation.CLEAR)
                .build();
        final Definition append = Definition.builder(ConfigPath.of("a"), TableValue.builder().build())
                .operation(Operation.APPEND)
                .build();

        assertAll(
                () -> assertThat(clear.value()).isSameAs(NullValue.INSTANCE),
                () -> assertThat(append.operation()).isEqualTo(Operation.APPEND),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                                .operation(Operation.CLEAR)
                                .build())
                        .withMessage("a CLEAR definition carries NullValue.INSTANCE, got integer"));
    }

    @Test
    @DisplayName("order compares priority before rank before sequence without overflow")
    void comparesOrderKey() {
        final Definition normalHighRank = ordered(Priority.NORMAL, Layer.of("high", 100), 10);
        final Definition forceLowRank = ordered(Priority.FORCE, Layer.DEFAULT, 0);
        final Definition lowerRank = ordered(Priority.NORMAL, Layer.SCHEMA_DEFAULTS, 5);
        final Definition upperRank = ordered(Priority.NORMAL, Layer.of("max", Integer.MAX_VALUE), 0);
        final Definition earlier = ordered(Priority.NORMAL, Layer.DEFAULT, 1);
        final Definition later = ordered(Priority.NORMAL, Layer.DEFAULT, 2);

        assertAll(
                () -> assertThat(forceLowRank.compareOrder(normalHighRank)).isPositive(),
                () -> assertThat(upperRank.compareOrder(lowerRank)).isPositive(),
                () -> assertThat(later.compareOrder(earlier)).isPositive(),
                () -> assertThat(earlier.compareOrder(earlier)).isZero(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> earlier.compareOrder(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("sequencing replaces only active path and validates sequence and depth")
    void sequencesDefinition() {
        final Definition built = Definition.builder(ConfigPath.of("Server", "Port"), IntegerValue.of(8080)).build();
        final ConfigPath normalized = ConfigPath.of("server", "port");
        final Definition sequenced = built.sequenced(normalized, 7);

        assertAll(
                () -> assertThat(sequenced).isNotSameAs(built),
                () -> assertThat(sequenced.path()).isSameAs(normalized),
                () -> assertThat(sequenced.spelledPath()).isSameAs(built.spelledPath()),
                () -> assertThat(sequenced.sequence()).isEqualTo(7),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> built.sequenced(null, 0))
                        .withMessage("normalizedPath"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> built.sequenced(normalized, -1))
                        .withMessage("definition sequence must be non-negative, got -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> built.sequenced(ConfigPath.of("server"), 0))
                        .withMessage("normalized path depth 1 differs from spelled path depth 2"));
    }

    @Test
    @DisplayName("equality includes every field and hash remains stable")
    void equalityIncludesEveryField() {
        final Span site = Span.of(0, 1, 2);
        final Span keySite = Span.of(0, 1, 1);
        final Span valueSite = Span.of(0, 2, 2);
        final Definition baseline = Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                .sequenced(ConfigPath.of("a"), 0);
        final List<Definition> variants = List.of(
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("A"), 0),
                Definition.builder(ConfigPath.of("b"), IntegerValue.of(1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(2))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1)).operation(Operation.APPEND)
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1)).layer(Layer.of("x", 1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1)).priority(Priority.of(1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 1),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .keySite(keySite).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .site(site).valueSite(valueSite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .site(site).keySite(keySite).description("d").build()
                        .sequenced(ConfigPath.of("a"), 0),
                Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                        .site(site).keySite(keySite).valueSite(valueSite).description("x").build()
                        .sequenced(ConfigPath.of("a"), 0));
        final Definition equal = Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                .site(site).keySite(keySite).valueSite(valueSite).description("d").build()
                .sequenced(ConfigPath.of("a"), 0);

        assertAll(
                () -> assertThat(variants).doesNotContain(baseline),
                () -> assertThat(equal).isEqualTo(baseline),
                () -> assertThat(equal.hashCode()).isEqualTo(baseline.hashCode()),
                () -> assertThat(baseline.hashCode()).isEqualTo(baseline.hashCode()));
    }

    @Test
    @DisplayName("hashing uses deterministic null and enum components and distinguishes sequences")
    void hashesDeterministicallyAndApartForSequencedDefinitions() {
        final Definition definition = Definition.builder(ConfigPath.of("a"), NullValue.INSTANCE).build();
        final Definition first = definition.sequenced(ConfigPath.of("a"), 0);
        final Definition second = definition.sequenced(ConfigPath.of("a"), 1);
        final Definition third = definition.sequenced(ConfigPath.of("a"), 2);

        assertAll(
                () -> assertThat(definition.hashCode()).isEqualTo(2_098_061_227),
                () -> assertThat(List.of(first, second, third))
                        .extracting(Definition::hashCode)
                        .doesNotHaveDuplicates());
    }

    @Test
    @DisplayName("builder reuse returns distinct equal snapshots and later changes do not leak")
    void builderCanBeReused() {
        final Definition.Builder builder = Definition.builder(ConfigPath.of("a"), IntegerValue.of(1));
        final Definition first = builder.build();
        final Definition second = builder.build();
        builder.description("later");
        final Definition third = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.description()).isNull(),
                () -> assertThat(third.description()).isEqualTo("later"));
    }

    @Test
    @DisplayName("text rendering omits clear value and includes set value")
    void rendersDefinitions() {
        final Definition set = Definition.builder(ConfigPath.of("server", "port"), IntegerValue.of(8080)).build();
        final Definition clear = Definition.builder(ConfigPath.of("server"), NullValue.INSTANCE)
                .operation(Operation.CLEAR)
                .build();

        assertAll(
                () -> assertThat(set).hasToString(
                        "Definition[SET server.port = IntegerValue[value=8080], layer default (rank 0), "
                                + "priority NORMAL(0), sequence -1]"),
                () -> assertThat(clear).hasToString(
                        "Definition[CLEAR server, layer default (rank 0), priority NORMAL(0), sequence -1]"));
    }

    /**
     * Creates a sequenced definition for one order-key tuple.
     *
     * @param priority the tuple priority
     * @param layer the tuple layer
     * @param sequence the tuple sequence
     * @return a definition carrying the tuple
     */
    @NotNull
    private static Definition ordered(@NotNull final Priority priority,
            @NotNull final Layer layer,
            final long sequence
    ) {
        return Definition.builder(ConfigPath.of("a"), IntegerValue.of(1))
                .priority(priority)
                .layer(layer)
                .build()
                .sequenced(ConfigPath.of("a"), sequence);
    }
}
