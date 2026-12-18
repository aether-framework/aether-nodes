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

package de.splatgames.aether.nodes.driver.watch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies normalized change hints and their stable kinds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileChangeTest {

    @Test
    @DisplayName("normalizes an absolute change path")
    void normalizesAbsolutePath() {
        final Path root = Path.of("").toAbsolutePath().getRoot();
        final Path source = root.resolve("w/src/../src/a.calc");

        final FileChange change = new FileChange(source, FileChange.Kind.MODIFIED);

        assertThat(change.path()).isEqualTo(root.resolve("w/src/a.calc"));
    }

    @Test
    @DisplayName("rejects a relative change path")
    void rejectsRelativePath() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FileChange(Path.of("a.calc"), FileChange.Kind.CREATED))
                .withMessage("change path must be absolute: a.calc");
    }

    @Test
    @DisplayName("rejects null components")
    void rejectsNullComponents() {
        final Path absolute = Path.of("").toAbsolutePath();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FileChange(null, FileChange.Kind.CREATED))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new FileChange(absolute, null))
                        .withMessage("kind"));
    }

    @Test
    @DisplayName("declares change kinds in stable order")
    void declaresKindsInOrder() {
        assertThat(FileChange.Kind.values()).containsExactly(
                FileChange.Kind.CREATED,
                FileChange.Kind.MODIFIED,
                FileChange.Kind.DELETED,
                FileChange.Kind.OVERFLOW);
    }
}
