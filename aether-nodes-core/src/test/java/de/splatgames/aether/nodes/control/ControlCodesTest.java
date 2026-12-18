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

package de.splatgames.aether.nodes.control;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable control-code metadata, templates, arguments and packaged explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ControlCodesTest {

    @Test
    @DisplayName("control code declarations satisfy framework metadata rules")
    void declarationsSatisfyFrameworkRules() {
        assertThat(ControlCodes.values()).containsExactly(
                ControlCodes.STEP_LIMIT_EXCEEDED,
                ControlCodes.DEPTH_LIMIT_EXCEEDED,
                ControlCodes.SIZE_LIMIT_EXCEEDED,
                ControlCodes.TIME_LIMIT_EXCEEDED);
        assertThat(ControlCodes.values()).extracting(ControlCodes::id)
                .containsExactly("AN0600", "AN0601", "AN0602", "AN0603");

        for (final ControlCodes code : ControlCodes.values()) {
            final CodeRange range = CodeSpace.FRAMEWORK.rangeOf(code);
            assertAll(
                    () -> assertThat(code.toString()).isEqualTo(code.id()),
                    () -> assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK),
                    () -> assertThat(code.defaultSeverity()).isSameAs(Severity.ERROR),
                    () -> assertThat(code.summary()).isNotBlank().hasSizeLessThanOrEqualTo(120),
                    () -> assertThat(Character.isLowerCase(code.summary().charAt(0))).isTrue(),
                    () -> assertThat(code.summary()).doesNotEndWith(".").doesNotContain("illegal"),
                    () -> assertThat(code.lint()).isNull(),
                    () -> assertThat(code.retired()).isFalse(),
                    () -> assertThat(CodeSpace.FRAMEWORK.accepts(code.id())).isTrue(),
                    () -> assertThat(range).isNotNull(),
                    () -> assertThat(range.category()).isEqualTo("control budgets, runtime"));
        }
    }

    @Test
    @DisplayName("control code templates retain exact patterns and parameter order")
    void templatesRetainPatternsAndParameters() {
        assertAll(
                () -> assertThat(ControlCodes.STEP_LIMIT_EXCEEDED.template().pattern())
                        .isEqualTo("step limit of {limit} exceeded{label}"),
                () -> assertThat(ControlCodes.STEP_LIMIT_EXCEEDED.template().parameterNames())
                        .isEqualTo(List.of("limit", "label")),
                () -> assertThat(ControlCodes.DEPTH_LIMIT_EXCEEDED.template().pattern())
                        .isEqualTo("nesting depth limit of {limit} exceeded{label}"),
                () -> assertThat(ControlCodes.DEPTH_LIMIT_EXCEEDED.template().parameterNames())
                        .isEqualTo(List.of("limit", "label")),
                () -> assertThat(ControlCodes.SIZE_LIMIT_EXCEEDED.template().pattern())
                        .isEqualTo("size limit of {limit} units exceeded{label}"),
                () -> assertThat(ControlCodes.SIZE_LIMIT_EXCEEDED.template().parameterNames())
                        .isEqualTo(List.of("limit", "label")),
                () -> assertThat(ControlCodes.TIME_LIMIT_EXCEEDED.template().pattern())
                        .isEqualTo("time limit of {limit} ms exceeded{label}"),
                () -> assertThat(ControlCodes.TIME_LIMIT_EXCEEDED.template().parameterNames())
                        .isEqualTo(List.of("limit", "label")));
    }

    @Test
    @DisplayName("each budget dimension maps to its dedicated code")
    void mapsEachDimensionToItsCode() {
        assertAll(
                () -> assertThat(ControlCodes.of(BudgetDimension.STEPS))
                        .isSameAs(ControlCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThat(ControlCodes.of(BudgetDimension.DEPTH))
                        .isSameAs(ControlCodes.DEPTH_LIMIT_EXCEEDED),
                () -> assertThat(ControlCodes.of(BudgetDimension.SIZE))
                        .isSameAs(ControlCodes.SIZE_LIMIT_EXCEEDED),
                () -> assertThat(ControlCodes.of(BudgetDimension.TIME))
                        .isSameAs(ControlCodes.TIME_LIMIT_EXCEEDED));
    }

    @Test
    @DisplayName("dimension lookup rejects null by parameter name")
    void dimensionLookupRejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> ControlCodes.of(null)).withMessage("dimension");
    }

    @Test
    @DisplayName("arguments bind the configured maximum and non-blank label")
    void argumentsBindLimitAndLabel() {
        final BudgetExceededException exception =
                new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
        final List<Arg> arguments = ControlCodes.arguments(exception);

        assertAll(
                () -> assertThat(arguments).isEqualTo(List.of(
                        Arg.number("limit", 1_024L), Arg.text("label", " in expansion"))),
                () -> assertThat(ControlCodes.STEP_LIMIT_EXCEEDED.template()
                        .bind(arguments.toArray(new Arg[0])).toPlainString())
                        .isEqualTo("step limit of 1024 exceeded in expansion"));
    }

    @Test
    @DisplayName("null empty and whitespace labels produce no diagnostic suffix")
    void blankLabelsProduceNoSuffix() {
        for (final String label : new String[]{null, "", "   "}) {
            final BudgetExceededException exception =
                    new BudgetExceededException(BudgetDimension.STEPS, 1_024L, label);
            final List<Arg> arguments = ControlCodes.arguments(exception);

            assertAll(
                    () -> assertThat(arguments.get(1)).isEqualTo(Arg.text("label", "")),
                    () -> assertThat(ControlCodes.STEP_LIMIT_EXCEEDED.template()
                            .bind(arguments.toArray(new Arg[0])).toPlainString())
                            .isEqualTo("step limit of 1024 exceeded"));
        }
    }

    @Test
    @DisplayName("arguments render each dimension in its documented unit")
    void argumentsRenderEveryDimension() {
        assertAll(
                () -> assertThat(render(BudgetDimension.DEPTH, 2L))
                        .isEqualTo("nesting depth limit of 2 exceeded"),
                () -> assertThat(render(BudgetDimension.SIZE, 4_096L))
                        .isEqualTo("size limit of 4096 units exceeded"),
                () -> assertThat(render(BudgetDimension.TIME, 2_000L))
                        .isEqualTo("time limit of 2000 ms exceeded"));
    }

    @Test
    @DisplayName("arguments reject a null exception by parameter name")
    void argumentsRejectNull() {
        assertThatNullPointerException().isThrownBy(() -> ControlCodes.arguments(null)).withMessage("exception");
    }

    @Test
    @DisplayName("argument lists are independent unmodifiable values")
    void argumentListsAreIndependentAndUnmodifiable() {
        final BudgetExceededException exception =
                new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
        final List<Arg> first = ControlCodes.arguments(exception);
        final List<Arg> second = ControlCodes.arguments(exception);

        assertAll(
                () -> assertThat(first).isEqualTo(second).isNotSameAs(second),
                () -> assertThatThrownBy(() -> first.add(Arg.text("extra", "value")))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("numeric arguments preserve zero and the maximum long without grouping")
    void argumentsPreserveNumericExtremes() {
        assertAll(
                () -> assertThat(render(BudgetDimension.STEPS, 0L))
                        .isEqualTo("step limit of 0 exceeded"),
                () -> assertThat(render(BudgetDimension.STEPS, Long.MAX_VALUE))
                        .isEqualTo("step limit of 9223372036854775807 exceeded"));
    }

    @Test
    @DisplayName("a code registry resolves ids case-insensitively and rejects reserved ids")
    void registryRoundTripsDeclaredIds() {
        final CodeRegistry registry = CodeRegistry.builder().addEnum(ControlCodes.class).build();

        for (final ControlCodes code : ControlCodes.values()) {
            assertAll(
                    () -> assertThat(registry.find(code.id())).isSameAs(code),
                    () -> assertThat(registry.find(code.id().toLowerCase(java.util.Locale.ROOT))).isSameAs(code));
        }
        assertThat(registry.find("AN0619")).isNull();
    }

    @Test
    @DisplayName("control code explanations are strict bounded UTF-8 Markdown resources")
    void explanationsAreWellFormedResources() throws IOException {
        for (final ControlCodes code : ControlCodes.values()) {
            final String expectedPrefix = "# " + code.id() + "\n\n";
            final String explanation = CodeSpace.FRAMEWORK.explanation(code);
            final byte[] bytes = resourceBytes(code);

            assertAll(
                    () -> assertThat(explanation).isNotNull().startsWith(expectedPrefix),
                    () -> assertThat(bytes).hasSizeLessThan(65_536),
                    () -> assertThat(bytes.length < 3
                            || bytes[0] != (byte) 0xEF
                            || bytes[1] != (byte) 0xBB
                            || bytes[2] != (byte) 0xBF).isTrue(),
                    () -> assertThat(bytes).doesNotContain((byte) '\r'),
                    () -> assertThat(bytes[bytes.length - 1]).isEqualTo((byte) '\n'),
                    () -> assertThat(new String(bytes, StandardCharsets.UTF_8)).isEqualTo(explanation));
        }
    }

    @Test
    @DisplayName("numeric limit explanations do not claim unsupported removal")
    void numericLimitExplanationsDoNotClaimUnsupportedRemoval() {
        assertAll(
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ControlCodes.DEPTH_LIMIT_EXCEEDED))
                        .doesNotContain("remove the limit", "BudgetLimits.UNLIMITED"),
                () -> assertThat(CodeSpace.FRAMEWORK.explanation(ControlCodes.SIZE_LIMIT_EXCEEDED))
                        .doesNotContain("remove the limit", "BudgetLimits.UNLIMITED"));
    }

    /**
     * Binds one unlabeled budget exception into its matching template.
     *
     * @param dimension the exhausted dimension
     * @param limit the configured maximum
     * @return the plain diagnostic message
     */
    @NotNull
    private static String render(@NotNull final BudgetDimension dimension, final long limit) {
        final BudgetExceededException exception = new BudgetExceededException(dimension, limit, null);
        return ControlCodes.of(dimension).template()
                .bind(ControlCodes.arguments(exception).toArray(new Arg[0])).toPlainString();
    }

    /**
     * Reads the raw class-path bytes for one explanation.
     *
     * @param code the code naming the resource
     * @return all resource bytes
     * @throws IOException if the packaged resource cannot be read
     * @throws AssertionError if the resource is absent
     */
    @NotNull
    private static byte[] resourceBytes(@NotNull final ControlCodes code) throws IOException {
        final String path = "/META-INF/aether-nodes/explain/AN/" + code.id() + ".md";
        try (InputStream input = ControlCodes.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new AssertionError("missing explanation resource " + path);
            }
            return input.readAllBytes();
        }
    }
}
