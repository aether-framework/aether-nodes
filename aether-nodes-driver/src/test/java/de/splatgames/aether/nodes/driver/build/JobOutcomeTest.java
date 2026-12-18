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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed job-outcome values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JobOutcomeTest {

    @Test
    @DisplayName("failed outcomes retain their error proof")
    void retainsProof() {
        final ErrorReported proof = Diagnostics.create().error("failed");
        final JobOutcome.Failed failed = new JobOutcome.Failed(proof);

        assertAll(
                () -> assertThat(new JobOutcome.Succeeded()).isEqualTo(new JobOutcome.Succeeded()),
                () -> assertThat(failed.proof()).isSameAs(proof),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new JobOutcome.Failed(null))
                        .withMessage("proof"));
    }
}
