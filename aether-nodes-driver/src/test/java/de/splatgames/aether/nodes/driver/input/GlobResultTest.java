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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the exclusive glob-compilation result invariant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GlobResultTest {

    @Test
    @DisplayName("exactly one of glob and problem must be present")
    void enforcesExclusiveComponents() {
        final Glob glob = Objects.requireNonNull(Glob.compile("*").glob(), "glob");
        final Diagnostic problem = Objects.requireNonNull(Glob.compile("").problem(), "problem");
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GlobResult(null, null))
                        .withMessage("exactly one of glob and problem must be present"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new GlobResult(glob, problem))
                        .withMessage("exactly one of glob and problem must be present"));
    }

    @Test
    @DisplayName("isValid follows presence of a compiled glob")
    void reportsValidity() {
        assertAll(
                () -> assertThat(Glob.compile("*").isValid()).isTrue(),
                () -> assertThat(Glob.compile("").isValid()).isFalse());
    }
}
