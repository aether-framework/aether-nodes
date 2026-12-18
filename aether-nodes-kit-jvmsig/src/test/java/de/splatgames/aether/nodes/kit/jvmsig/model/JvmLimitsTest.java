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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JVM array and parameter-slot limits, including synthetic constructor parameters and receivers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmLimitsTest {

    @Test
    @DisplayName("published JVM limits remain 255")
    void limitsRemainFixed() {
        assertAll(
                () -> assertThat(JvmLimits.MAX_ARRAY_DIMENSIONS).isEqualTo(255),
                () -> assertThat(JvmLimits.MAX_PARAMETER_SLOTS).isEqualTo(255));
    }

    @Test
    @DisplayName("static-capable methods accept 255 descriptor slots")
    void methodSlotBoundaryIsEnforced() {
        final MethodModel.Builder maximalBuilder = MethodModel.builder(PrimitiveType.VOID);
        for (int index = 0; index < 255; index++) {
            maximalBuilder.parameter(PrimitiveType.INT, null);
        }
        final MethodModel maximal = maximalBuilder.build();
        final MethodModel.Builder mixedBuilder = MethodModel.builder(PrimitiveType.VOID);
        for (int index = 0; index < 127; index++) {
            mixedBuilder.parameter(PrimitiveType.LONG, null);
        }
        mixedBuilder.parameter(PrimitiveType.INT, null);
        final MethodModel mixed = mixedBuilder.build();
        final MethodModel.Builder tooWide = MethodModel.builder(PrimitiveType.VOID);
        for (int index = 0; index < 128; index++) {
            tooWide.parameter(PrimitiveType.LONG, null);
        }

        assertAll(
                () -> assertThat(JvmLimits.parameterSlots(maximal, false)).isEqualTo(255),
                () -> assertThat(JvmLimits.parameterSlots(maximal, true)).isEqualTo(256),
                () -> assertThat(JvmLimits.parameterSlots(mixed, false)).isEqualTo(255),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(tooWide::build)
                        .withMessage("parameters need 256 slots, but at most 255 are allowed"));
    }

    @Test
    @DisplayName("plain constructors reserve one slot for this")
    void plainConstructorSlotBoundaryIsEnforced() {
        final MethodModel.Builder maximalBuilder = constructor(ConstructorShape.PLAIN, null);
        for (int index = 0; index < 254; index++) {
            maximalBuilder.parameter(PrimitiveType.INT, null);
        }
        final MethodModel maximal = maximalBuilder.build();
        final MethodModel.Builder tooWide = constructor(ConstructorShape.PLAIN, null);
        for (int index = 0; index < 255; index++) {
            tooWide.parameter(PrimitiveType.INT, null);
        }

        assertAll(
                () -> assertThat(JvmLimits.parameterSlots(maximal, false)).isEqualTo(255),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(tooWide::build)
                        .withMessage("parameters need 256 slots, but at most 255 are allowed"));
    }

    @Test
    @DisplayName("inner constructors reserve slots for this and their enclosing instance")
    void innerConstructorSlotBoundaryIsEnforced() {
        final MethodModel.Builder maximalBuilder = constructor(ConstructorShape.INNER, ClassDesc.of("E"));
        for (int index = 0; index < 253; index++) {
            maximalBuilder.parameter(PrimitiveType.INT, null);
        }
        final MethodModel maximal = maximalBuilder.build();
        final MethodModel.Builder tooManyInts = constructor(ConstructorShape.INNER, ClassDesc.of("E"));
        for (int index = 0; index < 254; index++) {
            tooManyInts.parameter(PrimitiveType.INT, null);
        }
        final MethodModel.Builder tooManyLongs = constructor(ConstructorShape.INNER, ClassDesc.of("E"));
        for (int index = 0; index < 127; index++) {
            tooManyLongs.parameter(PrimitiveType.LONG, null);
        }

        assertAll(
                () -> assertThat(JvmLimits.parameterSlots(maximal, false)).isEqualTo(255),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(tooManyInts::build)
                        .withMessage("parameters need 256 slots, but at most 255 are allowed"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(tooManyLongs::build)
                        .withMessage("parameters need 256 slots, but at most 255 are allowed"));
    }

    @Test
    @DisplayName("enum constructors count name, ordinal, and this even when javac misses the limit")
    void enumConstructorSlotBoundaryIsEnforced() {
        final MethodModel.Builder maximalBuilder = constructor(ConstructorShape.ENUM, null);
        for (int index = 0; index < 126; index++) {
            maximalBuilder.parameter(PrimitiveType.LONG, null);
        }
        final MethodModel maximal = maximalBuilder.build();
        final MethodModel.Builder tooWide = constructor(ConstructorShape.ENUM, null);
        for (int index = 0; index < 126; index++) {
            tooWide.parameter(PrimitiveType.LONG, null);
        }
        tooWide.parameter(PrimitiveType.INT, null);

        assertAll(
                () -> assertThat(JvmLimits.parameterSlots(maximal, false)).isEqualTo(255),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(tooWide::build)
                        .withMessage("parameters need 256 slots, but at most 255 are allowed"));
    }

    /**
     * Starts a void-returning constructor builder for slot-boundary tests.
     *
     * @param shape the constructor shape
     * @param outer the enclosing instance class for an inner constructor
     * @return a new constructor builder
     */
    @NotNull
    private static MethodModel.Builder constructor(@NotNull final ConstructorShape shape,
            @Nullable final ClassDesc outer) {
        return MethodModel.builder(PrimitiveType.VOID).constructor(shape, outer);
    }
}
