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

package de.splatgames.aether.nodes.preprocess.include;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Freezes the include-failure constant set and order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeFailureTest {

    @Test
    @DisplayName("include failures remain the closed documented set")
    void hasClosedSet() {
        assertThat(IncludeFailure.values())
                .extracting(Enum::name)
                .containsExactly(
                        "NOT_FOUND",
                        "DENIED",
                        "INVALID_REQUEST",
                        "LOAD_FAILED",
                        "CYCLE",
                        "DEPTH_EXCEEDED",
                        "SOURCE_LIMIT");
    }
}
