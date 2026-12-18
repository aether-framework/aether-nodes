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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves an immutable map of normalized {@code mem:/} source resources without host I/O.
 *
 * <p>Keys are absolute slash-separated paths. Construction normalizes dot segments and rejects two keys that select
 * one canonical identity. Text values are converted once to immutable source text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#inMemory(Map)
 */
final class InMemoryResolver implements ResourceResolver {

    /**
     * Hierarchical root used to normalize absolute in-memory paths.
     */
    @NotNull
    private static final ResourceId ROOT = ResourceId.parse("mem:/");

    /**
     * Canonical immutable source contents indexed by resource identity.
     */
    @NotNull
    private final Map<ResourceId, SourceText> files;

    /**
     * Validates, canonicalizes and copies all configured files.
     *
     * @param files absolute in-memory paths mapped to exact decoded text
     * @throws NullPointerException if {@code files}, a key or a value is {@code null}
     * @throws IllegalArgumentException if a key is empty, relative, contains NUL or collides after normalization
     */
    InMemoryResolver(@NotNull final Map<String, String> files) {
        Objects.requireNonNull(files, "files");
        final Map<ResourceId, SourceText> copied = new HashMap<>();
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            final String key = Objects.requireNonNull(entry.getKey(), "files contains a null key");
            final String value = Objects.requireNonNull(entry.getValue(), "files[" + key + "]");
            if (key.isEmpty()) {
                throw new IllegalArgumentException("in-memory path must not be empty");
            }
            if (key.charAt(0) != '/') {
                throw new IllegalArgumentException("in-memory path must start with '/': " + key);
            }
            if (key.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("in-memory path must not contain a NUL character");
            }
            final ResourceId id = Objects.requireNonNull(ROOT.resolve(key), "in-memory root is not hierarchical");
            final SourceText previous = copied.put(id, SourceText.of(id.canonical(), value));
            if (previous != null) {
                throw new IllegalArgumentException("duplicate canonical in-memory resource: " + id.canonical());
            }
        }
        this.files = Map.copyOf(copied);
    }

    /**
     * Resolves absolute, relative and canonical {@code mem:} requests against the immutable map.
     * Hierarchical {@code mem:} requests remove dot segments just like slash-leading requests.
     *
     * @param request the in-memory path or identity to resolve
     * @param base the containing in-memory resource for a relative request
     * @return a found identity, the single missing candidate or a validation failure
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        if (request.isEmpty()) {
            return new ResourceLookup.Invalid("empty request");
        }
        if (request.indexOf('\0') >= 0) {
            return new ResourceLookup.Invalid("request contains a NUL character");
        }

        final ResourceId candidate;
        final int delimiter = schemeDelimiter(request);
        if (delimiter >= 0) {
            final String scheme = request.substring(0, delimiter);
            if (!"mem".equals(scheme)) {
                return new ResourceLookup.Invalid("unsupported scheme: " + scheme);
            }
            try {
                final ResourceId parsed = ResourceId.parse(request);
                candidate = parsed.isHierarchical()
                        ? Objects.requireNonNull(ROOT.resolve(request.substring(delimiter + 1)),
                        "in-memory root is not hierarchical")
                        : parsed;
            } catch (final IllegalArgumentException ignored) {
                return new ResourceLookup.Invalid("invalid path: " + request);
            }
        } else if (request.charAt(0) == '/') {
            candidate = Objects.requireNonNull(ROOT.resolve(request), "in-memory root is not hierarchical");
        } else {
            if (base == null) {
                return new ResourceLookup.Invalid("relative request without an including resource");
            }
            if (!"mem".equals(base.scheme())) {
                return new ResourceLookup.Invalid(
                        "including resource is not an in-memory resource: " + base.canonical());
            }
            final ResourceId parent = base.parent();
            if (parent == null) {
                return new ResourceLookup.Invalid("including resource has no directory: " + base.canonical());
            }
            candidate = Objects.requireNonNull(parent.resolve(request), "in-memory parent is not hierarchical");
        }

        if (this.files.containsKey(candidate)) {
            return new ResourceLookup.Found(candidate);
        }
        return new ResourceLookup.NotFound(List.of(candidate.canonical()));
    }

    /**
     * Returns immutable configured text for a canonical {@code mem:} identity.
     *
     * <p>Text did not originate as bytes, so a successful result records UTF-8 as its write-back encoding and reports
     * no malformed-input replacement. The configured source loader's byte limit does not apply.
     *
     * @param resource the in-memory identity to load
     * @param cancellation the token checked before map access
     * @return configured text or an I/O-shaped missing or wrong-scheme failure
     * @throws NullPointerException if {@code resource} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (!"mem".equals(resource.scheme())) {
            return failure(resource.canonical(), "not an in-memory resource: " + resource.canonical());
        }
        final SourceText text = this.files.get(resource);
        if (text == null) {
            return failure(resource.canonical(), "no such file");
        }
        return new LoadResult.Loaded(text, StandardCharsets.UTF_8, false);
    }

    /**
     * Creates an I/O-shaped loading failure without replacement text.
     *
     * @param name the problem display name
     * @param detail the stable failure detail
     * @return the failed loading result
     */
    @NotNull
    private static LoadResult.Failed failure(@NotNull final String name, @NotNull final String detail) {
        return new LoadResult.Failed(new LoadProblem(name, LoadProblem.Kind.IO, -1, detail), null);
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
}
