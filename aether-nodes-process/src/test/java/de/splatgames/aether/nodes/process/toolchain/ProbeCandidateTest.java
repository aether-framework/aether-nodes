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

package de.splatgames.aether.nodes.process.toolchain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests discovery-candidate values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ProbeCandidate")
class ProbeCandidateTest {

    @Test
    @DisplayName("components define structural equality")
    void hasStructuralEquality() {
        final ProbeCandidate first = new ProbeCandidate(Path.of("/tool"), "PATH", true, "version 1.2.3");
        final ProbeCandidate second = new ProbeCandidate(Path.of("/tool"), "PATH", true, "version 1.2.3");

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    @DisplayName("constructor rejects absent components")
    void rejectsNullComponents() {
        assertThatNullPointerException()
                .isThrownBy(() -> new ProbeCandidate(null, "PATH", false, "not found"));
        assertThatNullPointerException()
                .isThrownBy(() -> new ProbeCandidate(Path.of("x"), null, false, "not found"));
        assertThatNullPointerException()
                .isThrownBy(() -> new ProbeCandidate(Path.of("x"), "PATH", false, null));
    }

    @Test
    @DisplayName("constructor rejects empty source and reason")
    void rejectsEmptyText() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ProbeCandidate(Path.of("x"), "", false, "not found"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ProbeCandidate(Path.of("x"), "PATH", false, ""));
    }
}
