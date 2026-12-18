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

package de.splatgames.aether.nodes.driver;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies driver process statuses and their semantic precedence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExitCodeTest {

    @Test
    @DisplayName("exit codes use the documented process statuses")
    void exposesProcessStatuses() {
        assertAll(
                () -> assertThat(ExitCode.SUCCESS.code()).isZero(),
                () -> assertThat(ExitCode.COMPILATION_FAILED.code()).isEqualTo(1),
                () -> assertThat(ExitCode.USAGE.code()).isEqualTo(2),
                () -> assertThat(ExitCode.ENVIRONMENT.code()).isEqualTo(3),
                () -> assertThat(ExitCode.INTERNAL_ERROR.code()).isEqualTo(4),
                () -> assertThat(ExitCode.CANCELLED.code()).isEqualTo(130));
    }

    @Test
    @DisplayName("worst follows the full semantic precedence table")
    void combinesEveryPairBySemanticPrecedence() {
        final ExitCode[] values = {
            ExitCode.SUCCESS,
            ExitCode.COMPILATION_FAILED,
            ExitCode.USAGE,
            ExitCode.ENVIRONMENT,
            ExitCode.INTERNAL_ERROR,
            ExitCode.CANCELLED
        };
        final ExitCode[][] expected = {
            {ExitCode.SUCCESS, ExitCode.COMPILATION_FAILED, ExitCode.USAGE, ExitCode.ENVIRONMENT,
                ExitCode.INTERNAL_ERROR, ExitCode.CANCELLED},
            {ExitCode.COMPILATION_FAILED, ExitCode.COMPILATION_FAILED, ExitCode.USAGE, ExitCode.ENVIRONMENT,
                ExitCode.INTERNAL_ERROR, ExitCode.CANCELLED},
            {ExitCode.USAGE, ExitCode.USAGE, ExitCode.USAGE, ExitCode.ENVIRONMENT,
                ExitCode.INTERNAL_ERROR, ExitCode.CANCELLED},
            {ExitCode.ENVIRONMENT, ExitCode.ENVIRONMENT, ExitCode.ENVIRONMENT, ExitCode.ENVIRONMENT,
                ExitCode.INTERNAL_ERROR, ExitCode.ENVIRONMENT},
            {ExitCode.INTERNAL_ERROR, ExitCode.INTERNAL_ERROR, ExitCode.INTERNAL_ERROR, ExitCode.INTERNAL_ERROR,
                ExitCode.INTERNAL_ERROR, ExitCode.INTERNAL_ERROR},
            {ExitCode.CANCELLED, ExitCode.CANCELLED, ExitCode.CANCELLED, ExitCode.ENVIRONMENT,
                ExitCode.INTERNAL_ERROR, ExitCode.CANCELLED}
        };
        for (int left = 0; left < values.length; left++) {
            for (int right = 0; right < values.length; right++) {
                assertThat(values[left].worst(values[right])).isSameAs(expected[left][right]);
            }
        }
    }

    @Test
    @DisplayName("worst is commutative and idempotent")
    void isCommutativeAndIdempotent() {
        for (final ExitCode left : ExitCode.values()) {
            assertThat(left.worst(left)).isSameAs(left);
            for (final ExitCode right : ExitCode.values()) {
                assertThat(left.worst(right)).isSameAs(right.worst(left));
            }
        }
    }

    @Test
    @DisplayName("worst rejects a null status")
    void rejectsNullStatus() {
        assertThatNullPointerException()
                .isThrownBy(() -> ExitCode.SUCCESS.worst(null))
                .withMessage("other");
    }
}
