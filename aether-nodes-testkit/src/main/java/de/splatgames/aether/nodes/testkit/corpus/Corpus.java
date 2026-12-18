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

package de.splatgames.aether.nodes.testkit.corpus;

import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.TestNode;
import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.CaseTrees;
import de.splatgames.aether.nodes.testkit.internal.CorpusFile;
import de.splatgames.aether.nodes.testkit.internal.Normalization;
import de.splatgames.aether.nodes.testkit.internal.PatchSession;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Builds runner-agnostic tests from one corpus file or a directory of {@code .corpus} files.
 *
 * <p>Each case has a stable name, exact input, optional attributes and an expected section produced by one registered
 * {@link SnapshotFunction}. A missing separator is a missing expectation: verify mode creates it and fails, update mode
 * creates it and passes, and strict mode never writes. An update rejects snapshot text that cannot round-trip through
 * the corpus format without changing its cases, leaving the file unchanged. Matching custom
 * {@code ===|suffix}/{@code ---|suffix} separators preserve header-looking expected text; carriage returns and more
 * than one trailing line feed cannot be represented. Such a failure names its case and corpus path. Relative paths
 * resolve against system property {@code basedir}, then {@code user.dir}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=corpusFile :
 * final Corpus corpus = Corpus.of(Path.of("src/test/resources/parser/cases.corpus"))
 *         .expected(input -> parseAndDump(input))
 *         .check((name, input) -> requireNonEmpty(name, input));
 * final TestGroup tests = corpus.toTests();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Case execution</h2>
 * Every body re-reads and re-parses its file immediately before execution. It compares or updates the expectation,
 * then runs checks, then enforces {@code :error} or {@code :ok}. This order lets update mode write expectations before
 * a later assertion fails and prevents one case from overwriting another case's update with stale source text.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A builder is confined to one thread and may be converted once. Generated bodies may run in parallel; writes to one
 * corpus path are serialized within the JVM, and callbacks must be thread-safe. A file is bounded to
 * {@value #MAX_FILE_BYTES} bytes and {@value #MAX_CASES_PER_FILE} parsed cases.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GoldenDirectory
 */
public final class Corpus {

    /**
     * Maximum accepted corpus-file size, in bytes.
     */
    public static final long MAX_FILE_BYTES = 67_108_864L;

    /**
     * Maximum number of parsed cases in one corpus file.
     */
    public static final int MAX_CASES_PER_FILE = 100_000;

    /**
     * Per-path monitors serializing update read-modify-write operations.
     */
    private static final ConcurrentHashMap<Path, Object> LOCKS = new ConcurrentHashMap<>();

    /**
     * Normalized values already updated for a path and case name in this JVM.
     */
    private static final ConcurrentHashMap<String, String> UPDATED = new ConcurrentHashMap<>();

    /**
     * File or directory as supplied, resolved only during conversion.
     */
    private final Path path;

    /**
     * Additional checks in registration order.
     */
    private final List<CaseCheck> checks = new ArrayList<>();

    /**
     * Required expected-output function, assigned at most once.
     */
    @Nullable
    private SnapshotFunction expected;

    /**
     * Optional classifier for {@code :error} and {@code :ok}.
     */
    @Nullable
    private Predicate<String> errorPredicate;

    /**
     * Whether conversion has started and mutation is permanently closed.
     */
    private boolean converted;

    /**
     * Stores an unresolved corpus path without touching the file system.
     *
     * @param path file or directory path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    private Corpus(@NotNull final Path path) {
        this.path = Objects.requireNonNull(path, "corpusFileOrDirectory");
    }

    /**
     * Creates a single-use corpus builder without reading the path.
     *
     * @param corpusFileOrDirectory corpus file or directory containing {@code .corpus} files
     * @return a new builder
     * @throws NullPointerException if {@code corpusFileOrDirectory} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Corpus of(@NotNull final Path corpusFileOrDirectory) {
        return new Corpus(corpusFileOrDirectory);
    }

    /**
     * Registers the sole expected-output function.
     *
     * @param function thread-safe deterministic snapshot function whose output can round-trip through corpus syntax
     * @return this builder
     * @throws NullPointerException if {@code function} is {@code null}
     * @throws IllegalStateException if a function is already registered or conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public Corpus expected(@NotNull final SnapshotFunction function) {
        this.ensureOpen();
        Objects.requireNonNull(function, "function");
        if (this.expected != null) {
            throw new IllegalStateException("corpus expected function is already registered");
        }
        this.expected = function;
        return this;
    }

    /**
     * Configures the classifier used by {@code :error} and {@code :ok} cases.
     *
     * @param hasErrors thread-safe predicate returning whether the exact input has at least one error
     * @return this builder
     * @throws NullPointerException if {@code hasErrors} is {@code null}
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public Corpus errorPredicate(@NotNull final Predicate<String> hasErrors) {
        this.ensureOpen();
        this.errorPredicate = Objects.requireNonNull(hasErrors, "hasErrors");
        return this;
    }

    /**
     * Appends one additional case check.
     *
     * @param check thread-safe check receiving the declared case name and exact input
     * @return this builder
     * @throws NullPointerException if {@code check} is {@code null}
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public Corpus check(@NotNull final CaseCheck check) {
        this.ensureOpen();
        this.checks.add(Objects.requireNonNull(check, "check"));
        return this;
    }

    /**
     * Resolves the configured path and builds an immutable tree under the process-wide expectation mode.
     *
     * @return one file group or a directory group mirroring all {@code .corpus} files
     * @throws IllegalStateException if conversion already occurred, no expected function is registered, the path is
     *                               missing or unsupported, or an attributed case lacks an error predicate
     * @throws UncheckedIOException if a file cannot be read or is not valid UTF-8
     */
    @NotNull
    @Blocking
    public TestGroup toTests() {
        return this.toTests(ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Converts using an explicit mode and relative-path base for deterministic tests and runner integration.
     *
     * @param mode expectation mode captured by generated bodies
     * @param baseDirectory base used only when the configured path is relative
     * @return generated immutable test tree
     * @throws NullPointerException if {@code mode} or {@code baseDirectory} is {@code null}
     * @throws IllegalStateException if the builder or resolved path violates the conversion contract
     * @throws UncheckedIOException if a corpus file cannot be read or decoded
     */
    @NotNull
    TestGroup toTests(@NotNull final ExpectMode mode, @NotNull final Path baseDirectory) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        this.ensureOpen();
        this.converted = true;
        if (this.expected == null) {
            throw new IllegalStateException("corpus requires an expected function before conversion");
        }
        final Path resolved = (this.path.isAbsolute() ? this.path : baseDirectory.resolve(this.path)).normalize();
        if (!Files.exists(resolved)) {
            throw new IllegalStateException("corpus path does not exist: " + resolved);
        }
        if (Files.isRegularFile(resolved)) {
            return this.fileGroup(resolved, mode);
        }
        if (!Files.isDirectory(resolved)) {
            throw new IllegalStateException("corpus path is neither a regular file nor a directory: " + resolved);
        }
        final List<String> files = CaseTrees.relativeFiles(
                resolved,
                relative -> relative.endsWith(".corpus"),
                Integer.MAX_VALUE);
        final String rootName = resolved.getFileName() == null
                ? resolved.toString()
                : resolved.getFileName().toString();
        return CaseTrees.tree(
                rootName,
                files,
                relative -> this.fileGroup(
                        resolved.resolve(relative.replace('/', java.io.File.separatorChar)),
                        mode));
    }

    /**
     * Renders unresolved configuration and registration counts without reading the file system.
     *
     * @return bounded builder rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "Corpus[path=" + this.path
                + ", expected=" + (this.expected != null)
                + ", checks=" + this.checks.size() + ']';
    }

    /**
     * Parses one corpus file into a group, converting syntax failures into an executable leaf.
     *
     * @param file concrete corpus file
     * @param mode captured expectation mode
     * @return group named after the file
     * @throws UncheckedIOException if reading or decoding fails
     * @throws IllegalStateException if an attributed case lacks an error predicate
     */
    @NotNull
    private TestGroup fileGroup(@NotNull final Path file, @NotNull final ExpectMode mode) {
        final String groupName = file.getFileName() == null ? file.toString() : file.getFileName().toString();
        final CorpusFile parsed;
        try {
            parsed = readCorpus(file);
        } catch (final IllegalArgumentException exception) {
            return new TestGroup(groupName, file.toUri(), List.of(new TestCase(
                    "corpus file",
                    file.toUri(),
                    () -> {
                        throw exception;
                    })));
        }
        final List<TestNode> cases = new ArrayList<>();
        for (final CorpusFile.Case item : parsed.cases()) {
            if (item.expectErrors() != null && this.errorPredicate == null) {
                throw new IllegalStateException("corpus case " + item.name()
                        + " uses :error or :ok but no errorPredicate is configured");
            }
            if (!item.skip()) {
                final URI source = URI.create(file.toUri() + "?line=" + item.headerLine());
                cases.add(new TestCase(
                        item.name(),
                        source,
                        () -> this.runCase(file, item.name(), mode)));
            }
        }
        return new TestGroup(groupName, file.toUri(), cases);
    }

    /**
     * Re-reads one case, handles its expected section and then runs checks and its error-state assertion.
     *
     * @param file concrete corpus file
     * @param caseName exact case name captured by the test node
     * @param mode captured expectation mode
     * @throws Exception if the snapshot function or a check fails
     * @throws AssertionError if the case disappears, receives contradictory updates or violates its error attribute
     */
    private void runCase(@NotNull final Path file,
            @NotNull final String caseName,
            @NotNull final ExpectMode mode) throws Exception {
        final CorpusFile parsed = readCorpus(file);
        final CorpusFile.Case item = findCase(parsed, caseName, file);
        final String actual = Normalization.snapshot(
                Objects.requireNonNull(Objects.requireNonNull(this.expected).snapshot(item.input()), "snapshot"));
        this.compare(file, item, actual, mode);
        for (final CaseCheck check : this.checks) {
            check.check(caseName, item.input());
        }
        if (item.expectErrors() != null) {
            final boolean hasErrors = Objects.requireNonNull(this.errorPredicate).test(item.input());
            if (item.expectErrors() && !hasErrors) {
                throw new AssertionError("corpus case " + caseName + ": expected at least one error");
            }
            if (!item.expectErrors() && hasErrors) {
                throw new AssertionError("corpus case " + caseName + ": expected no errors");
            }
        }
    }

    /**
     * Applies mode semantics to one present or missing expectation.
     *
     * @param file concrete corpus file
     * @param item current parsed case
     * @param actual normalized actual text
     * @param mode expectation mode
     * @throws SnapshotMismatchError if verify or strict mode requires a failure
     * @throws AssertionError if an update contradicts an earlier update in this JVM
     */
    private void compare(@NotNull final Path file,
            @NotNull final CorpusFile.Case item,
            @NotNull final String actual,
            @NotNull final ExpectMode mode) {
        if (item.expected() == null) {
            if (mode == ExpectMode.STRICT) {
                throw new SnapshotMismatchError(
                        "corpus expectation missing: " + item.name() + " in " + file
                                + "; strict mode never rewrites corpus files",
                        "",
                        actual,
                        file + ":" + item.headerLine());
            }
            update(file, item.name(), actual);
            if (mode == ExpectMode.VERIFY) {
                throw new SnapshotMismatchError(
                        "corpus expectation created: " + item.name() + " in " + file
                                + "; review it and run the test again",
                        "",
                        actual,
                        file + ":" + item.headerLine());
            }
            return;
        }
        final String expectedText = Normalization.goldenExpected(item.expected(), actual);
        if (mode == ExpectMode.UPDATE) {
            update(file, item.name(), actual);
            return;
        }
        if (expectedText.equals(actual)) {
            return;
        }
        final String summary = mode == ExpectMode.STRICT
                ? "corpus case mismatch: " + item.name() + " in " + file + ':' + item.headerLine()
                + "; strict mode never rewrites corpus files"
                : "corpus case mismatch: " + item.name() + " in " + file + ':' + item.headerLine()
                + "; run the tests with -Daether.expect=update or AETHER_EXPECT=update to rewrite it";
        throw new SnapshotMismatchError(
                summary,
                expectedText,
                actual,
                file + ":" + item.headerLine());
    }

    /**
     * Serializes a case-level read-modify-write and rejects contradictory values within one JVM.
     *
     * @param file concrete corpus file
     * @param caseName exact case name
     * @param expected normalized replacement text
     * @throws AssertionError if the case disappeared or a different value was already updated
     * @throws IllegalArgumentException if expected text cannot be represented by this corpus case
     * @throws UncheckedIOException if reading or writing fails
     */
    private static void update(@NotNull final Path file,
            @NotNull final String caseName,
            @NotNull final String expected) {
        final Path absolute = file.toAbsolutePath().normalize();
        final String key = absolute + "#" + caseName;
        final Object lock = LOCKS.computeIfAbsent(absolute, ignored -> new Object());
        synchronized (lock) {
            final String previous = UPDATED.putIfAbsent(key, expected);
            if (previous != null && !previous.equals(expected)) {
                throw new AssertionError("cannot update the corpus case " + caseName + " in " + absolute
                        + ": it was updated twice with different values");
            }
            try {
                final CorpusFile current = readCorpus(absolute);
                if (current.cases().stream().noneMatch(item -> item.name().equals(caseName))) {
                    throw new AssertionError("corpus case " + caseName + " disappeared from " + absolute);
                }
                final String replacement;
                try {
                    replacement = current.replaceExpectation(caseName, expected);
                } catch (final IllegalArgumentException exception) {
                    throw new IllegalArgumentException("cannot update corpus case " + caseName + " in " + absolute
                            + ": " + exception.getMessage(), exception);
                }
                PatchSession.writeAtomically(absolute, replacement);
            } catch (final RuntimeException | Error exception) {
                if (previous == null) {
                    UPDATED.remove(key, expected);
                }
                throw exception;
            }
        }
    }

    /**
     * Finds a case after the execution-time re-read.
     *
     * @param parsed current parsed file
     * @param caseName captured case name
     * @param file concrete path used in the failure
     * @return current parsed case
     * @throws AssertionError if the case no longer exists
     */
    @NotNull
    private static CorpusFile.Case findCase(@NotNull final CorpusFile parsed,
            @NotNull final String caseName,
            @NotNull final Path file) {
        for (final CorpusFile.Case item : parsed.cases()) {
            if (item.name().equals(caseName)) {
                return item;
            }
        }
        throw new AssertionError("corpus case " + caseName + " disappeared from " + file);
    }

    /**
     * Reads and strictly decodes one bounded corpus file before parsing it.
     *
     * @param file concrete corpus path
     * @return parsed corpus file
     * @throws IllegalStateException if the file exceeds {@value #MAX_FILE_BYTES} bytes
     * @throws UncheckedIOException if reading or strict decoding fails
     * @throws IllegalArgumentException if corpus syntax is malformed
     */
    @NotNull
    private static CorpusFile readCorpus(@NotNull final Path file) {
        try {
            final long size = Files.size(file);
            if (size > MAX_FILE_BYTES) {
                throw new IllegalStateException("corpus file " + file + " has " + size
                        + " bytes, more than the limit of " + MAX_FILE_BYTES);
            }
            final byte[] bytes = Files.readAllBytes(file);
            final String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return CorpusFile.parse(text, file.toString());
        } catch (final CharacterCodingException exception) {
            throw new UncheckedIOException("corpus file is not valid UTF-8: " + file, exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read corpus file " + file, exception);
        }
    }

    /**
     * Rejects every builder mutation or conversion after conversion starts.
     *
     * @throws IllegalStateException if conversion has started
     */
    private void ensureOpen() {
        if (this.converted) {
            throw new IllegalStateException("corpus builder was already converted to tests");
        }
    }
}
