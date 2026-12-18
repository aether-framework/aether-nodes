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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.UncheckedIOException;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Identifies one compiler implementation for diagnostics and content-addressed build keys.
 *
 * <p>The lower-case {@linkplain #language() language} is the command name used by help, SARIF and internal-error report
 * files. The {@linkplain #version() version} is a single printable line. The implementation digest changes when any
 * supplied compiler code source changes, without embedding an absolute path.
 *
 * <h2>Creating an identity from code</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=compilerIdentityOf :
 * final CompilerIdentity identity = CompilerIdentity.of(
 *         "calc", "1.0.0", DriverSnippets.class);
 * }
 * <!-- @formatter:on -->
 *
 * <p>Values are immutable and thread-safe. Code-source hashing is thread-safe and may perform blocking file I/O.
 *
 * @param language lower-case language name matching {@code [a-z][a-z0-9-]{0,63}}
 * @param version one-line version of 1 to 256 printable characters
 * @param implementationDigest content identity of the compiler implementation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompilerDriver#builder(CompilerIdentity)
 */
public record CompilerIdentity(@NotNull String language,
        @NotNull String version,
        @NotNull Digest implementationDigest) {

    /**
     * Validates the stable language-name grammar.
     */
    @NotNull
    private static final Pattern LANGUAGE = Pattern.compile("[a-z][a-z0-9-]{0,63}");

    /**
     * Validates language, version and digest components before publishing the immutable value.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code language} or {@code version} does not satisfy its documented grammar
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CompilerIdentity {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(implementationDigest, "implementationDigest");
        if (!LANGUAGE.matcher(language).matches()) {
            throw new IllegalArgumentException("language must match [a-z][a-z0-9-]{0,63}: " + language);
        }
        if (version.isEmpty() || version.length() > 256) {
            throw new IllegalArgumentException("version length must be between 1 and 256 characters");
        }
        for (int index = 0; index < version.length(); index++) {
            final char character = version.charAt(index);
            if (character < 0x20 || character == 0x7f) {
                throw new IllegalArgumentException("version contains a control character at index " + index);
            }
        }
    }

    /**
     * Identifies compiler code through the file code sources or class-file resources of anchor classes.
     *
     * <p>Anchor order and duplicate anchors do not affect the result. A regular-file code source is rehashed after its
     * size or modification time changes. A class directory is hashed once per JVM because already loaded classes do not
     * change when files in that directory change. A class directory may contain at most 1,048,576 regular files.
     *
     * @param language lower-case language name matching {@code [a-z][a-z0-9-]{0,63}}
     * @param version one-line version of 1 to 256 printable characters
     * @param anchors one or more classes loaded from the compiler implementation
     * @return immutable compiler identity derived from the distinct anchor contents
     * @throws NullPointerException if an argument or anchor element is {@code null}
     * @throws IllegalArgumentException if there is no anchor, an identity component is invalid, an anchor has no
     *         readable code source or class resource, or a class directory exceeds 1,048,576 regular files
     * @throws UncheckedIOException if a code source cannot be read
     */
    @Blocking
    @NotNull
    public static CompilerIdentity of(@NotNull final String language,
            @NotNull final String version,
            @NotNull final Class<?> @NotNull ... anchors) {
        Objects.requireNonNull(anchors, "anchors");
        if (anchors.length == 0) {
            throw new IllegalArgumentException("anchors must not be empty");
        }
        for (int index = 0; index < anchors.length; index++) {
            Objects.requireNonNull(anchors[index], "anchors[" + index + "]");
        }
        return new CompilerIdentity(language, version, CodeSources.digest(anchors));
    }
}
