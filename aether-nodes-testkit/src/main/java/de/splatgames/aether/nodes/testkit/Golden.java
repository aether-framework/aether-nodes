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

package de.splatgames.aether.nodes.testkit;

import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.GoldenFile;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Compares text with a UTF-8 golden file and applies the selected expectation mode.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=golden :
 * Golden.assertMatches(Path.of("src/test/resources/parser/assign.tree"), dump);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Modes</h2>
 * <table class="striped">
 *   <caption>Golden-file behavior</caption>
 *   <thead><tr><th>Mode</th><th>Existing mismatch</th><th>Missing file</th><th>Writes</th></tr></thead>
 *   <tbody>
 *     <tr><th>{@code VERIFY}</th><td>fails</td><td>creates and fails</td><td>missing files only</td></tr>
 *     <tr><th>{@code UPDATE}</th><td>rewrites and passes</td><td>creates and passes</td><td>yes</td></tr>
 *     <tr><th>{@code STRICT}</th><td>fails</td><td>fails</td><td>never</td></tr>
 *   </tbody>
 * </table>
 * Relative paths resolve against system property {@code basedir}, as supplied by Maven Surefire, then
 * {@code user.dir}. Written bytes are UTF-8 for the normalized actual text and retain that actual text's own carriage
 * returns and line-feed convention.
 *
 * <h2>Normalization</h2>
 * Non-empty text gains one final line feed when absent. A valid golden file's CRLF pairs compare as line feeds only
 * when the actual text itself contains no CRLF pair. Thus LF-based expected files are portable while tests can still
 * assert CRLF exactly. Lone carriage returns, spaces, tabs and blank lines remain significant.
 *
 * <h2>Repeated assertions</h2>
 * Update mode records every normalized actual value asserted for a path, including one that already matches the file.
 * A later different value fails without rewriting the file, so test order cannot select the checked-in expectation.
 *
 * <h2>Invalid actual text</h2>
 * An actual text containing an unpaired surrogate cannot be encoded as UTF-8 and is always a snapshot mismatch. The
 * mismatch identifies the first unpaired surrogate by its zero-based UTF-16 offset, includes the visible diff, and
 * performs no file-system operation in any mode.
 *
 * <h2>Thread safety</h2>
 * Assertions are thread-safe and serialize each normalized path within one JVM. Different JVMs do not share locks and
 * must not update the same golden file concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExpectMode
 * @see SnapshotMismatchError
 */
public final class Golden {

    /**
     * Maximum accepted size of an existing golden file, in bytes.
     */
    public static final long MAX_FILE_BYTES = GoldenFile.MAX_FILE_BYTES;

    /**
     * Prevents static-assertion utility instantiation.
     */
    private Golden() {
    }

    /**
     * Compares actual text with a golden file under the process-wide expectation mode.
     *
     * @param file absolute path or module-base-relative golden-file path
     * @param actual actual text to normalize and compare
     * @throws NullPointerException if {@code file} or {@code actual} is {@code null}
     * @throws SnapshotMismatchError if the mode requires a failure for a mismatch or missing file, or {@code actual}
     *                               contains an unpaired surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if the file exceeds {@value #MAX_FILE_BYTES} bytes or mode configuration is invalid
     * @throws AssertionError if the same path is updated twice with different values in one JVM
     * @throws UncheckedIOException if reading or writing the file fails
     */
    @Blocking
    public static void assertMatches(@NotNull final Path file, @NotNull final String actual) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        GoldenFile.assertMatches(file, actual, ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Compares using an explicit mode and relative-path base for deterministic runner integration and tests.
     *
     * @param file absolute or base-relative golden-file path
     * @param actual actual text
     * @param mode expectation mode
     * @param baseDirectory base used only for a relative {@code file}
     * @throws NullPointerException if any argument is {@code null}
     * @throws SnapshotMismatchError if the mode requires a failure for a mismatch or missing file, or {@code actual}
     *                               contains an unpaired surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if the file exceeds {@value #MAX_FILE_BYTES} bytes
     * @throws AssertionError if the same path is updated twice with different values in one JVM
     * @throws UncheckedIOException if reading or writing the file fails
     */
    @Blocking
    static void assertMatches(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory) {
        GoldenFile.assertMatches(file, actual, mode, baseDirectory);
    }
}
