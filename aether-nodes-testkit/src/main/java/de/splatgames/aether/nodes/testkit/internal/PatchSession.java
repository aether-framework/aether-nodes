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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Coordinates all inline-snapshot patches applied to one Java source file during a JVM run.
 *
 * <p>A session parses the original source once, records replacements by original UTF-16 offset, and re-renders every
 * write from that original plus the complete ordered patch set. This prevents one replacement from shifting another.
 * Before each write, the current file must equal the session's last output, detecting outside edits between updates.
 *
 * <h2>Thread safety</h2>
 * One session is registered per absolute normalized path. {@link #update(CallSite, String, String)} is synchronized, so
 * threads in one JVM serialize writes to a file. Separate JVMs are detected when an edit is observed before a write,
 * except for the unavoidable interval between the final read and atomic move.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PatchSession {

    /**
     * Maximum source-file size accepted by the inline updater, in bytes.
     */
    public static final long MAX_SOURCE_BYTES = 67_108_864L;

    /**
     * Long-lived sessions indexed by absolute normalized source path.
     */
    private static final ConcurrentHashMap<Path, PatchSession> SESSIONS = new ConcurrentHashMap<>();

    /**
     * Monotonic per-process suffix preventing temporary-file name reuse.
     */
    private static final AtomicLong COUNTER = new AtomicLong();

    /**
     * Absolute normalized source path owned by the session.
     */
    private final Path file;

    /**
     * Ordered patches keyed by their start offset in the original source.
     */
    private final TreeMap<Integer, Patch> patches = new TreeMap<>();

    /**
     * Original source text retained as the stable patch coordinate space.
     */
    @Nullable
    private String original;

    /**
     * Exact text most recently read initially or written by the session.
     */
    @Nullable
    private String lastWritten;

    /**
     * Literal locator built over the original source.
     */
    @Nullable
    private JavaLiteralLocator locator;

    /**
     * Physical line separator selected from the original source.
     */
    @Nullable
    private String lineSeparator;

    /**
     * Creates an uninitialized session for one canonical registry key.
     *
     * @param file absolute normalized source path
     */
    private PatchSession(@NotNull final Path file) {
        this.file = file;
    }

    /**
     * Returns the process-wide session for a source path.
     *
     * @param file source path, made absolute and normalized for registry identity
     * @return shared session for the normalized path
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    public static PatchSession of(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        final Path normalized = file.toAbsolutePath().normalize();
        return SESSIONS.computeIfAbsent(normalized, PatchSession::new);
    }

    /**
     * Finds the first regular source file matching a captured class, file name and ordered root list.
     *
     * @param site captured call site
     * @param roots source roots searched in encounter order
     * @return first matching regular file
     * @throws NullPointerException if {@code site} or {@code roots} is {@code null}
     * @throws AssertionError if call-site metadata is unusable or no candidate is a regular file
     */
    @NotNull
    public static Path findSource(@NotNull final CallSite site, @NotNull final List<Path> roots) {
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(roots, "roots");
        final String fileName = site.fileName();
        if (!site.isKnown() || fileName == null || fileName.indexOf('/') >= 0 || fileName.indexOf('\\') >= 0) {
            throw new AssertionError("cannot update the inline snapshot at <unknown source>: the calling class "
                    + site.className() + " has no usable source file name or line number");
        }
        final List<String> candidates = new ArrayList<>(roots.size());
        for (final Path root : roots) {
            final Path packageRoot = site.packagePath().isEmpty() ? root : root.resolve(site.packagePath());
            final Path candidate = packageRoot.resolve(fileName);
            candidates.add(candidate.toString());
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        throw new AssertionError(prefix(site) + "the source file was not found in "
                + String.join(", ", candidates) + "; set the system property aether.expect.sourceRoots "
                + "to the test source directory");
    }

    /**
     * Replaces a file atomically with UTF-8 text, creating parent directories and preserving POSIX permissions.
     *
     * <p>A sibling temporary file is created with a process-and-counter suffix. An atomic replace is attempted first;
     * file systems that reject atomic moves fall back to a replacing move. Any failed operation attempts to remove the
     * temporary file and retains cleanup failures as suppressed exceptions.
     *
     * @param file target file
     * @param text complete replacement text
     * @throws NullPointerException if {@code file} or {@code text} is {@code null}
     * @throws UncheckedIOException if directory creation, writing, permission copying, moving or cleanup fails
     */
    @Blocking
    public static void writeAtomically(@NotNull final Path file, @NotNull final String text) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(text, "text");
        final Path absolute = file.toAbsolutePath();
        final Path directory = absolute.getParent();
        final Path temporary = directory.resolve('.' + absolute.getFileName().toString() + '.'
                + ProcessHandle.current().pid() + '.' + COUNTER.incrementAndGet() + ".tmp");
        try {
            Files.createDirectories(directory);
            Files.writeString(
                    temporary,
                    text,
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE);
            if (Files.exists(absolute)) {
                final FileStore store = Files.getFileStore(absolute);
                if (store.supportsFileAttributeView(PosixFileAttributeView.class)) {
                    final Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(absolute);
                    Files.setPosixFilePermissions(temporary, permissions);
                }
            }
            try {
                Files.move(
                        temporary,
                        absolute,
                        StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (final AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (final IOException exception) {
            try {
                Files.deleteIfExists(temporary);
            } catch (final IOException cleanup) {
                exception.addSuppressed(cleanup);
            }
            throw new UncheckedIOException("cannot write " + file, exception);
        }
    }

    /**
     * Returns the absolute normalized source path represented by the session.
     *
     * @return canonical session path
     */
    @NotNull
    @Contract(pure = true)
    public Path file() {
        return this.file;
    }

    /**
     * Adds or confirms one literal replacement and writes the complete current patch set.
     *
     * <p>The literal found at the captured line must still decode to {@code expected}; this protects source edited
     * after test compilation. Repeating the same replacement is a no-op, while replacing the same literal with a
     * different normalized actual value fails. A patch is discarded when rendering, re-reading or writing fails, so a
     * later identical invocation retries the update. All updater contract failures are {@link AssertionError}s prefixed
     * with the call location. File-system failures remain {@link UncheckedIOException}s.
     *
     * @param site captured call site for the expectation
     * @param expected raw value embedded in the running test class
     * @param actual normalized replacement value
     * @throws NullPointerException if any argument is {@code null}
     * @throws AssertionError if the source is too large, malformed, changed, ambiguous, stale or updated inconsistently
     * @throws UncheckedIOException if reading or writing the source file fails
     */
    @Blocking
    public synchronized void update(@NotNull final CallSite site,
            @NotNull final String expected,
            @NotNull final String actual) {
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
        this.initialize(site);
        final JavaLiteralLocator activeLocator = Objects.requireNonNull(this.locator);
        final JavaLiteralLocator.Location location;
        try {
            location = activeLocator.locate(site.line());
        } catch (final IllegalStateException exception) {
            throw new AssertionError(prefix(site) + exception.getMessage(), exception);
        }
        if (!location.value().equals(expected)) {
            throw new AssertionError(prefix(site)
                    + "the literal in the source file does not evaluate to the expected value of the running test; "
                    + "recompile the tests");
        }
        final String replacement = TextBlockEncoder.encode(
                actual,
                location.indentation(),
                Objects.requireNonNull(this.lineSeparator));
        final Patch existing = this.patches.get(location.start());
        if (existing != null) {
            if (existing.text().equals(replacement)) {
                return;
            }
            throw new AssertionError(prefix(site) + "the expectation was updated twice with different values");
        }
        this.patches.put(location.start(), new Patch(location.end(), replacement));
        try {
            final String rendered = this.render();
            final String current = readSource(this.file, site);
            if (!current.equals(this.lastWritten)) {
                throw new AssertionError(prefix(site) + "the source file changed on disk during the test run");
            }
            writeAtomically(this.file, rendered);
            this.lastWritten = rendered;
        } catch (final UncheckedIOException | AssertionError exception) {
            this.patches.remove(location.start());
            throw exception;
        }
    }

    /**
     * Reads and indexes the original source on the first update only.
     *
     * @param site call site used by bounded-input errors
     * @throws AssertionError if the source exceeds the byte limit or is not valid UTF-8
     * @throws UncheckedIOException if source metadata or bytes cannot be read
     */
    private void initialize(@NotNull final CallSite site) {
        if (this.original != null) {
            return;
        }
        final String source = readSource(this.file, site);
        this.original = source;
        this.lastWritten = source;
        this.locator = JavaLiteralLocator.of(source);
        this.lineSeparator = firstLineSeparator(source);
    }

    /**
     * Reads one bounded source file and decodes UTF-8 with malformed-input reporting.
     *
     * @param file source file
     * @param site call site used in assertion messages
     * @return decoded source text
     * @throws AssertionError if the source exceeds the byte limit or is not valid UTF-8
     * @throws UncheckedIOException if source metadata or bytes cannot be read
     */
    @NotNull
    private static String readSource(@NotNull final Path file, @NotNull final CallSite site) {
        try {
            final long size = Files.size(file);
            if (size > MAX_SOURCE_BYTES) {
                throw new AssertionError(prefix(site) + "the source file has " + size
                        + " bytes, more than the limit of 67108864");
            }
            final byte[] bytes = Files.readAllBytes(file);
            try {
                return StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(bytes))
                        .toString();
            } catch (final CharacterCodingException exception) {
                throw new AssertionError(prefix(site) + "the source file is not valid UTF-8", exception);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Selects CRLF only when the first source line terminator is a CRLF pair.
     *
     * @param source original source text
     * @return {@code "\r\n"} for a first CRLF terminator, otherwise {@code "\n"}
     */
    @NotNull
    private static String firstLineSeparator(@NotNull final String source) {
        for (int index = 0; index < source.length(); index++) {
            final char unit = source.charAt(index);
            if (unit == '\r') {
                return index + 1 < source.length() && source.charAt(index + 1) == '\n' ? "\r\n" : "\n";
            }
            if (unit == '\n') {
                return "\n";
            }
        }
        return "\n";
    }

    /**
     * Applies every ordered patch to the original coordinate space.
     *
     * @return complete rendered source text
     */
    @NotNull
    private String render() {
        final String base = Objects.requireNonNull(this.original);
        final StringBuilder result = new StringBuilder(base.length());
        int cursor = 0;
        for (final Map.Entry<Integer, Patch> entry : this.patches.entrySet()) {
            final int start = entry.getKey();
            final Patch patch = entry.getValue();
            result.append(base, cursor, start);
            result.append(patch.text());
            cursor = patch.end();
        }
        result.append(base, cursor, base.length());
        return result.toString();
    }

    /**
     * Builds the stable prefix shared by source-update assertion failures.
     *
     * @param site failing call site
     * @return message prefix ending in one space
     */
    @NotNull
    private static String prefix(@NotNull final CallSite site) {
        return "cannot update the inline snapshot at " + site.location() + ": ";
    }

    /**
     * Stores one replacement's original exclusive end and encoded source text.
     *
     * @param end exclusive end in original UTF-16 coordinates
     * @param text encoded replacement literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Patch(int end, @NotNull String text) {

        /**
         * Validates replacement text.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Patch {
            Objects.requireNonNull(text, "text");
        }
    }
}
