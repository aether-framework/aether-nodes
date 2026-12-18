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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies built-in type descriptions, exact checks, composition, bounds, and safe suggestions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueTypesTest {

    /**
     * User layer for resolved test values.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("scalar descriptions and checks do not coerce values")
    void checksExactScalarKinds() {
        assertAll(
                () -> assertThat(ValueTypes.any().describe()).isEqualTo("any value"),
                () -> assertThat(ValueTypes.string().describe()).isEqualTo("string"),
                () -> assertThat(ValueTypes.bool().describe()).isEqualTo("boolean"),
                () -> assertThat(ValueTypes.integer().describe()).isEqualTo("integer"),
                () -> assertThat(ValueTypes.floating().describe()).isEqualTo("float"),
                () -> assertThat(validate(ValueTypes.integer(), IntegerValue.of(80)).diagnostics()).isEmpty(),
                () -> assertThat(validate(ValueTypes.integer(), StringValue.of("80")).diagnostics().codeIds())
                        .containsExactly("AN1042"),
                () -> assertThat(validate(ValueTypes.floating(), IntegerValue.of(1)).diagnostics().get(0)
                        .message().toPlainString()).isEqualTo("`x` expects float, found integer"));
    }

    @Test
    @DisplayName("integer ranges include both bounds and report the actual value")
    void checksInclusiveIntegerRanges() {
        final ValueType range = ValueTypes.integer(-5, -1);
        final ValidationResult below = validate(range, IntegerValue.of(-6));

        assertAll(
                () -> assertThat(range.describe()).isEqualTo("integer in -5..-1"),
                () -> assertThat(validate(range, IntegerValue.of(-5)).diagnostics()).isEmpty(),
                () -> assertThat(validate(range, IntegerValue.of(-1)).diagnostics()).isEmpty(),
                () -> assertThat(below.diagnostics().codeIds()).containsExactly("AN1043"),
                () -> assertThat(below.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` is -6, outside the range -5..-1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ValueTypes.integer(5, 4))
                        .withMessage("minimum 5 is greater than maximum 4"));
    }

    @Test
    @DisplayName("finite choices preserve original spelling and use ASCII case folding")
    void checksFiniteChoices() {
        final ValueType exact = ValueTypes.oneOf("debug", "info");
        final ValueType folded = ValueTypes.oneOfIgnoringCase("info");
        final ValidationResult rejected = validate(folded, StringValue.of("İNFO"));

        assertAll(
                () -> assertThat(exact.describe()).isEqualTo("one of \"debug\", \"info\""),
                () -> assertThat(folded.describe()).isEqualTo("one of \"info\" (ignoring ASCII case)"),
                () -> assertThat(validate(folded, StringValue.of("INFO")).diagnostics()).isEmpty(),
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1044"),
                () -> assertThat(rejected.diagnostics().get(0).suggestions()).isEmpty(),
                () -> assertThat(rejected.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` must be one of \"info\""));
    }

    @Test
    @DisplayName("choice suggestions replace trusted value spans and help without one")
    void suggestsClosestChoiceAtTrustedValueSpans() {
        final Span site = Span.of(0, 10, 14);
        final Definition definition = Definition.builder(ConfigPath.of("x"), StringValue.of("inof"))
                .layer(USER)
                .site(site)
                .valueSite(site)
                .build();
        final ConfigSchema schema = ConfigSchema.builder()
                .key("x", ValueTypes.oneOf("debug", "info"))
                .build();
        final ValidationResult anchored = schema.validate(resolve(definition));
        final ValidationResult unanchored = validate(
                ValueTypes.oneOf("debug", "info"), StringValue.of("inof"));

        assertAll(
                () -> assertThat(anchored.diagnostics().get(0).suggestions()).hasSize(1),
                () -> assertThat(anchored.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().span()).isEqualTo(site),
                () -> assertThat(anchored.diagnostics().get(0).suggestions().getFirst()
                        .edits().getFirst().replacement()).isEqualTo("info"),
                () -> assertThat(unanchored.diagnostics().get(0).suggestions()).isEmpty(),
                () -> assertThat(unanchored.diagnostics().get(0).notes().getFirst()
                        .message().toPlainString()).isEqualTo("did you mean `info`?"));
    }

    @Test
    @DisplayName("bounded lists report their size and every invalid element")
    void validatesListSizeAndElements() {
        final ListValue value = ListValue.of(
                IntegerValue.of(1), IntegerValue.of(2), IntegerValue.of(3),
                StringValue.of("four"), IntegerValue.of(5));
        final ValidationResult result = validate(ValueTypes.list(ValueTypes.integer(), 1, 3), value);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1047", "AN1042"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` has 5 elements, expected 1..3"),
                () -> assertThat(result.diagnostics().get(1).message().toPlainString())
                        .isEqualTo("`x[3]` expects integer, found string"),
                () -> assertThat(ValueTypes.list(ValueTypes.integer()).describe())
                        .isEqualTo("list of integer"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ValueTypes.list(ValueTypes.any(), -1, 1))
                        .withMessage("minimum list size must be non-negative, got -1"));
    }

    @Test
    @DisplayName("table and any-of types isolate failed alternative diagnostics")
    void validatesTablesAndAlternatives() {
        final TableSchema table = TableSchema.builder()
                .key("enabled", ValueTypes.bool(), KeyOption.required())
                .build();
        final ValueType alternative = ValueTypes.anyOf(ValueTypes.integer(), ValueTypes.string());
        final ValidationResult tableFailure = validate(ValueTypes.table(table), TableValue.builder().build());
        final ValidationResult accepted = validate(alternative, StringValue.of("yes"));
        final ValidationResult rejected = validate(alternative, BooleanValue.of(true));

        assertAll(
                () -> assertThat(ValueTypes.table(table).describe()).isEqualTo("table"),
                () -> assertThat(alternative.describe()).isEqualTo("integer or string"),
                () -> assertThat(tableFailure.diagnostics().codeIds()).containsExactly("AN1041"),
                () -> assertThat(accepted.diagnostics()).isEmpty(),
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(rejected.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` expects integer or string, found boolean"));
    }

    @Test
    @DisplayName("any-of discards failed diagnostics and commits warnings from its accepted branch")
    void isolatesAnyOfAlternativeDiagnostics() {
        final ValueType rangeOrString = ValueTypes.anyOf(
                ValueTypes.integer(1, 10), ValueTypes.string());
        final ValidationResult rejected = validate(rangeOrString, IntegerValue.of(20));
        final TableSchema nested = TableSchema.builder()
                .key("old", ValueTypes.integer(), KeyOption.deprecated("new"))
                .build();
        final ValueType tableOrString = ValueTypes.anyOf(ValueTypes.table(nested), ValueTypes.string());
        final ListValue list = ListValue.of(TableValue.builder().put("old", IntegerValue.of(1)).build());
        final ValidationResult warned = validate(ValueTypes.list(tableOrString), list);
        final TableSchema failingTable = TableSchema.builder()
                .key("old", ValueTypes.integer(), KeyOption.deprecated("new"))
                .key("missing", ValueTypes.string(), KeyOption.required())
                .build();
        final ValueType fallbackTables = ValueTypes.anyOf(
                ValueTypes.table(failingTable), ValueTypes.table(nested));
        final ValidationResult fallbackWarning = validate(
                ValueTypes.list(fallbackTables), list);
        final TableSchema required = TableSchema.builder()
                .key("name", ValueTypes.string(), KeyOption.required())
                .build();
        final ConfigSchema optionalUnion = ConfigSchema.builder()
                .key("value", ValueTypes.anyOf(ValueTypes.table(required), ValueTypes.string()))
                .build();

        assertAll(
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(rejected.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` expects integer in 1..10 or string, found integer"),
                () -> assertThat(warned.diagnostics().codeIds()).containsExactly("AN1046"),
                () -> assertThat(warned.hasErrors()).isFalse(),
                () -> assertThat(fallbackWarning.diagnostics().codeIds()).containsExactly("AN1046"),
                () -> assertThat(optionalUnion.validate(ResolvedConfig.empty()).diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("factories reject empty duplicate null and inverted arguments")
    void rejectsInvalidFactoryArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(ValueTypes::oneOf)
                        .withMessage("at least one choice is required"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ValueTypes.oneOf("a", "a"))
                        .withMessage("duplicate choice \"a\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ValueTypes.oneOfIgnoringCase("Info", "INFO"))
                        .withMessage("duplicate choice \"INFO\""),
                () -> assertThatIllegalArgumentException().isThrownBy(ValueTypes::anyOf)
                        .withMessage("at least one value type alternative is required"),
                () -> assertThatNullPointerException().isThrownBy(() -> ValueTypes.list(null))
                        .withMessage("element"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ValueTypes.oneOf("a", null))
                        .withMessage("choices[1]"));
    }

    @Test
    @DisplayName("description lists are bounded and schema nesting stops at 64")
    void boundsDescriptionsAndDepth() {
        final String[] sixteen = choices(16);
        final String[] seventeen = choices(17);
        ValueType nested = ValueTypes.integer();
        for (int index = 0; index < 63; index++) {
            nested = ValueTypes.list(nested);
        }
        final ValueType maximum = nested;
        ValueType duplicatedAlternatives = ValueTypes.integer();
        for (int index = 0; index < 12; index++) {
            duplicatedAlternatives = ValueTypes.anyOf(duplicatedAlternatives, duplicatedAlternatives);
        }
        final ValueType boundedAlternatives = duplicatedAlternatives;

        assertAll(
                () -> assertThat(ValueTypes.oneOf(sixteen).describe()).doesNotContain("more"),
                () -> assertThat(ValueTypes.oneOf(seventeen).describe()).endsWith(", and 1 more"),
                () -> assertThat(maximum.describe()).startsWith("list of list of"),
                () -> assertThat(boundedAlternatives.describe()).hasSizeLessThanOrEqualTo(1_024),
                () -> assertThat(boundedAlternatives.toString()).hasSizeLessThanOrEqualTo(1_024),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ValueTypes.list(maximum))
                        .withMessage("schema nesting exceeds 64 levels"));
    }

    /**
     * Validates one value at the shared test key.
     *
     * @param type expected type
     * @param value resolved value
     * @return validation result
     */
    @NotNull
    private static ValidationResult validate(@NotNull final ValueType type,
            @NotNull final ConfigValue value
    ) {
        final ConfigSchema schema = ConfigSchema.builder().key("x", type).build();
        final ResolvedConfig config = LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), value, null)
                .build()
                .resolve()
                .configOrThrow();
        return schema.validate(config);
    }

    /**
     * Resolves one complete definition.
     *
     * @param definition source definition
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig resolve(@NotNull final Definition definition) {
        return LayeredConfig.builder().define(definition).build().resolve().configOrThrow();
    }

    /**
     * Creates numbered choice strings.
     *
     * @param count choice count
     * @return copied array from {@code c0} onward
     */
    @NotNull
    private static String[] choices(final int count) {
        final List<String> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add("c" + index);
        }
        return result.toArray(String[]::new);
    }
}
