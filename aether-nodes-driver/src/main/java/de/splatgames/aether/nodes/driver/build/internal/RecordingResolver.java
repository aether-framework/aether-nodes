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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.JsonWriter;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.DirectoryEntry;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ListingResult;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Wraps a build resource snapshot and records stable fingerprints of every observable answer.
 *
 * <p>File identities below source roots use logical root ids rather than absolute host paths. The first containing root
 * in declaration order wins. Environment access is answered from the build's explicit environment snapshot and is not
 * subject to the file resolver's allow-list.
 *
 * <p>The wrapped resolver grants the real path of a source root only. A root can be spelled through a symbolic link, or
 * through a short name on Windows. Paths below such a root are passed on with the real path, and answers come back in
 * the spelling of the root, so a build works the same under both names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingResolver implements ResourceResolver {

    /**
     * Wrapped memoizing resolver.
     */
    @NotNull
    private final ResourceResolver delegate;

    /**
     * Normalized source roots in declaration order.
     */
    @NotNull
    private final List<Root> roots;

    /**
     * Explicit environment snapshot.
     */
    @NotNull
    private final Map<String, String> environment;

    /**
     * Job-local input recorder.
     */
    @NotNull
    private final InputRecorder recorder;

    /**
     * Creates a recording view.
     *
     * @param delegate build resource snapshot
     * @param roots source roots in declaration order
     * @param workingDirectory absolute normalized working directory
     * @param environment explicit environment snapshot
     * @param recorder job recorder
     * @throws NullPointerException if an argument or collection element is {@code null}
     */
    RecordingResolver(@NotNull final ResourceResolver delegate,
            @NotNull final List<SourceRoot> roots,
            @NotNull final Path workingDirectory,
            @NotNull final Map<String, String> environment,
            @NotNull final InputRecorder recorder) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(roots, "roots");
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        final List<Root> normalized = new ArrayList<>(roots.size());
        for (final SourceRoot root : roots) {
            final SourceRoot required = Objects.requireNonNull(root, "root");
            final Path directory = required.directory().isAbsolute()
                    ? required.directory().normalize()
                    : workingDirectory.resolve(required.directory()).normalize();
            normalized.add(new Root(required.id(), directory, realPath(directory)));
        }
        this.roots = List.copyOf(normalized);
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        this.recorder = Objects.requireNonNull(recorder, "recorder");
    }

    /**
     * Resolves and fingerprints one request.
     *
     * @param request resource request
     * @param base containing resource or {@code null}
     * @return delegate result
     * @throws NullPointerException if {@code request} is {@code null}
     */
    @NotNull
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        final ResourceLookup result = this.lookup(request, base);
        final JsonWriter arguments = JsonWriter.compact().beginArray();
        if (base == null) {
            arguments.nullValue();
        } else {
            arguments.value(this.reference(base));
        }
        arguments.value(request).endArray();
        final String name = "resolve " + arguments.toJson();
        final String outcome = switch (result) {
            case ResourceLookup.Found found -> "found " + this.reference(found.resource());
            case ResourceLookup.NotFound _ -> "not-found";
            case ResourceLookup.Denied _ -> "denied";
            case ResourceLookup.Invalid _ -> "invalid";
        };
        this.recorder.file(name, textDigest(outcome));
        return result;
    }

    /**
     * Loads and fingerprints one resource.
     *
     * @param resource canonical resource identity
     * @param cancellation cancellation token
     * @return delegate result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        final LoadResult result = this.delegate.load(this.granted(resource), cancellation);
        final Digest digest = switch (result) {
            case LoadResult.Loaded loaded -> TextDigest.of(loaded.text(), cancellation);
            case LoadResult.Failed failed -> textDigest(
                    "failed " + failed.problem().kind().name().toLowerCase(Locale.ROOT));
        };
        this.recorder.file("load " + this.reference(resource), digest);
        return result;
    }

    /**
     * Lists and fingerprints one directory.
     *
     * @param directory canonical directory identity
     * @param cancellation cancellation token
     * @return delegate result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        final ListingResult result = this.listing(directory, cancellation);
        final String outcome = switch (result) {
            case ListingResult.Listed listed -> listingText(listed.entries());
            case ListingResult.Denied _ -> "failed denied";
            case ListingResult.Failed _ -> "failed failure";
        };
        this.recorder.file("list " + this.reference(directory), textDigest(outcome));
        return result;
    }

    /**
     * Returns and records an explicit environment answer.
     *
     * @param name environment name
     * @return present or absent result
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("environment name must not be empty");
        }
        final String value = this.environment.get(name);
        this.recorder.environment(name, value);
        return value == null ? new EnvironmentValue.Absent() : new EnvironmentValue.Present(value);
    }

    /**
     * Replays one recorded file operation and computes its current fingerprint.
     *
     * @param name recorded operation name
     * @param cancellation cancellation token
     * @return current digest, or {@code null} when the name is malformed or names an unavailable root
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    Digest replay(@NotNull final String name, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(cancellation, "cancellation");
        if (name.startsWith("load ")) {
            final ResourceId resource = this.parseReference(name.substring(5));
            if (resource == null) {
                return null;
            }
            final LoadResult result = this.delegate.load(this.granted(resource), cancellation);
            return switch (result) {
                case LoadResult.Loaded loaded -> TextDigest.of(loaded.text(), cancellation);
                case LoadResult.Failed failed -> textDigest(
                        "failed " + failed.problem().kind().name().toLowerCase(Locale.ROOT));
            };
        }
        if (name.startsWith("list ")) {
            final ResourceId directory = this.parseReference(name.substring(5));
            if (directory == null) {
                return null;
            }
            final ListingResult result = this.listing(directory, cancellation);
            final String outcome = switch (result) {
                case ListingResult.Listed listed -> listingText(listed.entries());
                case ListingResult.Denied _ -> "failed denied";
                case ListingResult.Failed _ -> "failed failure";
            };
            return textDigest(outcome);
        }
        if (!name.startsWith("resolve ")) {
            return null;
        }
        final JsonValue parsed;
        try {
            parsed = Json.parse(name.substring(8));
        } catch (final RuntimeException _) {
            return null;
        }
        if (!(parsed instanceof JsonArray array) || array.size() != 2
                || !(array.get(1) instanceof JsonString request)) {
            return null;
        }
        final ResourceId base;
        if (array.get(0) == JsonNull.INSTANCE) {
            base = null;
        } else if (array.get(0) instanceof JsonString text) {
            base = this.parseReference(text.value());
            if (base == null) {
                return null;
            }
        } else {
            return null;
        }
        final ResourceLookup result = this.lookup(request.value(), base);
        final String outcome = switch (result) {
            case ResourceLookup.Found found -> "found " + this.reference(found.resource());
            case ResourceLookup.NotFound _ -> "not-found";
            case ResourceLookup.Denied _ -> "denied";
            case ResourceLookup.Invalid _ -> "invalid";
        };
        return textDigest(outcome);
    }

    /**
     * Reports whether the active job recorded a load of one resource.
     *
     * @param resource resource identity
     * @return whether the recorder contains the corresponding load operation
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    boolean hasRecordedLoad(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        return this.recorder.hasFile("load " + this.reference(resource));
    }

    /**
     * Loads through the build snapshot without recording a verification or replay operation.
     *
     * @param resource resource identity
     * @param cancellation cancellation token
     * @return snapshot load result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    LoadResult loadUnrecorded(@NotNull final ResourceId resource,
            @NotNull final Cancellation cancellation) {
        return this.delegate.load(
                this.granted(Objects.requireNonNull(resource, "resource")),
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Reports whether a resource has a logical root-relative spelling.
     *
     * @param resource resource identity
     * @return whether the file lies below a declared source root
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    boolean isRootRelative(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        if (!"file".equals(resource.scheme())) {
            return false;
        }
        final Path path = resource.toPath().toAbsolutePath().normalize();
        for (final Root root : this.roots) {
            if (path.startsWith(root.directory())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Converts a resource to a stable root-relative or canonical spelling.
     *
     * @param resource resource identity
     * @return stable reference
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    String reference(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        if ("file".equals(resource.scheme())) {
            final Path path = resource.toPath().toAbsolutePath().normalize();
            for (final Root root : this.roots) {
                if (path.startsWith(root.directory())) {
                    return root.id() + ':' + root.directory().relativize(path).toString()
                            .replace(File.separatorChar, '/');
                }
            }
        }
        return resource.canonical();
    }

    /**
     * Reconstructs a resource identity from a recorded reference.
     *
     * @param reference recorded root-relative or canonical reference
     * @return resource identity, or {@code null} when malformed
     * @throws NullPointerException if {@code reference} is {@code null}
     */
    @Nullable
    ResourceId parseReference(@NotNull final String reference) {
        Objects.requireNonNull(reference, "reference");
        final int separator = reference.indexOf(':');
        if (separator > 0) {
            final String rootId = reference.substring(0, separator);
            for (final Root root : this.roots) {
                if (root.id().equals(rootId)) {
                    final String relative = reference.substring(separator + 1);
                    try {
                        final Path resolved = root.directory().resolve(relative).normalize();
                        if (!resolved.startsWith(root.directory())) {
                            return null;
                        }
                        return ResourceId.file(resolved);
                    } catch (final RuntimeException _) {
                        return null;
                    }
                }
            }
        }
        try {
            return ResourceId.parse(reference);
        } catch (final IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Serializes a sorted listing to its canonical fingerprint text.
     *
     * @param entries sorted listing entries
     * @return canonical listing text
     */
    @NotNull
    private static String listingText(@NotNull final List<DirectoryEntry> entries) {
        final StringBuilder text = new StringBuilder();
        for (final DirectoryEntry entry : entries) {
            text.append(entry.name()).append('\t')
                    .append(entry.directory() ? "directory" : "file").append('\n');
        }
        return text.toString();
    }

    /**
     * Hashes stable text after escaping lone surrogates so strict UTF-8 always succeeds.
     *
     * @param text text to fingerprint
     * @return SHA-256 digest
     */
    @NotNull
    private static Digest textDigest(@NotNull final String text) {
        final StringBuilder escaped = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (Character.isHighSurrogate(value)
                    && index + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(index + 1))) {
                escaped.append(value).append(text.charAt(++index));
            } else if (Character.isSurrogate(value)) {
                escaped.append("\\u");
                final String hex = Integer.toHexString(value);
                escaped.append("0".repeat(4 - hex.length())).append(hex);
            } else {
                escaped.append(value);
            }
        }
        return Digest.of(StrictUtf8.encode(escaped));
    }

    /**
     * Resolves one request below the granted roots and returns the answer in the spelling of the source roots.
     *
     * @param request request as written
     * @param base including resource, or {@code null}
     * @return the answer of the wrapped resolver
     */
    @NotNull
    private ResourceLookup lookup(@NotNull final String request, @Nullable final ResourceId base) {
        final ResourceLookup result = this.delegate.resolve(
                this.grantedRequest(request), base == null ? null : this.granted(base));
        return result instanceof ResourceLookup.Found found
                ? new ResourceLookup.Found(this.spelled(found.resource())) : result;
    }

    /**
     * Lists one directory below the granted roots and returns the entries in the spelling of the source roots.
     *
     * @param directory directory to list
     * @param cancellation token polled while listing
     * @return the answer of the wrapped resolver
     */
    @NotNull
    private ListingResult listing(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        final ListingResult result = this.delegate.list(this.granted(directory), cancellation);
        if (!(result instanceof ListingResult.Listed listed)) {
            return result;
        }
        final List<DirectoryEntry> entries = new ArrayList<>(listed.entries().size());
        for (final DirectoryEntry entry : listed.entries()) {
            entries.add(new DirectoryEntry(entry.name(), this.spelled(entry.resource()), entry.directory()));
        }
        return new ListingResult.Listed(entries);
    }

    /**
     * Replaces the spelling of a source root by its real path.
     *
     * @param resource resource in the spelling of a source root
     * @return the resource below the real path, or {@code resource} itself if nothing differs
     */
    @NotNull
    private ResourceId granted(@NotNull final ResourceId resource) {
        final Path path = "file".equals(resource.scheme()) ? resource.toPath() : null;
        if (path == null) {
            return resource;
        }
        final Path granted = this.granted(path);
        return granted == null ? resource : ResourceId.file(granted);
    }

    /**
     * Replaces the spelling of a source root in an absolute path request.
     *
     * @param request request as written
     * @return the request below the real path, or {@code request} itself if nothing differs
     */
    @NotNull
    private String grantedRequest(@NotNull final String request) {
        final Path path;
        try {
            path = Path.of(request);
        } catch (final InvalidPathException _) {
            return request;
        }
        final Path granted = path.isAbsolute() ? this.granted(path) : null;
        return granted == null ? request : granted.toString();
    }

    /**
     * Moves one path from the first containing source root to the real path of that root.
     *
     * @param path path in the spelling of a source root
     * @return the moved path, or {@code null} if it lies outside every root or the root is spelled by its real path
     */
    @Nullable
    private Path granted(@NotNull final Path path) {
        final Path normalized = path.toAbsolutePath().normalize();
        for (final Root root : this.roots) {
            if (normalized.startsWith(root.directory())) {
                return root.directory().equals(root.real())
                        ? null : root.real().resolve(root.directory().relativize(normalized));
            }
        }
        return null;
    }

    /**
     * Replaces the real path of a source root by the spelling of that root.
     *
     * @param resource resource answered by the wrapped resolver
     * @return the resource in the spelling of its root, or {@code resource} itself if nothing differs
     */
    @NotNull
    private ResourceId spelled(@NotNull final ResourceId resource) {
        final Path path = "file".equals(resource.scheme()) ? resource.toPath() : null;
        if (path == null) {
            return resource;
        }
        for (final Root root : this.roots) {
            if (path.startsWith(root.real())) {
                return root.directory().equals(root.real())
                        ? resource : ResourceId.file(root.directory().resolve(root.real().relativize(path)));
            }
        }
        return resource;
    }

    /**
     * Returns the real path that the wrapped resolver grants for a source root.
     *
     * @param directory absolute normalized directory
     * @return the real path, or {@code directory} itself if it cannot be read
     */
    @NotNull
    private static Path realPath(@NotNull final Path directory) {
        try {
            return directory.toRealPath();
        } catch (final IOException _) {
            return directory;
        }
    }

    /**
     * Holds one logical root, its absolute normalized directory and the real path of that directory.
     *
     * @param id root id
     * @param directory absolute directory
     * @param real real path of the directory, equal to {@code directory} without links
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Root(@NotNull String id, @NotNull Path directory, @NotNull Path real) {

        /**
         * Validates root components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Root {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(directory, "directory");
            Objects.requireNonNull(real, "real");
        }
    }
}
