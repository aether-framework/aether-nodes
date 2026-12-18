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

package de.splatgames.aether.nodes.driver.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.driver.DriverCodes;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cache diagnostic bindings and locationless messages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheDiagnosticsTest {

    @Test
    @DisplayName("an unusable cache warning binds path and reason")
    void bindsUnusableCache() {
        final Diagnostic diagnostic = CacheDiagnostics.unusableCache(
                ".aether-nodes/cache", "permission denied");
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(DriverCodes.UNUSABLE_BUILD_CACHE),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "build cache .aether-nodes/cache is unusable (permission denied); continuing without cache"),
                () -> assertThat(diagnostic.labels()).isEmpty());
    }

    @Test
    @DisplayName("a corrupt result warning binds unit and detail")
    void bindsCorruptResult() {
        final Diagnostic diagnostic = CacheDiagnostics.corruptResult(
                UnitId.parse("src:main.calc"), "missing result manifest");
        assertAll(
                () -> assertThat(diagnostic.code()).isSameAs(DriverCodes.CORRUPT_CACHE_ENTRY),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(
                        "cached result of src:main.calc was corrupt and has been rebuilt: missing result manifest"),
                () -> assertThat(diagnostic.labels()).isEmpty());
    }

    @Test
    @DisplayName("cache diagnostic factories reject null arguments")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheDiagnostics.unusableCache(null, "reason"))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheDiagnostics.unusableCache("cache", null))
                        .withMessage("reason"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheDiagnostics.corruptResult(null, "detail"))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CacheDiagnostics.corruptResult(UnitId.parse("src:a"), null))
                        .withMessage("detail"));
    }
}
