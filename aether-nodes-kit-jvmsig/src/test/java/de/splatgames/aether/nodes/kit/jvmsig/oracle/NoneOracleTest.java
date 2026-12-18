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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the no-knowledge oracle singleton.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NoneOracleTest {

    @Test
    @DisplayName("every valid name receives an unknown answer for that exact name")
    void everyNameIsUnknown() {
        assertThat(ClassOracle.none().lookup("sample/Missing"))
                .isEqualTo(ClassInfo.unknown("sample/Missing"));
    }

    @Test
    @DisplayName("malformed names are rejected before an answer is created")
    void rejectsMalformedNames() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClassOracle.none().lookup("java.lang.String"))
                .withMessage("class internal name must not contain '.': java.lang.String");
    }

    @Test
    @DisplayName("the factory returns one instance with a stable rendering")
    void singletonAndRenderingAreStable() {
        assertThat(ClassOracle.none()).isSameAs(ClassOracle.none()).hasToString("ClassOracle.none()");
    }
}
