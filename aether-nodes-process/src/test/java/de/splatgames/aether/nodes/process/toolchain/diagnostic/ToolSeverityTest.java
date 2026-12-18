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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable tool-severity vocabulary and failure classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolSeverityTest {

    @Test
    @DisplayName("keeps the declared severity order")
    void keepsDeclaredOrder() {
        assertThat(ToolSeverity.values()).containsExactly(
                ToolSeverity.FATAL,
                ToolSeverity.ERROR,
                ToolSeverity.WARNING,
                ToolSeverity.NOTE,
                ToolSeverity.ICE);
    }

    @Test
    @DisplayName("classifies fatal, error and ICE messages as failures")
    void classifiesFailures() {
        assertThat(ToolSeverity.FATAL.isFailure()).isTrue();
        assertThat(ToolSeverity.ERROR.isFailure()).isTrue();
        assertThat(ToolSeverity.ICE.isFailure()).isTrue();
        assertThat(ToolSeverity.WARNING.isFailure()).isFalse();
        assertThat(ToolSeverity.NOTE.isFailure()).isFalse();
    }
}
