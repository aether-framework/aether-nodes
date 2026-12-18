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
import de.splatgames.aether.nodes.testkit.TestCase;
import de.splatgames.aether.nodes.testkit.TestGroup;
import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.CaseTrees;
import de.splatgames.aether.nodes.testkit.internal.GoldenFile;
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
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Builds runner-agnostic cases from input files and sibling golden expectations.
 *
 * <p>An input extension such as {@code .tiny} pairs {@code parser/foo.tiny} with one file per registered snapshot kind,
 * such as {@code parser/foo.tree}. Relative roots resolve against system property {@code basedir}, then
 * {@code user.dir}. Inputs and directory groups sort by their slash-separated relative paths.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=goldenDirectory :
 * final GoldenDirectory cases = GoldenDirectory.of(Path.of("src/test/resources/parser"), ".tiny")
 *         .snapshot("tree", input -> parseAndDump(input))
 *         .check((name, input) -> requireNonEmpty(name, input));
 * final TestGroup tests = cases.toTests();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Error segments</h2>
 * By default, the last directory segment named {@code ok} or {@code err} requires an
 * {@link #errorPredicate(Predicate)}. Files under {@code ok} must report no errors and files under {@code err} must
 * report at least one. {@link #errorsBySegment(boolean)} disables the convention when set to {@code false}.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A builder is confined to one thread and may be converted once. Generated case bodies are independent and may run in
 * parallel; registered callbacks must therefore be thread-safe. Conversion walks at most {@value #MAX_CASES} inputs,
 * and each execution reads at most {@value #MAX_INPUT_BYTES} bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Corpus
 * @see SnapshotFunction
 */
public final class GoldenDirectory {

    /**
     * Maximum number of input cases collected by one directory builder.
     */
    public static final int MAX_CASES = 100_000;

    /**
     * Maximum accepted size of one input file, in bytes.
     */
    public static final long MAX_INPUT_BYTES = 67_108_864L;

    /**
     * Valid snapshot-kind grammar.
     */
    private static final Pattern KIND = Pattern.compile("[a-z][a-z0-9-]*");

    /**
     * Root as supplied, resolved only during conversion.
     */
    private final Path root;

    /**
     * Required input file suffix including its leading dot.
     */
    private final String inputExtension;

    /**
     * Snapshot functions in registration order.
     */
    private final Map<String, SnapshotFunction> snapshots = new LinkedHashMap<>();

    /**
     * Additional checks in registration order.
     */
    private final List<CaseCheck> checks = new ArrayList<>();

    /**
     * Optional error classifier for directory-segment assertions.
     */
    @Nullable
    private Predicate<String> errorPredicate;

    /**
     * Whether {@code ok} and {@code err} directory segments are interpreted.
     */
    private boolean errorsBySegment = true;

    /**
     * Whether conversion has started and mutation is permanently closed.
     */
    private boolean converted;

    /**
     * Creates an unconverted builder after validating the input extension.
     *
     * @param root unresolved input root
     * @param inputExtension input suffix including a leading dot
     * @throws NullPointerException if {@code root} or {@code inputExtension} is {@code null}
     * @throws IllegalArgumentException if the extension is blank, lacks a leading dot or contains a slash or line break
     */
    private GoldenDirectory(@NotNull final Path root, @NotNull final String inputExtension) {
        this.root = Objects.requireNonNull(root, "root");
        this.inputExtension = requireExtension(inputExtension);
    }

    /**
     * Creates a builder without touching the file system.
     *
     * @param root absolute or base-directory-relative input root
     * @param inputExtension non-blank input suffix beginning with {@code '.'}
     * @return a new single-use builder
     * @throws NullPointerException if {@code root} or {@code inputExtension} is {@code null}
     * @throws IllegalArgumentException if the extension is malformed
     */
    @NotNull
    @Contract("_, _ -> new")
    public static GoldenDirectory of(@NotNull final Path root, @NotNull final String inputExtension) {
        return new GoldenDirectory(root, inputExtension);
    }

    /**
     * Registers one snapshot kind in deterministic execution order.
     *
     * @param kind lower-case file extension without the dot
     * @param function thread-safe deterministic snapshot function
     * @return this builder
     * @throws NullPointerException if {@code kind} or {@code function} is {@code null}
     * @throws IllegalArgumentException if the kind is malformed, duplicates a prior kind or equals the input extension
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    public GoldenDirectory snapshot(@NotNull final String kind, @NotNull final SnapshotFunction function) {
        this.ensureOpen();
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(function, "function");
        if (!KIND.matcher(kind).matches()) {
            throw new IllegalArgumentException("invalid snapshot kind " + kind + "; expected [a-z][a-z0-9-]*");
        }
        if (("." + kind).equals(this.inputExtension)) {
            throw new IllegalArgumentException("snapshot kind " + kind + " equals input extension "
                    + this.inputExtension);
        }
        if (this.snapshots.putIfAbsent(kind, function) != null) {
            throw new IllegalArgumentException("snapshot kind already registered: " + kind);
        }
        return this;
    }

    /**
     * Appends an additional case check.
     *
     * @param check thread-safe check receiving the slash-separated relative path and input
     * @return this builder
     * @throws NullPointerException if {@code check} is {@code null}
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public GoldenDirectory check(@NotNull final CaseCheck check) {
        this.ensureOpen();
        this.checks.add(Objects.requireNonNull(check, "check"));
        return this;
    }

    /**
     * Configures the error classifier used by {@code ok} and {@code err} directory segments.
     *
     * @param hasErrors thread-safe predicate returning whether the exact input has at least one error
     * @return this builder
     * @throws NullPointerException if {@code hasErrors} is {@code null}
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public GoldenDirectory errorPredicate(@NotNull final Predicate<String> hasErrors) {
        this.ensureOpen();
        this.errorPredicate = Objects.requireNonNull(hasErrors, "hasErrors");
        return this;
    }

    /**
     * Enables or disables assertions derived from {@code ok} and {@code err} directory segments.
     *
     * @param enabled whether segment assertions are active
     * @return this builder
     * @throws IllegalStateException if conversion has started
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public GoldenDirectory errorsBySegment(final boolean enabled) {
        this.ensureOpen();
        this.errorsBySegment = enabled;
        return this;
    }

    /**
     * Resolves the configured root and builds the immutable test tree under the process-wide expectation mode.
     *
     * @return root group mirroring directories that contain accepted inputs
     * @throws IllegalStateException if conversion already occurred, the root is missing or not a directory, no work is
     *                               registered, the case limit is exceeded, or a segment assertion lacks a predicate
     * @throws UncheckedIOException if walking the root fails
     */
    @NotNull
    @Blocking
    public TestGroup toTests() {
        return this.toTests(ExpectMode.current(), BaseDirectory.current());
    }

    /**
     * Converts using an explicit mode and relative-path base for deterministic tests and runner integration.
     *
     * @param mode expectation mode captured by every generated case
     * @param baseDirectory base used only when the configured root is relative
     * @return root group mirroring directories that contain accepted inputs
     * @throws NullPointerException if {@code mode} or {@code baseDirectory} is {@code null}
     * @throws IllegalStateException if the builder or root violates the conversion contract
     * @throws UncheckedIOException if walking the root fails
     */
    @NotNull
    TestGroup toTests(@NotNull final ExpectMode mode, @NotNull final Path baseDirectory) {
        return this.toTests(mode, baseDirectory, MAX_CASES);
    }

    /**
     * Converts with an injected case limit used to exercise the bounded walk without creating a massive fixture tree.
     *
     * @param mode expectation mode captured by every generated case
     * @param baseDirectory base used for a relative root
     * @param maxCases maximum accepted input count for this conversion
     * @return immutable generated test tree
     * @throws NullPointerException if {@code mode} or {@code baseDirectory} is {@code null}
     * @throws IllegalStateException if the builder or root violates the conversion contract
     */
    @NotNull
    TestGroup toTests(@NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory,
            final int maxCases) {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(baseDirectory, "baseDirectory");
        this.ensureOpen();
        this.converted = true;
        if (this.snapshots.isEmpty() && this.checks.isEmpty()) {
            throw new IllegalStateException("golden directory requires at least one snapshot or check");
        }
        final Path resolved = (this.root.isAbsolute() ? this.root : baseDirectory.resolve(this.root)).normalize();
        if (!Files.exists(resolved)) {
            throw new IllegalStateException("golden directory does not exist: " + resolved);
        }
        if (!Files.isDirectory(resolved)) {
            throw new IllegalStateException("golden directory root is not a directory: " + resolved);
        }
        final List<String> inputs = CaseTrees.relativeFiles(
                resolved,
                path -> path.endsWith(this.inputExtension),
                maxCases);
        if (this.errorsBySegment && this.errorPredicate == null) {
            for (final String input : inputs) {
                if (segmentExpectation(input) != null) {
                    throw new IllegalStateException("golden case " + input
                            + " uses an ok/err segment but no errorPredicate is configured");
                }
            }
        }
        final List<String> orphans = this.orphans(resolved);
        final String rootName = resolved.getFileName() == null
                ? resolved.toString()
                : resolved.getFileName().toString();
        final TestGroup tree = CaseTrees.tree(
                rootName,
                inputs,
                relative -> this.caseFor(resolved, relative, mode, baseDirectory));
        if (orphans.isEmpty()) {
            return tree;
        }
        final List<de.splatgames.aether.nodes.testkit.TestNode> children = new ArrayList<>(tree.children());
        children.add(new TestCase("orphaned expectations", resolved.toUri(), () -> {
            throw new AssertionError("orphaned expectations:\n" + String.join("\n", orphans));
        }));
        return new TestGroup(tree.name(), tree.source(), children);
    }

    /**
     * Renders unresolved configuration without walking the file system.
     *
     * @return bounded builder rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "GoldenDirectory[root=" + this.root
                + ", inputExtension=" + this.inputExtension
                + ", kinds=" + this.snapshots.keySet() + ']';
    }

    /**
     * Creates one input case whose body re-reads the input at execution time.
     *
     * @param resolved absolute or base-resolved root
     * @param relative slash-separated input path
     * @param mode captured expectation mode
     * @param baseDirectory captured base for golden comparisons
     * @return generated leaf case
     */
    @NotNull
    private TestCase caseFor(@NotNull final Path resolved,
            @NotNull final String relative,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory) {
        final Path input = resolved.resolve(relative.replace('/', java.io.File.separatorChar));
        final int slash = relative.lastIndexOf('/');
        final String name = slash < 0 ? relative : relative.substring(slash + 1);
        return new TestCase(name, input.toUri(), () -> this.runCase(resolved, relative, input, mode, baseDirectory));
    }

    /**
     * Executes snapshots, checks and the optional directory-segment assertion in fixed order.
     *
     * @param root resolved golden root
     * @param relative slash-separated input path
     * @param inputPath concrete input file
     * @param mode captured expectation mode
     * @param baseDirectory captured relative-path base
     * @throws Exception if a registered callback fails
     * @throws AssertionError if an ok/err segment expectation is violated
     */
    private void runCase(@NotNull final Path root,
            @NotNull final String relative,
            @NotNull final Path inputPath,
            @NotNull final ExpectMode mode,
            @NotNull final Path baseDirectory) throws Exception {
        final String input = readInput(inputPath);
        for (final Map.Entry<String, SnapshotFunction> entry : this.snapshots.entrySet()) {
            final String actual = Objects.requireNonNull(entry.getValue().snapshot(input), "snapshot");
            final Path expectation = root.resolve(expectationPath(relative, this.inputExtension, entry.getKey()));
            GoldenFile.assertMatches(expectation, actual, mode, baseDirectory);
        }
        for (final CaseCheck check : this.checks) {
            check.check(relative, input);
        }
        final Boolean expectedErrors = this.errorsBySegment ? segmentExpectation(relative) : null;
        if (expectedErrors != null) {
            final boolean actualErrors = Objects.requireNonNull(this.errorPredicate).test(input);
            if (expectedErrors && !actualErrors) {
                throw new AssertionError(relative + ": expected at least one error");
            }
            if (!expectedErrors && actualErrors) {
                throw new AssertionError(relative + ": expected no errors");
            }
        }
    }

    /**
     * Finds snapshot files whose input sibling does not exist.
     *
     * @param root resolved golden root
     * @return sorted orphan relative paths
     */
    @NotNull
    private List<String> orphans(@NotNull final Path root) {
        if (this.snapshots.isEmpty()) {
            return List.of();
        }
        final List<String> result = new ArrayList<>();
        for (final String kind : this.snapshots.keySet()) {
            final String extension = "." + kind;
            final List<String> expectedFiles = CaseTrees.relativeFiles(
                    root,
                    path -> path.endsWith(extension),
                    Integer.MAX_VALUE);
            for (final String expectation : expectedFiles) {
                final String stem = expectation.substring(0, expectation.length() - extension.length());
                final Path input = root.resolve((stem + this.inputExtension).replace('/', java.io.File.separatorChar));
                if (!Files.isRegularFile(input, LinkOption.NOFOLLOW_LINKS)) {
                    result.add(expectation);
                }
            }
        }
        result.sort(String::compareTo);
        return List.copyOf(result);
    }

    /**
     * Maps an input relative path to the sibling extension for one snapshot kind.
     *
     * @param input input relative path
     * @param inputExtension configured input suffix
     * @param kind registered snapshot kind
     * @return slash-separated expectation relative path
     */
    @NotNull
    private static String expectationPath(@NotNull final String input,
            @NotNull final String inputExtension,
            @NotNull final String kind) {
        return input.substring(0, input.length() - inputExtension.length()) + '.' + kind;
    }

    /**
     * Returns the last ok/err directory segment's expected error state.
     *
     * @param relative slash-separated input path
     * @return {@code true} for {@code err}, {@code false} for {@code ok}, or {@code null}
     */
    @Nullable
    private static Boolean segmentExpectation(@NotNull final String relative) {
        final String[] segments = relative.split("/", -1);
        Boolean result = null;
        for (int index = 0; index < segments.length - 1; index++) {
            if (segments[index].equals("err")) {
                result = Boolean.TRUE;
            } else if (segments[index].equals("ok")) {
                result = Boolean.FALSE;
            }
        }
        return result;
    }

    /**
     * Strictly decodes one bounded input file without normalizing its text.
     *
     * @param path input file path
     * @return exact decoded UTF-8 text
     * @throws IllegalStateException if the byte length exceeds {@value #MAX_INPUT_BYTES}
     * @throws UncheckedIOException if reading or strict decoding fails
     */
    @NotNull
    private static String readInput(@NotNull final Path path) {
        try {
            final long size = Files.size(path);
            if (size > MAX_INPUT_BYTES) {
                throw new IllegalStateException("golden input " + path + " has " + size
                        + " bytes, more than the limit of " + MAX_INPUT_BYTES);
            }
            final byte[] bytes = Files.readAllBytes(path);
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (final CharacterCodingException exception) {
            throw new UncheckedIOException("golden input is not valid UTF-8: " + path, exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read golden input " + path, exception);
        }
    }

    /**
     * Validates an input extension once at builder creation.
     *
     * @param extension proposed extension
     * @return validated extension
     * @throws NullPointerException if {@code extension} is {@code null}
     * @throws IllegalArgumentException if the extension violates the public contract
     */
    @NotNull
    private static String requireExtension(@NotNull final String extension) {
        Objects.requireNonNull(extension, "inputExtension");
        if (extension.isBlank() || !extension.startsWith(".")
                || extension.indexOf('/') >= 0 || extension.indexOf('\\') >= 0
                || extension.indexOf('\n') >= 0 || extension.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("invalid input extension " + extension);
        }
        return extension;
    }

    /**
     * Rejects every builder mutation or conversion after conversion starts.
     *
     * @throws IllegalStateException if conversion has started
     */
    private void ensureOpen() {
        if (this.converted) {
            throw new IllegalStateException("golden directory builder was already converted to tests");
        }
    }
}
