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

package de.splatgames.aether.nodes.analysis.unify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies inference-variable value semantics and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InferenceVarTest {

    @Test
    @DisplayName("a variable rejects a negative index")
    void rejectsNegativeIndex() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new InferenceVar(-1))
                .withMessage("index must not be negative: -1");
    }

    @Test
    @DisplayName("variables compare, hash and render by index")
    void comparesHashesAndRendersByIndex() {
        final InferenceVar three = new InferenceVar(3);
        final InferenceVar otherThree = new InferenceVar(3);
        final InferenceVar four = new InferenceVar(4);

        assertAll(
                () -> assertThat(three).isEqualTo(otherThree).isNotEqualTo(four),
                () -> assertThat(three.hashCode()).isEqualTo(3).isNotEqualTo(four.hashCode()),
                () -> assertThat(three).hasToString("?3"));
    }
}
