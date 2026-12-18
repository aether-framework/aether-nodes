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

package de.splatgames.aether.nodes.source.resource;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes file-system resolution and loading against a fixed isolated sandbox.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileSystemResolverFuzzTest {

    /**
     * Fixed real root shared by regression and fuzz invocations.
     */
    @NotNull
    private static final Path ROOT = createSandbox();

    /**
     * Existing in-root file used as the optional containing resource.
     */
    @NotNull
    private static final ResourceId BASE = ResourceId.file(ROOT.resolve("main.cfg"));

    /**
     * Resolver whose only allowed root is the fixed sandbox.
     */
    @NotNull
    private static final ResourceResolver RESOLVER = ResourceResolvers.directory(ROOT);

    @FuzzTest
    @DisplayName("arbitrary requests never resolve or load outside the fixed allowed root")
    void resolveStaysInsideRoots(@NotNull final FuzzedDataProvider data) throws IOException {
        final boolean withBase = data.consumeBoolean();
        final String request = data.consumeRemainingAsString();
        final ResourceLookup lookup = RESOLVER.resolve(request, withBase ? BASE : null);
        final ResourceLookup repeated = RESOLVER.resolve(request, withBase ? BASE : null);
        if (!lookup.equals(repeated)) {
            throw new AssertionError("repeated resolution produced a different result");
        }

        switch (lookup) {
            case ResourceLookup.Found found -> checkFound(found.resource());
            case ResourceLookup.NotFound missing -> {
                if (missing.tried() == null) {
                    throw new AssertionError("not-found result has a null candidate list");
                }
            }
            case ResourceLookup.Denied denied -> checkReason(denied.reason());
            case ResourceLookup.Invalid invalid -> checkReason(invalid.reason());
        }
        final ResourceId loadResource = resourceForLoad(request, withBase ? BASE : null, lookup);
        if (loadResource != null) {
            checkLoad(loadResource);
        }
    }

    /**
     * Validates that one found identity stays inside the sandbox.
     *
     * @param resource the found file-system resource
     * @throws IOException if real-path verification fails
     */
    private static void checkFound(@NotNull final ResourceId resource) throws IOException {
        final Path path = resource.toPath();
        if (path == null) {
            throw new AssertionError("found identity has no file-system path");
        }
        final Path real = path.toRealPath();
        if (!real.startsWith(ROOT)) {
            throw new AssertionError("found identity escaped the allowed root: " + real);
        }
    }

    /**
     * Reconstructs the file identity supplied to {@link ResourceResolver#load(ResourceId, Cancellation)} for a fuzz
     * request whenever the request has a file-system representation.
     *
     * @param request the original fuzz request
     * @param base the optional original including resource
     * @param lookup the preceding lookup result
     * @return the same candidate or found identity for loading, or {@code null} when no file identity exists
     */
    @Nullable
    private static ResourceId resourceForLoad(@NotNull final String request, @Nullable final ResourceId base,
                                               @NotNull final ResourceLookup lookup) {
        return switch (lookup) {
            case ResourceLookup.Found found -> found.resource();
            case ResourceLookup.NotFound missing -> missing.tried().isEmpty()
                    ? requestResource(request, base)
                    : ResourceId.parse(missing.tried().getFirst());
            case ResourceLookup.Denied denied -> requestResource(request, base);
            case ResourceLookup.Invalid invalid -> requestResource(request, base);
        };
    }

    /**
     * Converts a file-shaped request to the exact lexical resource supplied to direct loading.
     *
     * @param request the original fuzz request
     * @param base the optional original including resource
     * @return a file identity, or {@code null} for a request without a representable file identity
     */
    @Nullable
    private static ResourceId requestResource(@NotNull final String request, @Nullable final ResourceId base) {
        try {
            final int delimiter = schemeDelimiter(request);
            if (delimiter >= 0) {
                if (!"file".equalsIgnoreCase(request.substring(0, delimiter))) {
                    return null;
                }
                final ResourceId id = ResourceId.of(URI.create(request));
                return id.toPath() == null ? null : id;
            }
            final Path path;
            if (base == null) {
                path = Path.of(request);
                if (!path.isAbsolute()) {
                    return null;
                }
            } else {
                if (!"file".equals(base.scheme())) {
                    return null;
                }
                final ResourceId parent = base.parent();
                if (parent == null || parent.toPath() == null) {
                    return null;
                }
                path = parent.toPath().resolve(request);
            }
            return ResourceId.file(path);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Loads a request-derived identity and verifies that success never came from outside the sandbox.
     *
     * @param resource the direct-loading identity
     * @throws IOException if real-path verification fails after a successful load
     */
    private static void checkLoad(@NotNull final ResourceId resource) throws IOException {
        final LoadResult result = RESOLVER.load(resource, Cancellation.NONE);
        if (result instanceof LoadResult.Loaded) {
            final Path path = resource.toPath();
            if (path == null) {
                throw new AssertionError("loaded identity has no file-system path");
            }
            final Path real = path.toRealPath();
            if (!real.startsWith(ROOT)) {
                throw new AssertionError("loaded identity escaped the allowed root: " + real);
            }
        }
    }

    /**
     * Finds a syntactically valid request scheme delimiter while preserving drive-letter-shaped paths.
     *
     * @param request the request to inspect
     * @return the delimiter index, or {@code -1} when no scheme is present
     */
    private static int schemeDelimiter(@NotNull final String request) {
        final int delimiter = request.indexOf(':');
        if (delimiter < 2 || !isAsciiLetter(request.charAt(0))) {
            return -1;
        }
        for (int index = 1; index < delimiter; index++) {
            final char character = request.charAt(index);
            if (!isAsciiLetter(character) && !isAsciiDigit(character)
                    && character != '+' && character != '.' && character != '-') {
                return -1;
            }
        }
        return delimiter;
    }

    /**
     * Reports whether a character is an ASCII letter.
     *
     * @param character the character to inspect
     * @return {@code true} for an upper- or lower-case ASCII letter
     */
    private static boolean isAsciiLetter(final char character) {
        return (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z');
    }

    /**
     * Reports whether a character is an ASCII decimal digit.
     *
     * @param character the character to inspect
     * @return {@code true} for {@code 0} through {@code 9}
     */
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Rejects empty refusal and validation reasons.
     *
     * @param reason the stable resolver reason
     */
    private static void checkReason(@NotNull final String reason) {
        if (reason.isEmpty()) {
            throw new AssertionError("resolver returned an empty reason");
        }
    }

    /**
     * Creates one bounded temporary sandbox and its known files.
     *
     * @return the sandbox's real root
     * @throws ExceptionInInitializerError if the sandbox cannot be created
     */
    @NotNull
    private static Path createSandbox() {
        try {
            final Path root = Files.createTempDirectory("aether-resource-fuzz-").toRealPath();
            final Path sub = Files.createDirectory(root.resolve("sub"));
            Files.writeString(root.resolve("main.cfg"), "main");
            Files.writeString(sub.resolve("b.cfg"), "b");
            root.toFile().deleteOnExit();
            sub.toFile().deleteOnExit();
            root.resolve("main.cfg").toFile().deleteOnExit();
            sub.resolve("b.cfg").toFile().deleteOnExit();
            return root;
        } catch (final IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
