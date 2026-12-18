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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable path-free classification of file-system failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IoReasonsTest {

    @Test
    @DisplayName("known file-system failures map to stable reasons")
    void mapsKnownFailures() {
        assertAll(
                () -> assertThat(IoReasons.of(new NoSuchFileException("x"))).isEqualTo("file not found"),
                () -> assertThat(IoReasons.of(new AccessDeniedException("x"))).isEqualTo("permission denied"),
                () -> assertThat(IoReasons.of(new SecurityException("no"))).isEqualTo("permission denied"),
                () -> assertThat(IoReasons.of(new FileAlreadyExistsException("x")))
                        .isEqualTo("a file exists where a directory is needed"),
                () -> assertThat(IoReasons.of(new DirectoryNotEmptyException("x")))
                        .isEqualTo("directory not empty"),
                () -> assertThat(IoReasons.of(new FileSystemLoopException("x")))
                        .isEqualTo("symbolic link loop"),
                () -> assertThat(IoReasons.of(new InvalidPathException("x", "bad")))
                        .isEqualTo("the path is not valid on this file system"),
                () -> assertThat(IoReasons.of(new FileSystemException("x", null, "Is a directory")))
                        .isEqualTo("Is a directory"));
    }

    @Test
    @DisplayName("file-system exception messages never leak an absolute path")
    void doesNotLeakPaths() {
        final FileSystemException failure = new FileSystemException("/abs/path");
        assertThat(IoReasons.of(failure))
                .isEqualTo("I/O error: FileSystemException")
                .doesNotContain("/abs/path");
    }

    @Test
    @DisplayName("other failures retain a useful message or type name")
    void mapsOtherFailures() {
        assertAll(
                () -> assertThat(IoReasons.of(new IOException("disk offline")))
                        .isEqualTo("I/O error: disk offline"),
                () -> assertThat(IoReasons.of(new IOException()))
                        .isEqualTo("I/O error: IOException"));
    }

    @Test
    @DisplayName("the mapper rejects null")
    void rejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> IoReasons.of(null))
                .withMessage("failure");
    }
}
