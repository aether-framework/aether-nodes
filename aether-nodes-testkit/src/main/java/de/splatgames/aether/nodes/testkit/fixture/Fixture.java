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

package de.splatgames.aether.nodes.testkit.fixture;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Parses source-oriented fixture markup into immutable virtual files, annotations and cursor positions.
 *
 * <p>Headers, annotation lines and cursor markers are removed from each file's text. Every offset is a zero-based
 * UTF-16 code-unit index into that stripped text. Caret annotations retain their physical source-line alignment, so a
 * caret after a cursor marker targets the corresponding stripped-text column. File order follows header order;
 * annotations retain their physical fixture order. Malformed fixture markup is test-author misuse and fails with an
 * {@link IllegalArgumentException} naming the one-based fixture line.
 *
 * <h2>Diagnostic annotations</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fixtureDiagnostic :
 * final Fixture fixture = Fixture.parse("""
 *         port =
 *               ^ error[PARSE_MISSING]: expected a value
 *         """);
 * final FixtureAnnotation annotation = fixture.single().annotations().getFirst();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Virtual files</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fixtureMultiFile :
 * final Fixture fixture = Fixture.parse("""
 *         //- /main.tiny role:source
 *         include helper
 *         //- /helper.tiny
 *         value = 42
 *         """);
 * final FixtureFile helper = fixture.file("/helper.tiny");
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cursors and selections</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fixtureCursor :
 * final Fixture fixture = Fixture.parse("call($0value$0)");
 * final FixtureSelection selection = fixture.selection();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits and cost</h2>
 * Parsing takes linear time in the supplied in-memory text and accepts at most {@value #MAX_TEXT_LENGTH} UTF-16 code
 * units. It has no cancellation overload because callers already hold the complete bounded fixture string.
 *
 * <h2>Thread safety</h2>
 * Parsed fixtures and their files are immutable and thread-safe. Fixtures use identity equality because each is one
 * parse result rather than a standalone structural value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixtureSyntax
 * @see FixtureAnnotation
 */
public final class Fixture {

    /**
     * Maximum accepted fixture length in UTF-16 code units.
     */
    public static final int MAX_TEXT_LENGTH = 16_777_216;

    /**
     * Files in header order, including an optional leading default file.
     */
    private final List<FixtureFile> files;

    /**
     * Syntax that interpreted the fixture text.
     */
    private final FixtureSyntax syntax;

    /**
     * Freezes the parser result.
     *
     * @param files files in fixture order
     * @param syntax syntax used for parsing
     * @throws NullPointerException if an argument or file is {@code null}
     */
    Fixture(@NotNull final List<FixtureFile> files, @NotNull final FixtureSyntax syntax) {
        this.files = List.copyOf(Objects.requireNonNull(files, "files"));
        this.syntax = Objects.requireNonNull(syntax, "syntax");
    }

    /**
     * Parses fixture text with {@link FixtureSyntax#defaults()}.
     *
     * @param text complete fixture text
     * @return a new immutable parsed fixture
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text exceeds {@value #MAX_TEXT_LENGTH} UTF-16 code units or contains
     *                                  malformed fixture markup
     */
    @NotNull
    @Contract("_ -> new")
    public static Fixture parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return parse(text, FixtureSyntax.defaults());
    }

    /**
     * Parses fixture text with an explicit immutable marker set.
     *
     * @param text complete fixture text
     * @param syntax marker set used for headers, annotations and cursors
     * @return a new immutable parsed fixture
     * @throws NullPointerException if {@code text} or {@code syntax} is {@code null}
     * @throws IllegalArgumentException if the text exceeds {@value #MAX_TEXT_LENGTH} UTF-16 code units or contains
     *                                  malformed fixture markup
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Fixture parse(@NotNull final String text, @NotNull final FixtureSyntax syntax) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(syntax, "syntax");
        return FixtureParser.parse(text, syntax);
    }

    /**
     * Returns immutable files in header order.
     *
     * <p>When source or annotation text precedes the first header, the default file is first. A fixture with no header
     * always contains exactly one default file, including an empty fixture.
     *
     * @return ordered immutable files
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<FixtureFile> files() {
        return this.files;
    }

    /**
     * Returns the file having the exact virtual path.
     *
     * @param path exact case-sensitive virtual path
     * @return the matching parsed file
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if no file has {@code path}; the message lists known paths
     */
    @NotNull
    @Contract(pure = true)
    public FixtureFile file(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        for (final FixtureFile file : this.files) {
            if (file.path().equals(path)) {
                return file;
            }
        }
        final List<String> paths = this.files.stream().map(FixtureFile::path).toList();
        throw new IllegalArgumentException("unknown fixture file " + path + "; known paths: " + paths);
    }

    /**
     * Returns the only file in a single-file fixture.
     *
     * @return the sole parsed file
     * @throws IllegalStateException if the fixture contains zero or more than one file
     */
    @NotNull
    @Contract(pure = true)
    public FixtureFile single() {
        if (this.files.size() != 1) {
            throw new IllegalStateException("expected exactly one fixture file, found " + this.files.size());
        }
        return this.files.getFirst();
    }

    /**
     * Returns the sole cursor marker across all files.
     *
     * @return file path and stripped-text cursor offset
     * @throws IllegalStateException if the fixture contains other than exactly one cursor marker
     */
    @NotNull
    @Contract(pure = true)
    public FixturePosition cursor() {
        final List<FixturePosition> cursors = this.allCursors();
        if (cursors.size() != 1) {
            throw new IllegalStateException("expected exactly one fixture cursor, found " + cursors.size());
        }
        return cursors.getFirst();
    }

    /**
     * Returns the selection delimited by exactly two cursor markers in one file.
     *
     * @return half-open range from the first marker to the second
     * @throws IllegalStateException if the fixture does not contain exactly two cursors or they belong to different
     *                               files
     */
    @NotNull
    @Contract(pure = true)
    public FixtureSelection selection() {
        final List<FixturePosition> cursors = this.allCursors();
        if (cursors.size() != 2) {
            throw new IllegalStateException("expected exactly two fixture cursors, found " + cursors.size());
        }
        final FixturePosition first = cursors.get(0);
        final FixturePosition second = cursors.get(1);
        if (!first.path().equals(second.path())) {
            throw new IllegalStateException("fixture selection cursors belong to different files: "
                    + first.path() + " and " + second.path());
        }
        return new FixtureSelection(first.path(), TextRange.of(first.offset(), second.offset()));
    }

    /**
     * Returns annotations with an exact tag across all files.
     *
     * <p>Files are visited in fixture order and each file retains its annotation order.
     *
     * @param tag exact case-sensitive annotation tag
     * @return immutable ordered annotations
     * @throws NullPointerException if {@code tag} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<FixtureAnnotation> annotations(@NotNull final String tag) {
        Objects.requireNonNull(tag, "tag");
        final List<FixtureAnnotation> matching = new ArrayList<>();
        for (final FixtureFile file : this.files) {
            matching.addAll(file.annotations(tag));
        }
        return List.copyOf(matching);
    }

    /**
     * Returns the marker set used to parse the fixture.
     *
     * @return immutable parsing syntax
     */
    @NotNull
    @Contract(pure = true)
    public FixtureSyntax syntax() {
        return this.syntax;
    }

    /**
     * Renders bounded file, annotation and cursor counts without source text.
     *
     * @return bounded fixture rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        int annotations = 0;
        int cursors = 0;
        for (final FixtureFile file : this.files) {
            annotations += file.annotations().size();
            cursors += file.cursorOffsets().size();
        }
        return "Fixture[files=" + this.files.size()
                + ", annotations=" + annotations
                + ", cursors=" + cursors + ']';
    }

    /**
     * Collects cursor positions in file and source scan order.
     *
     * @return immutable cursor positions
     */
    @NotNull
    private List<FixturePosition> allCursors() {
        final List<FixturePosition> result = new ArrayList<>();
        for (final FixtureFile file : this.files) {
            for (final int offset : file.cursorOffsets()) {
                result.add(new FixturePosition(file.path(), offset));
            }
        }
        return List.copyOf(result);
    }
}
