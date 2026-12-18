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

package de.splatgames.aether.nodes.jvm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.MethodTypeDesc;
import java.util.HashSet;
import java.util.Set;

import static java.lang.constant.ConstantDescs.CD_int;
import static java.lang.constant.ConstantDescs.CD_long;
import static java.lang.constant.ConstantDescs.CD_void;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies method metrics, validation and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MethodMetricsTest {

    @Test
    @DisplayName("metrics expose the descriptor display and bounded summary")
    void displaysMetrics() {
        final MethodMetrics metrics = new MethodMetrics(
                "answer", MethodTypeDesc.of(CD_int), 3, 1, 0);
        final MethodMetrics longName = new MethodMetrics(
                "m".repeat(1_000), MethodTypeDesc.of(CD_int), 3, 1, 0);

        assertAll(
                () -> assertThat(metrics.name()).isEqualTo("answer"),
                () -> assertThat(metrics.type()).isEqualTo(MethodTypeDesc.of(CD_int)),
                () -> assertThat(metrics.codeLength()).isEqualTo(3),
                () -> assertThat(metrics.maxStack()).isEqualTo(1),
                () -> assertThat(metrics.maxLocals()).isZero(),
                () -> assertThat(metrics.display()).isEqualTo("answer()int"),
                () -> assertThat(metrics).hasToString("answer()int[code=3, stack=1, locals=0]"),
                () -> assertThat(longName.toString())
                        .hasSizeLessThanOrEqualTo(200)
                        .contains("...")
                        .endsWith("[code=3, stack=1, locals=0]"));
    }

    @Test
    @DisplayName("metrics accept exact class-file boundaries")
    void acceptsBoundaries() {
        assertAll(
                () -> assertThat(new MethodMetrics("m", MethodTypeDesc.of(CD_void), 1, 0, 0).codeLength())
                        .isEqualTo(1),
                () -> assertThat(new MethodMetrics(
                                "m", MethodTypeDesc.of(CD_void), 65_535, 65_535, 65_535).codeLength())
                        .isEqualTo(65_535));
    }

    @Test
    @DisplayName("metrics reject null, empty and out-of-range values")
    void rejectsInvalidValues() {
        final MethodTypeDesc type = MethodTypeDesc.of(CD_void);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new MethodMetrics(null, type, 1, 0, 0))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> new MethodMetrics("m", null, 1, 0, 0))
                        .withMessage("type"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("", type, 1, 0, 0))
                        .withMessage("name must not be empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 0, 0, 0))
                        .withMessage("codeLength must be in [1, 65535]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 65_536, 0, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 1, -1, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 1, 65_536, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 1, 0, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new MethodMetrics("m", type, 1, 0, 65_536)));
    }

    @Test
    @DisplayName("descriptor-string hashing is deterministic and separates coincident metrics")
    void hashesDeterministicallyAndApart() {
        final MethodMetrics literal = new MethodMetrics(
                "answer", MethodTypeDesc.of(CD_int, CD_long), 3, 2, 2);
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new MethodMetrics("m" + index, MethodTypeDesc.of(CD_void), 1, 0, 0).hashCode());
        }

        assertAll(
                () -> assertThat(hashes).hasSize(1_000),
                () -> assertThat(literal.hashCode()).isEqualTo(-39_121_121));
    }
}
