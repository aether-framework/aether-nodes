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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies call-site path formatting, known-state detection and internal-frame filtering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallSiteTest {

    @Test
    @DisplayName("packagePath uses only the binary class package")
    void packagePaths() {
        assertAll(
                () -> assertThat(new CallSite("a.b.C", "C.java", 1).packagePath()).isEqualTo("a/b"),
                () -> assertThat(new CallSite("a.b.C$D", "C.java", 1).packagePath()).isEqualTo("a/b"),
                () -> assertThat(new CallSite("C", "C.java", 1).packagePath()).isEmpty());
    }

    @Test
    @DisplayName("location renders known package and default-package sources")
    void locations() {
        assertAll(
                () -> assertThat(new CallSite("a.b.C", "C.java", 42).location())
                        .isEqualTo("a/b/C.java:42"),
                () -> assertThat(new CallSite("C", "C.java", 3).location()).isEqualTo("C.java:3"),
                () -> assertThat(new CallSite("a.C", null, 3).location()).isEqualTo("<unknown source>"),
                () -> assertThat(new CallSite("a.C", "C.java", -1).location()).isEqualTo("<unknown source>"));
    }

    @Test
    @DisplayName("isKnown requires both a file name and a positive line")
    void knownState() {
        assertAll(
                () -> assertThat(new CallSite("C", "C.java", 1).isKnown()).isTrue(),
                () -> assertThat(new CallSite("C", null, 1).isKnown()).isFalse(),
                () -> assertThat(new CallSite("C", "C.java", 0).isKnown()).isFalse());
    }

    @Test
    @DisplayName("capture skips every frame in the internal implementation package")
    void captureSkipsInternalFrames() {
        final CallSite captured = captureThroughInternalHelper();

        assertThat(captured.className())
                .doesNotStartWith("de.splatgames.aether.nodes.testkit.internal.");
    }

    @Test
    @DisplayName("the call-site value rejects a null class name")
    void rejectsNullClassName() {
        assertThatNullPointerException()
                .isThrownBy(() -> new CallSite(null, "C.java", 1).location())
                .withMessage("className");
    }

    /**
     * Adds an implementation-package frame that capture must discard.
     *
     * @return the first frame after all internal frames
     */
    @NotNull
    private static CallSite captureThroughInternalHelper() {
        return CallSite.capture();
    }
}
