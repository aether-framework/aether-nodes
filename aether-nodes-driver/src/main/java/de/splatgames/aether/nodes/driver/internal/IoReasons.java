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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.FileSystemLoopException;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.util.Objects;

/**
 * Converts file-system failures into concise machine-independent diagnostic reasons.
 *
 * <p>{@link FileSystemException#getMessage()} is never used because it embeds absolute paths on common providers. The
 * command-line argument-file reader applies a similar mapping in
 * {@link de.splatgames.aether.nodes.driver.cli.ArgumentFileExpander}. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IoReasons {

    /**
     * Prevents construction of the stateless mapping utility.
     */
    private IoReasons() {
    }

    /**
     * Returns a stable concise reason for a file-system failure.
     *
     * @param failure failure to classify
     * @return a path-free reason where the failure type permits one
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (failure instanceof NoSuchFileException) {
            return "file not found";
        }
        if (failure instanceof AccessDeniedException || failure instanceof SecurityException) {
            return "permission denied";
        }
        if (failure instanceof FileAlreadyExistsException) {
            return "a file exists where a directory is needed";
        }
        if (failure instanceof DirectoryNotEmptyException) {
            return "directory not empty";
        }
        if (failure instanceof FileSystemLoopException) {
            return "symbolic link loop";
        }
        if (failure instanceof InvalidPathException) {
            return "the path is not valid on this file system";
        }
        if (failure instanceof FileSystemException fileSystemFailure) {
            final String reason = fileSystemFailure.getReason();
            return reason == null ? "I/O error: " + failure.getClass().getSimpleName() : reason;
        }
        final String message = failure.getMessage();
        return "I/O error: " + (message == null ? failure.getClass().getSimpleName() : message);
    }
}
