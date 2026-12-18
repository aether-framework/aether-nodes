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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable emission-failure classifications and code mappings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitFailureTest {

    @Test
    @DisplayName("failure kinds preserve their order and diagnostic code")
    void mapsFailuresToCodes() {
        assertAll(
                () -> assertThat(JvmEmitFailure.values()).containsExactly(
                        JvmEmitFailure.CODE_TOO_LARGE,
                        JvmEmitFailure.CONSTANT_POOL_OVERFLOW,
                        JvmEmitFailure.FRAME_TOO_LARGE,
                        JvmEmitFailure.LINE_TABLE_OVERFLOW,
                        JvmEmitFailure.LINE_OUT_OF_RANGE,
                        JvmEmitFailure.FOREIGN_UNIT,
                        JvmEmitFailure.UNRESOLVED_TYPE,
                        JvmEmitFailure.VERIFICATION_FAILED,
                        JvmEmitFailure.INVALID_CLASS),
                () -> assertThat(JvmEmitFailure.CODE_TOO_LARGE.code()).isSameAs(JvmCodes.CODE_TOO_LARGE),
                () -> assertThat(JvmEmitFailure.CONSTANT_POOL_OVERFLOW.code())
                        .isSameAs(JvmCodes.CONSTANT_POOL_OVERFLOW),
                () -> assertThat(JvmEmitFailure.FRAME_TOO_LARGE.code()).isSameAs(JvmCodes.FRAME_TOO_LARGE),
                () -> assertThat(JvmEmitFailure.LINE_TABLE_OVERFLOW.code())
                        .isSameAs(JvmCodes.LINE_TABLE_OVERFLOW),
                () -> assertThat(JvmEmitFailure.LINE_OUT_OF_RANGE.code()).isSameAs(JvmCodes.LINE_OUT_OF_RANGE),
                () -> assertThat(JvmEmitFailure.FOREIGN_UNIT.code()).isSameAs(JvmCodes.FOREIGN_UNIT),
                () -> assertThat(JvmEmitFailure.UNRESOLVED_TYPE.code()).isSameAs(JvmCodes.UNRESOLVED_TYPE),
                () -> assertThat(JvmEmitFailure.VERIFICATION_FAILED.code()).isSameAs(JvmCodes.VERIFICATION_FAILED),
                () -> assertThat(JvmEmitFailure.INVALID_CLASS.code()).isSameAs(JvmCodes.INVALID_CLASS));
    }
}
