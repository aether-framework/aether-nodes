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

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implements golden-file comparison for public assertions and composed test builders.
 *
 * <p>Per-path locks and update records are shared by every caller so two APIs cannot silently select different values
 * for one expectation. All text normalization, invalid-Unicode handling and message wording is centralized here.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GoldenFile {

    /**
     * Maximum accepted size of an existing golden file, in bytes.
     */
    public static final long MAX_FILE_BYTES = 268_435_456L;

    /**
     * Per-path monitor objects retained for the lifetime of the JVM.
     */
    private static final ConcurrentHashMap<Path, Object> LOCKS = new ConcurrentHashMap<>();

    /**
     * Last normalized update-mode value asserted for each path by this JVM, used to reject contradictory updates.
     */
    private static final ConcurrentHashMap<Path, String> UPDATED = new ConcurrentHashMap<>();

    /**
     * Prevents utility-class instantiation.
     */
    private GoldenFile() {
    }

    /**
     * Compares actual text with a golden file using an explicit mode and relative-path base.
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
    public static void assertMatches(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory) {
        assertMatches(file, actual, mode, baseDirectory, false);
    }

    /**
     * Compares canonical line-oriented text and restores a missing final line feed during an update.
     *
     * <p>All ordinary golden-file behavior remains unchanged. The extra update behavior applies only when an existing,
     * non-empty file otherwise matches after normalizing its missing final line feed.
     *
     * @param file absolute or base-relative golden-file path
     * @param actual canonical actual text
     * @param mode expectation mode
     * @param baseDirectory base used only when {@code file} is relative
     * @throws NullPointerException if any argument is {@code null}
     * @throws SnapshotMismatchError if the mode requires a failure for a mismatch or missing file, or {@code actual}
     *                               contains an unpaired surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if the file exceeds {@value #MAX_FILE_BYTES} bytes
     * @throws AssertionError if the same path is updated twice with different values in one JVM
     * @throws UncheckedIOException if reading or writing the file fails
     */
    @Blocking
    public static void assertMatchesEnsuringFinalLineFeed(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory) {
        assertMatches(file, actual, mode, baseDirectory, true);
    }

    /**
     * Applies comparison under the requested final-line-feed update policy.
     *
     * @param file absolute or base-relative golden-file path
     * @param actual actual text
     * @param mode expectation mode
     * @param baseDirectory base used only when {@code file} is relative
     * @param ensureFinalLineFeed whether update mode rewrites an otherwise matching missing final line feed
     * @throws NullPointerException if any argument is {@code null}
     * @throws SnapshotMismatchError if the mode requires a failure for a mismatch or missing file, or {@code actual}
     *                               contains an unpaired surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if the file exceeds {@value #MAX_FILE_BYTES} bytes
     * @throws AssertionError if the same path is updated twice with different values in one JVM
     * @throws UncheckedIOException if reading or writing the file fails
     */
    @Blocking
    private static void assertMatches(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory,
            final boolean ensureFinalLineFeed) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        final Path resolved = resolve(file, baseDirectory);
        final String normalizedActual = Normalization.snapshot(actual);
        final int invalidOffset = unpairedSurrogateOffset(normalizedActual);
        if (invalidOffset >= 0) {
            throw new SnapshotMismatchError(
                    "golden actual contains an unpaired surrogate at offset " + invalidOffset
                            + "; golden files require UTF-8 text",
                    "",
                    normalizedActual,
                    resolved.toString());
        }
        final Object lock = LOCKS.computeIfAbsent(resolved, ignored -> new Object());
        synchronized (lock) {
            if (Files.isDirectory(resolved)) {
                throw new IllegalArgumentException("golden file " + resolved + " is a directory");
            }
            if (Files.exists(resolved)) {
                compareExisting(resolved, normalizedActual, mode, ensureFinalLineFeed);
            } else {
                compareMissing(resolved, normalizedActual, mode);
            }
        }
    }

    /**
     * Resolves an absolute or base-relative golden-file path and removes redundant path segments.
     *
     * @param file absolute path or a path relative to {@code baseDirectory}
     * @param baseDirectory base used only when {@code file} is relative
     * @return the normalized resolved path
     * @throws NullPointerException if {@code file} or {@code baseDirectory} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Path resolve(@NotNull final Path file, @NotNull final Path baseDirectory) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        return (file.isAbsolute() ? file : baseDirectory.resolve(file)).normalize();
    }

    /**
     * Compares one existing bounded file, treating malformed UTF-8 as a visible mismatch.
     *
     * @param file resolved golden path
     * @param actual normalized actual text
     * @param mode expectation mode
     * @param ensureFinalLineFeed whether update mode restores an otherwise matching missing final line feed
     * @throws SnapshotMismatchError if a mismatch is not rewritten
     * @throws IllegalStateException if the file exceeds the size limit
     * @throws AssertionError if a contradictory update was already written
     * @throws UncheckedIOException if reading or writing fails
     */
    private static void compareExisting(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode,
            final boolean ensureFinalLineFeed) {
        final byte[] bytes;
        try {
            final long size = Files.size(file);
            if (size > MAX_FILE_BYTES) {
                throw new IllegalStateException("golden file " + file + " has " + size
                        + " bytes, more than the limit of 268435456");
            }
            bytes = Files.readAllBytes(file);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
        final DecodedGolden decoded = decode(bytes, actual);
        if (!decoded.malformed() && decoded.expected().equals(actual)) {
            if (mode.rewritesMismatches()) {
                if (ensureFinalLineFeed && decoded.missingFinalLineFeed()) {
                    write(file, actual);
                } else {
                    recordUpdateValue(file, actual);
                }
            }
            return;
        }
        if (mode.rewritesMismatches()) {
            write(file, actual);
            return;
        }
        final String action = mode == ExpectMode.STRICT
                ? "golden file mismatch: " + file + "; strict mode never rewrites golden files"
                : "golden file mismatch: " + file
                + "; run the tests with -Daether.expect=update or AETHER_EXPECT=update to rewrite it";
        final String summary = decoded.malformed() ? "golden file is not valid UTF-8; " + action : action;
        throw new SnapshotMismatchError(summary, decoded.expected(), actual, file.toString());
    }

    /**
     * Strictly decodes one golden file, retaining lossy text when malformed input makes mismatch reporting necessary.
     *
     * @param bytes complete bounded file bytes
     * @param actual normalized actual text controlling CRLF comparison
     * @return decoded expected text and malformed-input status
     */
    @NotNull
    private static DecodedGolden decode(@NotNull final byte[] bytes, @NotNull final String actual) {
        try {
            final String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return new DecodedGolden(
                    Normalization.goldenExpected(text, actual), false, !text.isEmpty() && !text.endsWith("\n"));
        } catch (final CharacterCodingException exception) {
            return new DecodedGolden(new String(bytes, StandardCharsets.UTF_8), true, false);
        }
    }

    /**
     * Applies missing-file semantics without creating parent directories in strict mode.
     *
     * @param file resolved golden path
     * @param actual normalized actual text
     * @param mode expectation mode
     * @throws SnapshotMismatchError in strict mode and after verify mode creates the file
     * @throws AssertionError if a contradictory update was already written
     * @throws UncheckedIOException if writing fails
     */
    private static void compareMissing(@NotNull final Path file,
            @NotNull final String actual,
            @NotNull final ExpectMode mode) {
        if (!mode.writesMissing()) {
            throw new SnapshotMismatchError(
                    "golden file missing: " + file + "; strict mode never creates golden files",
                    "",
                    actual,
                    file.toString());
        }
        write(file, actual);
        if (mode == ExpectMode.VERIFY) {
            throw new SnapshotMismatchError(
                    "golden file created: " + file + "; review it and run the test again",
                    "",
                    actual,
                    file.toString());
        }
    }

    /**
     * Returns the first UTF-16 offset holding a surrogate without its required pair.
     *
     * @param text normalized actual text to inspect
     * @return the first unpaired-surrogate offset, or {@code -1} when every surrogate is paired
     */
    private static int unpairedSurrogateOffset(@NotNull final String text) {
        for (int offset = 0; offset < text.length(); offset++) {
            final char unit = text.charAt(offset);
            if (Character.isHighSurrogate(unit)) {
                if (offset + 1 < text.length() && Character.isLowSurrogate(text.charAt(offset + 1))) {
                    offset++;
                } else {
                    return offset;
                }
            } else if (Character.isLowSurrogate(unit)) {
                return offset;
            }
        }
        return -1;
    }

    /**
     * Records a matching update-mode assertion without rewriting its already-matching file.
     *
     * @param file resolved golden path
     * @param actual normalized actual text
     * @return {@code true} when this invocation newly recorded the value
     * @throws AssertionError if this JVM already asserted a different value for {@code file}
     */
    private static boolean recordUpdateValue(@NotNull final Path file, @NotNull final String actual) {
        final String previous = UPDATED.putIfAbsent(file, actual);
        if (previous != null && !previous.equals(actual)) {
            throw contradictoryUpdate(file);
        }
        return previous == null;
    }

    /**
     * Rejects contradictory updates before delegating to the module's single atomic file writer.
     *
     * @param file resolved golden path
     * @param actual normalized actual text
     * @throws AssertionError if this JVM already asserted a different value for {@code file}
     * @throws UncheckedIOException if writing fails
     */
    private static void write(@NotNull final Path file, @NotNull final String actual) {
        final boolean recorded = recordUpdateValue(file, actual);
        try {
            PatchSession.writeAtomically(file, actual);
        } catch (final UncheckedIOException exception) {
            if (recorded) {
                UPDATED.remove(file, actual);
            }
            throw exception;
        }
    }

    /**
     * Creates the stable failure for conflicting update-mode assertions.
     *
     * @param file resolved golden path
     * @return contradictory-update failure
     */
    @NotNull
    private static AssertionError contradictoryUpdate(@NotNull final Path file) {
        return new AssertionError("cannot update the golden file " + file
                + ": it was updated twice with different values");
    }

    /**
     * Carries expected text together with strict UTF-8 decoding status.
     *
     * @param expected decoded or lossy expected text
     * @param malformed whether strict UTF-8 decoding failed
     * @param missingFinalLineFeed whether valid non-empty source text omits a final line feed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DecodedGolden(@NotNull String expected, boolean malformed, boolean missingFinalLineFeed) {

        /**
         * Validates expected text.
         *
         * @throws NullPointerException if {@code expected} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private DecodedGolden {
            Objects.requireNonNull(expected, "expected");
        }
    }
}
