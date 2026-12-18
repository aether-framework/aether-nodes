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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanLayout;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.GoldenFile;
import de.splatgames.aether.nodes.testkit.internal.Normalization;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Produces deterministic human, prose and raw diagnostic snapshots and compares them with golden files.
 *
 * <p>The human renderers use the fixed testing palette, width, character set and path formatting. The process-wide
 * expectation mode is resolved once on first assertion from {@code aether.expect} and {@code AETHER_EXPECT}; strict
 * from either source wins. Diagnostic snapshots are read-only in the default {@link ExpectMode#VERIFY} mode. Only
 * {@code -Daether.expect=update} or {@code AETHER_EXPECT=update} permits creating or rewriting their golden files.
 *
 * <table class="striped">
 *   <caption>Diagnostic golden behavior</caption>
 *   <thead><tr><th>Mode</th><th>Missing</th><th>Equal</th><th>Different</th></tr></thead>
 *   <tbody>
 *     <tr><th>VERIFY</th><td>fails, no write</td><td>passes</td><td>fails, no write</td></tr>
 *     <tr><th>UPDATE</th><td>creates</td><td>passes</td><td>rewrites</td></tr>
 *     <tr><th>STRICT</th><td>fails, no write</td><td>passes</td><td>fails, no write</td></tr>
 *   </tbody>
 * </table>
 *
 * <p>Unlike {@link de.splatgames.aether.nodes.testkit.Golden}, diagnostic assertions keep {@link ExpectMode#VERIFY}
 * read-only. This prevents a normal test run from changing a diagnostic golden when a renderer output changes.
 *
 * <p>Suggested locations are {@code src/test/resources/diagnostics/human/<case>.txt} and
 * {@code src/test/resources/diagnostics/prose/<case>.txt}. Writes are UTF-8, atomic and serialized per resolved path
 * inside one JVM. Concurrent JVMs writing one file are outside the contract. Relative paths resolve against Maven's
 * {@code basedir} property and otherwise {@code user.dir}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=diagnosticGolden :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("/main", "bad\n"));
 * final DiagnosticList diagnostics = DiagnosticList.of(
 *         List.of(Diagnostic.error(unit.span(0, 3), "invalid input")));
 * DiagnosticSnapshots.assertHuman(
 *         Path.of("src/test/resources/diagnostics/human/portExample.txt"),
 *         diagnostics,
 *         sources);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The renderer instances are immutable and shared. Assertions are thread-safe within one JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.testkit.Golden
 * @see ExpectMode
 */
public final class DiagnosticSnapshots {

    /**
     * Fixed annotated renderer for stable tests.
     */
    private static final HumanRenderer HUMAN = HumanRenderer.forTesting();

    /**
     * Fixed prose renderer derived from the stable testing renderer.
     */
    private static final HumanRenderer PROSE = HUMAN.toBuilder().layout(HumanLayout.PROSE).build();

    /**
     * Fixed raw renderer.
     */
    private static final RawRenderer RAW = RawRenderer.standard();

    /**
     * First normalized text asserted for each resolved path in this JVM.
     */
    private static final ConcurrentHashMap<Path, String> ASSERTED = new ConcurrentHashMap<>();

    /**
     * Prevents utility-class instantiation.
     */
    private DiagnosticSnapshots() {
    }

    /**
     * Renders annotated human output with deterministic testing settings.
     *
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @return complete rendering, or empty text for an empty list
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if rendering unexpectedly rejects the in-memory destination
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static String human(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        return HUMAN.renderToString(diagnostics, sources);
    }

    /**
     * Renders prose human output with deterministic testing settings.
     *
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @return complete rendering, or empty text for an empty list
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if rendering unexpectedly rejects the in-memory destination
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static String prose(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        return PROSE.renderToString(diagnostics, sources);
    }

    /**
     * Renders compact raw output with deterministic source positions.
     *
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @return complete rendering, or empty text for an empty list
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if rendering unexpectedly rejects the in-memory destination
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public static String raw(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        return RAW.renderToString(diagnostics, sources);
    }

    /**
     * Asserts the deterministic annotated human rendering against a golden file.
     *
     * @param file absolute or project-relative golden path
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws SnapshotMismatchError if text differs, a read-only mode finds no file or output contains an unpaired
     *         surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if a golden exceeds the file-size limit or expectation mode is invalid
     * @throws AssertionError if this JVM asserts two different values for one path
     * @throws UncheckedIOException if file access fails
     */
    @Blocking
    public static void assertHuman(@NotNull final Path file, @NotNull final DiagnosticList diagnostics,
                                   @NotNull final SourceMap sources) {
        assertGolden(file, human(diagnostics, sources), ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Asserts the deterministic prose rendering against a golden file.
     *
     * @param file absolute or project-relative golden path
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws SnapshotMismatchError if text differs, a read-only mode finds no file or output contains an unpaired
     *         surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if a golden exceeds the file-size limit or expectation mode is invalid
     * @throws AssertionError if this JVM asserts two different values for one path
     * @throws UncheckedIOException if file access fails
     */
    @Blocking
    public static void assertProse(@NotNull final Path file, @NotNull final DiagnosticList diagnostics,
                                   @NotNull final SourceMap sources) {
        assertGolden(file, prose(diagnostics, sources), ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Asserts the deterministic raw rendering against a golden file.
     *
     * @param file absolute or project-relative golden path
     * @param diagnostics ordered diagnostics
     * @param sources source-map lineage owning their spans
     * @throws NullPointerException if an argument is {@code null}
     * @throws SnapshotMismatchError if text differs, a read-only mode finds no file or output contains an unpaired
     *         surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if a golden exceeds the file-size limit or expectation mode is invalid
     * @throws AssertionError if this JVM asserts two different values for one path
     * @throws UncheckedIOException if file access fails
     */
    @Blocking
    public static void assertRaw(@NotNull final Path file, @NotNull final DiagnosticList diagnostics,
                                 @NotNull final SourceMap sources) {
        assertGolden(file, raw(diagnostics, sources), ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Applies an explicit mode and base directory for deterministic tests and composed assertions.
     *
     * <p>Unlike the generic golden assertion, {@link ExpectMode#VERIFY} never writes a diagnostic golden. Missing and
     * differing files tell the caller to use {@link ExpectMode#UPDATE} instead.
     *
     * @param file absolute or base-relative golden path
     * @param actual actual snapshot text
     * @param mode explicit expectation mode
     * @param baseDirectory base for a relative path
     * @throws NullPointerException if an argument is {@code null}
     * @throws SnapshotMismatchError if comparison fails or output contains an unpaired surrogate
     * @throws IllegalArgumentException if the resolved path is a directory
     * @throws IllegalStateException if a golden exceeds the file-size limit
     * @throws AssertionError if this JVM asserts two different values for one path
     * @throws UncheckedIOException if file access fails
     */
    @Blocking
    static void assertGolden(@NotNull final Path file, @NotNull final String actual,
                             @NotNull final ExpectMode mode, @NotNull final Path baseDirectory) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        final Path resolved = GoldenFile.resolve(file, baseDirectory);
        final String normalized = Normalization.snapshot(actual);
        final String previous = ASSERTED.putIfAbsent(resolved, normalized);
        if (previous != null && !previous.equals(normalized)) {
            throw new AssertionError("cannot update the golden file " + resolved
                    + ": it was updated twice with different values");
        }
        if (mode != ExpectMode.VERIFY) {
            GoldenFile.assertMatches(file, actual, mode, baseDirectory);
            return;
        }
        try {
            GoldenFile.assertMatches(file, actual, ExpectMode.STRICT, baseDirectory);
        } catch (final SnapshotMismatchError mismatch) {
            if (mismatch.getMessage().startsWith("golden actual contains an unpaired surrogate")) {
                throw mismatch;
            }
            final boolean exists = Files.exists(resolved);
            final String invalidUtf8 = mismatch.getMessage().startsWith("golden file is not valid UTF-8; ")
                    ? "golden file is not valid UTF-8; " : "";
            final String state = exists ? "golden file mismatch: " : "golden file missing: ";
            final String action = exists ? "rewrite it" : "write it";
            throw new SnapshotMismatchError(
                    invalidUtf8 + state + resolved
                            + "; run the tests with -Daether.expect=update or AETHER_EXPECT=update to " + action,
                    mismatch.expected(), mismatch.actual(), mismatch.location());
        }
    }
}
