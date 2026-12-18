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
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Enforces one immutable resource policy over the default file-system provider.
 *
 * <p>Every operation performs lexical containment before host probing and revalidates symbolic links. The
 * implementation never uses the working directory to resolve a language-level relative request. Directory scans are
 * non-recursive,
 * bounded and deterministically sorted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#fileSystem(ResourcePolicy)
 */
final class FileSystemResolver implements ResourceResolver {

    /**
     * Number of delivered bytes between cancellation checks while loading.
     */
    private static final long LOAD_CANCELLATION_INTERVAL = 1_048_576L;

    /**
     * Number of scanned directory entries between cancellation checks.
     */
    private static final int LIST_CANCELLATION_INTERVAL = 1_024;

    /**
     * Immutable sandbox, listing, environment and decoding settings.
     */
    @NotNull
    private final ResourcePolicy policy;

    /**
     * Stores the immutable policy used by every operation.
     *
     * @param policy the sandbox and source-loading policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    FileSystemResolver(@NotNull final ResourcePolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Resolves a file request without exposing existence outside allowed roots.
     *
     * @param request the absolute path, {@code file:} URI or path relative to an including file
     * @param base the including file identity, or {@code null} for an absolute request
     * @return the canonical real identity, missing candidate, refusal or validation failure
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
        if (!"\\".equals(FileSystems.getDefault().getSeparator()) && request.indexOf('\\') >= 0) {
            return new ResourceLookup.Invalid("request contains a backslash; use '/' as the separator");
        }

        final Path candidate;
        final int delimiter = schemeDelimiter(request);
        if (delimiter >= 0) {
            final String scheme = request.substring(0, delimiter);
            if (!"file".equalsIgnoreCase(scheme)) {
                return new ResourceLookup.Invalid("unsupported scheme: " + scheme);
            }
            try {
                final Path uriPath = ResourceId.of(URI.create(request)).toPath();
                if (uriPath == null) {
                    return new ResourceLookup.Invalid("malformed file URI: " + request);
                }
                candidate = uriPath;
            } catch (final IllegalArgumentException ignored) {
                return new ResourceLookup.Invalid("malformed file URI: " + request);
            }
        } else {
            try {
                if (base == null) {
                    final Path requested = Path.of(request);
                    if (!requested.isAbsolute()) {
                        return new ResourceLookup.Invalid("relative request without an including resource");
                    }
                    candidate = requested;
                } else {
                    final ResourceId parent = base.parent();
                    if (parent == null) {
                        return new ResourceLookup.Invalid(
                                "including resource has no directory: " + base.canonical());
                    }
                    if (!"file".equals(base.scheme())) {
                        return new ResourceLookup.Invalid(
                                "including resource is not a file resource: " + base.canonical());
                    }
                    final Path parentPath = parent.toPath();
                    if (parentPath == null) {
                        return new ResourceLookup.Invalid(
                                "including resource has no directory: " + base.canonical());
                    }
                    candidate = parentPath.resolve(request);
                }
            } catch (final InvalidPathException ignored) {
                return new ResourceLookup.Invalid("invalid path: " + request);
            }
        }

        final AccessCheck check;
        try {
            check = this.validate(candidate);
        } catch (final InvalidPathException ignored) {
            return new ResourceLookup.Invalid("invalid path: " + request);
        }
        if (check.deniedReason() != null) {
            return new ResourceLookup.Denied(check.deniedReason());
        }
        if (check.missing() || check.failure() != null) {
            return new ResourceLookup.NotFound(List.of(ResourceId.file(check.normalized()).canonical()));
        }
        return new ResourceLookup.Found(ResourceId.file(Objects.requireNonNull(check.target(), "target")));
    }

    /**
     * Revalidates, opens and decodes one file resource under the configured policy.
     *
     * @param resource the caller-supplied identity to validate
     * @param cancellation the token checked before I/O and every mebibyte delivered
     * @return decoded text or an I/O, size or decoding failure
     * @throws NullPointerException if {@code resource} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    // The canonical no-cancellation token deliberately selects a wrapper-free hot path.
    @SuppressWarnings("ReferenceEquality")
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final Path path = resource.toPath();
        if (!"file".equals(resource.scheme()) || path == null) {
            return loadFailure(resource.canonical(), "not a file resource: " + resource.canonical());
        }
        final String name = path.toString();
        final AccessCheck check = this.validate(path);
        if (check.deniedReason() != null) {
            return loadFailure(name, check.deniedReason());
        }
        if (check.missing()) {
            return loadFailure(name, "no such file");
        }
        if (check.failure() != null) {
            return ioFailure(name, Objects.requireNonNull(check.failure(), "validation failure"));
        }
        final Path target = Objects.requireNonNull(check.target(), "target");
        try (InputStream input = this.open(target)) {
            final InputStream readable = cancellation == Cancellation.NONE
                    ? input
                    : new CancellingInputStream(input, cancellation);
            return this.policy.loader().read(name, readable);
        } catch (final IOException exception) {
            return ioFailure(name, exception);
        }
    }

    /**
     * Lists accepted immediate entries after policy and path revalidation.
     *
     * @param directory the caller-supplied directory identity
     * @param cancellation the token checked before I/O and every 1,024 scanned entries
     * @return a sorted listing, policy refusal or failure
     * @throws NullPointerException if {@code directory} or {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (!this.policy.allowsListing()) {
            return new ListingResult.Denied("directory listing is not permitted");
        }
        final Path path = directory.toPath();
        if (!"file".equals(directory.scheme()) || path == null) {
            return new ListingResult.Failed("not a file resource: " + directory.canonical());
        }
        final AccessCheck check = this.validate(path);
        if (check.deniedReason() != null) {
            return new ListingResult.Denied(check.deniedReason());
        }
        if (check.missing()) {
            return new ListingResult.Failed("not a directory");
        }
        if (check.failure() != null) {
            return new ListingResult.Failed(ioDetail(
                    Objects.requireNonNull(check.failure(), "validation failure")));
        }

        final Path target = Objects.requireNonNull(check.target(), "target");
        final List<DirectoryEntry> entries = new ArrayList<>();
        int scanned = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
            for (final Path entry : stream) {
                scanned++;
                if (scanned > this.policy.maxListingEntries()) {
                    return new ListingResult.Failed(
                            "more than " + this.policy.maxListingEntries() + " entries");
                }
                if (scanned % LIST_CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
                final AccessCheck entryCheck = this.validate(entry);
                if (entryCheck.deniedReason() != null || entryCheck.missing() || entryCheck.failure() != null) {
                    continue;
                }
                final Path entryTarget = Objects.requireNonNull(entryCheck.target(), "entry target");
                final boolean isDirectory = this.policy.symlinks() == SymlinkPolicy.FOLLOW_WITHIN_ROOTS
                        ? Files.isDirectory(entry)
                        : Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS);
                entries.add(new DirectoryEntry(entry.getFileName().toString(),
                        ResourceId.file(entryTarget), isDirectory));
            }
        } catch (final NotDirectoryException ignored) {
            return new ListingResult.Failed("not a directory");
        } catch (final DirectoryIteratorException exception) {
            return new ListingResult.Failed(ioDetail(exception.getCause()));
        } catch (final IOException exception) {
            return new ListingResult.Failed(ioDetail(exception));
        }
        entries.sort(Comparator.comparing(DirectoryEntry::name));
        return new ListingResult.Listed(entries);
    }

    /**
     * Reads one environment variable only when its exact name is granted.
     *
     * @param name the exact case-sensitive environment variable name
     * @return the present value, absence or stable refusal
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (!this.policy.allowsEnvironment(name)) {
            return new EnvironmentValue.Denied(
                    "environment variable is not in the allow-list: " + name);
        }
        final String value = System.getenv(name);
        return value == null ? new EnvironmentValue.Absent() : new EnvironmentValue.Present(value);
    }

    /**
     * Applies lexical containment, existence and symbolic-link policy to one default-provider path.
     *
     * <p>Symbolic-link policy is checked before absence is reported. This keeps a missing descendant of an escaping
     * link from revealing whether a target outside the allowed roots exists. Under the following policy, a dangling
     * link's lexical target is checked too before reporting its missing target.
     *
     * @param path the path to normalize and validate
     * @return the normalized spelling plus exactly one of an accepted target, denial, absence or I/O failure marker
     */
    @NotNull
    private AccessCheck validate(@NotNull final Path path) {
        final Path normalized = path.toAbsolutePath().normalize();
        final Path root = this.longestRoot(normalized);
        if (root == null) {
            return new AccessCheck(normalized, null, "outside the allowed roots", false, null);
        }
        if (this.policy.symlinks() == SymlinkPolicy.NEVER_FOLLOW) {
            Path prefix = root;
            final Path relative = root.relativize(normalized);
            for (int index = 0; index < relative.getNameCount(); index++) {
                prefix = prefix.resolve(relative.getName(index));
                if (Files.isSymbolicLink(prefix)) {
                    return new AccessCheck(normalized, null, "symbolic links are not followed", false, null);
                }
            }
            final Path target;
            try {
                target = normalized.toRealPath(LinkOption.NOFOLLOW_LINKS);
            } catch (final NoSuchFileException ignored) {
                return new AccessCheck(normalized, null, null, true, null);
            } catch (final IOException exception) {
                return new AccessCheck(normalized, null, null, false, exception);
            }
            return new AccessCheck(normalized, target, null, false, null);
        }

        Path ancestor = normalized;
        Path real = normalized;
        boolean realPathFound = false;
        while (!realPathFound) {
            try {
                real = ancestor.toRealPath();
                realPathFound = true;
            } catch (final NoSuchFileException ignored) {
                if (ancestor.equals(root)) {
                    return new AccessCheck(normalized, null, null, true, null);
                }
                final Path parent = ancestor.getParent();
                if (parent == null) {
                    return new AccessCheck(normalized, null, null, true, null);
                }
                ancestor = parent;
            } catch (final IOException exception) {
                return new AccessCheck(normalized, null, null, false, exception);
            }
        }
        if (!this.withinAnyRoot(real)) {
            return new AccessCheck(normalized, null, "symbolic link leaves the allowed roots", false, null);
        }
        if (!ancestor.equals(normalized)) {
            final Path remainder = ancestor.relativize(normalized);
            final Path firstMissing = ancestor.resolve(remainder.getName(0));
            if (!Files.isSymbolicLink(firstMissing)) {
                return new AccessCheck(normalized, null, null, true, null);
            }
            try {
                final Path linkTarget = Files.readSymbolicLink(firstMissing);
                final Path parent = Objects.requireNonNull(firstMissing.getParent(), "first missing parent");
                Path linkedCandidate = (linkTarget.isAbsolute() ? linkTarget : parent.resolve(linkTarget))
                        .toAbsolutePath().normalize();
                for (int index = 1; index < remainder.getNameCount(); index++) {
                    linkedCandidate = linkedCandidate.resolve(remainder.getName(index));
                }
                linkedCandidate = linkedCandidate.normalize();
                if (this.longestRoot(linkedCandidate) == null) {
                    return new AccessCheck(normalized, null, "symbolic link leaves the allowed roots", false, null);
                }
                final AccessCheck linkedCheck = this.validate(linkedCandidate);
                return new AccessCheck(normalized, linkedCheck.target(), linkedCheck.deniedReason(),
                        linkedCheck.missing(), linkedCheck.failure());
            } catch (final IOException exception) {
                return new AccessCheck(normalized, null, null, false, exception);
            }
        }
        return new AccessCheck(normalized, real, null, false, null);
    }

