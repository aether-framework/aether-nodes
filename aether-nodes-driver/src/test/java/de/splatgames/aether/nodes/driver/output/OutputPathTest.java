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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.input.UnitId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies portable output paths and path transformations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputPathTest {

    @Test
    @DisplayName("factories preserve validated portable paths")
    void createsFromTextAndUnits() {
        final UnitId unit = UnitId.parse("src:a/b.calc");
        assertAll(
                () -> assertThat(OutputPath.of("a/b.calc").value()).isEqualTo("a/b.calc"),
                () -> assertThat(OutputPath.of(unit)).isEqualTo(OutputPath.of("a/b.calc")),
                () -> assertThat(OutputPath.of("a/b.calc").fileName()).isEqualTo("b.calc"),
                () -> assertThat(OutputPath.of("b.calc").fileName()).isEqualTo("b.calc"),
                () -> assertThat(OutputPath.of("a/b.calc").toString()).isEqualTo("a/b.calc"));
    }

    @Test
    @DisplayName("withExtension replaces only the final segment's final extension")
    void replacesExtensions() {
        assertAll(
                () -> assertThat(OutputPath.of("a/b.calc").withExtension(".class").value())
                        .isEqualTo("a/b.class"),
                () -> assertThat(OutputPath.of("a/b").withExtension(".class").value()).isEqualTo("a/b.class"),
                () -> assertThat(OutputPath.of("a/.hidden").withExtension(".x").value()).isEqualTo("a/.hidden.x"),
                () -> assertThat(OutputPath.of("a/b.tar.gz").withExtension(".x").value()).isEqualTo("a/b.tar.x"),
                () -> assertThat(OutputPath.of("a/b.").withExtension(".x").value()).isEqualTo("a/b.x"),
                () -> assertThat(OutputPath.of("a/b.calc").withExtension("").value()).isEqualTo("a/b"),
                () -> assertThat(OutputPath.of("a/.hidden").withExtension("").value()).isEqualTo("a/.hidden"),
                () -> assertThat(OutputPath.of("a/..b").withExtension("").value()).isEqualTo("a/..b"),
                () -> assertThat(OutputPath.of("...").withExtension("").value()).isEqualTo("..."),
                () -> assertThat(OutputPath.of("a/b").withExtension(".tar.gz").value()).isEqualTo("a/b.tar.gz"));
    }

    @Test
    @DisplayName("withExtension rejects malformed extensions")
    void rejectsMalformedExtensions() {
        final String[] invalid = {"class", ".", ".a/b", ".a\\b", ".a\0b"};
        for (final String extension : invalid) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> OutputPath.of("a").withExtension(extension))
                    .withMessageContaining("extension");
        }
    }

    @Test
    @DisplayName("resolve appends a validated multi-segment child")
    void resolvesChildPaths() {
        assertThat(OutputPath.of("classes").resolve("a/B.class").value()).isEqualTo("classes/a/B.class");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> OutputPath.of("classes").resolve("../x"))
                .withMessageContaining("output child");
    }

    @Test
    @DisplayName("invalid paths are rejected by the shared path grammar")
    void rejectsInvalidPaths() {
        final String[] invalid = {
            "", ".", "..", "/a", "a/", "a//b", "a/./b", "a/../b", "a\\b", "a\0b", "a\uD800"
        };
        for (final String path : invalid) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> OutputPath.of(path))
                    .withMessageContaining("output path");
        }
    }

    @Test
    @DisplayName("comparison uses the portable path spelling")
    void comparesByValue() {
        assertAll(
                () -> assertThat(OutputPath.of("a-b").compareTo(OutputPath.of("a/b"))).isNegative(),
                () -> assertThat(OutputPath.of("a").compareTo(OutputPath.of("a"))).isZero(),
                () -> assertThat(OutputPath.of("b").compareTo(OutputPath.of("a"))).isPositive());
    }

    @Test
    @DisplayName("reference inputs are rejected by name")
    void rejectsNullInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new OutputPath(null)).withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> OutputPath.of((String) null))
                        .withMessage("value"),
                () -> assertThatNullPointerException().isThrownBy(() -> OutputPath.of((UnitId) null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException().isThrownBy(() -> OutputPath.of("a").withExtension(null))
                        .withMessage("extension"),
                () -> assertThatNullPointerException().isThrownBy(() -> OutputPath.of("a").resolve(null))
                        .withMessage("child"),
                () -> assertThatNullPointerException().isThrownBy(() -> OutputPath.of("a").compareTo(null))
                        .withMessage("other"));
    }
}