    /**
     * Chooses the most specific allowed root containing a normalized path.
     *
     * @param normalized the normalized absolute path
     * @return the longest component-wise matching root, or {@code null}
     */
    @Nullable
    private Path longestRoot(@NotNull final Path normalized) {
        Path longest = null;
        for (final Path root : this.policy.roots()) {
            if (normalized.startsWith(root)
                    && (longest == null || root.getNameCount() > longest.getNameCount())) {
                longest = root;
            }
        }
        return longest;
    }

    /**
     * Reports whether a real path remains under any allowed root.
     *
     * @param real the resolved real path
     * @return {@code true} when component-wise containment succeeds
     */
    private boolean withinAnyRoot(@NotNull final Path real) {
        for (final Path root : this.policy.roots()) {
            if (real.startsWith(root)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Opens an accepted target with the option appropriate to symbolic-link policy.
     *
     * @param target the accepted real or normalized path
     * @return the open input stream owned by the caller
     * @throws IOException if opening fails
     */
    @NotNull
    private InputStream open(@NotNull final Path target) throws IOException {
        if (this.policy.symlinks() == SymlinkPolicy.NEVER_FOLLOW) {
            return Files.newInputStream(target, LinkOption.NOFOLLOW_LINKS);
        }
        return Files.newInputStream(target);
    }

    /**
     * Creates an I/O-shaped policy or existence failure without replacement text.
     *
     * @param name the source display name
     * @param detail the stable failure detail
     * @return a failed loading result
     */
    @NotNull
    private static LoadResult.Failed loadFailure(@NotNull final String name, @NotNull final String detail) {
        return new LoadResult.Failed(new LoadProblem(name, LoadProblem.Kind.IO, -1, detail), null);
    }

    /**
     * Converts an opening, reading or closing exception into source-loader-compatible detail.
     *
     * @param name the source display name
     * @param exception the I/O failure
     * @return a failed loading result
     */
    @NotNull
    private static LoadResult.Failed ioFailure(@NotNull final String name,
                                               @NotNull final IOException exception) {
        return loadFailure(name, ioDetail(exception));
    }

    /**
     * Formats I/O details with the same stable special cases as source loading.
     *
     * @param exception the I/O failure
     * @return the stable detail or class-and-platform-message form
     */
    @NotNull
    private static String ioDetail(@NotNull final IOException exception) {
        if (exception instanceof NoSuchFileException) {
            return "no such file";
        }
        if (exception instanceof AccessDeniedException) {
            return "access denied";
        }
        final String message = exception.getMessage();
        return message == null
                ? exception.getClass().getSimpleName()
                : exception.getClass().getSimpleName() + ": " + message;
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
     * Carries one path validation outcome without exposing filesystem details outside the implementation.
     *
     * @param normalized the normalized lexical spelling
     * @param target the accepted path to open, or {@code null}
     * @param deniedReason the stable refusal reason, or {@code null}
     * @param missing whether the accepted lexical candidate did not exist
     * @param failure the I/O failure encountered while validating an allowed candidate, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record AccessCheck(@NotNull Path normalized, @Nullable Path target,
                               @Nullable String deniedReason, boolean missing, @Nullable IOException failure) {

        /**
         * Stores a validation outcome assembled by the enclosing resolver.
         *
         * @throws NullPointerException if {@code normalized} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private AccessCheck {
            Objects.requireNonNull(normalized, "normalized");
        }
    }

    /**
     * Polls cancellation before reading and after each mebibyte delivered to the bounded loader.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancellingInputStream extends FilterInputStream {

        /**
         * Cooperative token polled by read operations.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Total positive bytes returned by read calls.
         */
        private long delivered;

        /**
         * Next cumulative byte count that triggers a cancellation check.
         */
        private long nextCheck = LOAD_CANCELLATION_INTERVAL;

        /**
         * Whether the token has been checked before the first delegated read.
         */
        private boolean started;

        /**
         * Wraps one resolver-owned open stream.
         *
         * @param input the stream to delegate without changing close ownership
         * @param cancellation the cooperative token to poll
         */
        private CancellingInputStream(@NotNull final InputStream input,
                                      @NotNull final Cancellation cancellation) {
            super(input);
            this.cancellation = cancellation;
        }

        /**
         * Delegates one scalar read with bounded cancellation polling.
         *
         * @return the unsigned byte value or {@code -1} at end of input
         * @throws IOException if the delegated stream fails
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @Override
        public int read() throws IOException {
            this.beforeRead();
            final int result = super.read();
            if (result >= 0) {
                this.afterRead(1);
            }
            return result;
        }

        /**
         * Delegates one bulk read, including zero-length reads, with bounded cancellation polling.
         *
         * @param buffer the destination byte array
         * @param offset the first destination index
         * @param length the requested byte count, possibly zero
         * @return the positive byte count, zero for a zero-length request or {@code -1} at end of input
         * @throws NullPointerException if {@code buffer} is {@code null}
         * @throws IndexOutOfBoundsException if the destination range is invalid
         * @throws IOException if the delegated stream fails
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @Override
        public int read(@NotNull final byte[] buffer, final int offset, final int length) throws IOException {
            this.beforeRead();
            final int count = super.read(buffer, offset, length);
            if (count > 0) {
                this.afterRead(count);
            }
            return count;
        }

        /**
         * Checks cancellation exactly once before any delegated read, including a zero-length read.
         */
        private void beforeRead() {
            if (!this.started) {
                this.started = true;
                this.cancellation.checkCancelled();
            }
        }

        /**
         * Advances the delivered-byte counter and polls after crossing the next interval.
         *
         * @param count the positive number of newly delivered bytes
         */
        private void afterRead(final int count) {
            this.delivered += count;
            if (this.delivered >= this.nextCheck) {
                this.cancellation.checkCancelled();
                do {
                    this.nextCheck += LOAD_CANCELLATION_INTERVAL;
                } while (this.delivered >= this.nextCheck);
            }
        }
    }
}
