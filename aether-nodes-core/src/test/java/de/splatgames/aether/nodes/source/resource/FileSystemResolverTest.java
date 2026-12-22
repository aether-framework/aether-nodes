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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies file-system sandboxing, symbolic links, bounded I/O and deterministic capabilities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FileSystemResolverTest {

    /**
     * Whether the default file system has Windows drives and separators.
     */
    private static final boolean WINDOWS = "\\".equals(FileSystems.getDefault().getSeparator());

    /**
     * Provides an isolated directory for each file-system scenario.
     */
    @TempDir
    @NotNull
    private Path tempDirectory;

    @Test
    @DisplayName("equivalent normalized relative spellings resolve to one real identity")
    void normalizesRelativeRequests() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.writeString(root.resolve("a.cfg"), "a");
        final Path sub = Files.createDirectory(root.resolve("sub"));
        final Path basePath = Files.writeString(sub.resolve("main.cfg"), "main");
        final ResourceResolver resolver = this.resolver(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000,
                SourceLoader.strict(), Set.of());
        final ResourceId base = ResourceId.file(basePath);

        final ResourceLookup first = resolver.resolve(".././a.cfg", base);
        final ResourceLookup second = resolver.resolve("../sub/../a.cfg", base);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(((ResourceLookup.Found) first).resource().toPath())
                        .isEqualTo(file.toRealPath()));
    }

    @Test
    @DisplayName("invalid request forms return exact validation reasons")
    void invalidRequestsReturnValues() throws IOException {
        final Path root = this.createRoot();
        final ResourceResolver resolver = this.resolver(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000,
                SourceLoader.strict(), Set.of());
        final ResourceId virtual = ResourceId.virtual("main.cfg");
        final ResourceId memory = ResourceId.parse("mem:/main.cfg");

        assertAll(
                () -> assertThat(resolver.resolve("", null))
                        .isEqualTo(new ResourceLookup.Invalid("empty request")),
                () -> assertThat(resolver.resolve("a\0b", null))
                        .isEqualTo(new ResourceLookup.Invalid("request contains a NUL character")),
                () -> assertThat(resolver.resolve("relative.cfg", null))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "relative request without an including resource")),
                () -> assertThat(resolver.resolve("https://example.test/a", null))
                        .isEqualTo(new ResourceLookup.Invalid("unsupported scheme: https")),
                () -> assertThat(resolver.resolve("file://[broken", null))
                        .isEqualTo(new ResourceLookup.Invalid("malformed file URI: file://[broken")),
                () -> assertThat(resolver.resolve("child.cfg", virtual))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "including resource has no directory: virtual:main.cfg")),
                () -> assertThat(resolver.resolve("child.cfg", memory))
                        .isEqualTo(new ResourceLookup.Invalid(
                                "including resource is not a file resource: mem:/main.cfg")));
    }

    @Test
    @DisplayName("when writable, a base-less relative request ignores an existing working-directory file")
    void relativeRequestNeverUsesWorkingDirectory() throws IOException {
        final Path root = this.createRoot();
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final Path workingDirectory = Path.of("").toAbsolutePath();
        final Path existing;
        if (Files.isWritable(workingDirectory)) {
            existing = Files.createTempFile(workingDirectory, "aether-resource-request-", ".cfg");
        } else {
            existing = null;
        }
        final String request = existing == null
                ? "aether-resource-request-that-does-not-need-to-exist.cfg"
                : existing.getFileName().toString();
        try {
            assertThat(resolver.resolve(request, null))
                    .isEqualTo(new ResourceLookup.Invalid(
                            "relative request without an including resource"));
        } finally {
            if (existing != null) {
                Files.deleteIfExists(existing);
            }
        }
    }

    @Test
    @DisplayName("backslashes are rejected on slash-separated platforms")
    void backslashCannotBecomeAPlatformSpecificEscape() throws IOException {
        assumeTrue(!"\\".equals(FileSystems.getDefault().getSeparator()),
                "backslash is a native separator on this host");
        final Path root = this.createRoot();
        final ResourceResolver resolver = ResourceResolvers.directory(root);

        assertThat(resolver.resolve("..\\..\\etc", ResourceId.file(root.resolve("main.cfg"))))
                .isEqualTo(new ResourceLookup.Invalid(
                        "request contains a backslash; use '/' as the separator"));
    }

    @Test
    @DisplayName("drive-letter-shaped requests are paths rather than one-letter schemes")
    void driveLettersAreNotSchemes() throws IOException {
        final Path root = this.createRoot();
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final ResourceLookup slashRequest = resolver.resolve("C:/x", null);
        final ResourceLookup backslashRequest = resolver.resolve("C:\\x", null);

        if ("\\".equals(FileSystems.getDefault().getSeparator())) {
            assertAll(
                    () -> assertThat(slashRequest)
                            .isEqualTo(new ResourceLookup.Denied("outside the allowed roots")),
                    () -> assertThat(backslashRequest)
                            .isEqualTo(new ResourceLookup.Denied("outside the allowed roots")));
        } else {
            assertAll(
                    () -> assertThat(slashRequest)
                            .isEqualTo(new ResourceLookup.Invalid(
                                    "relative request without an including resource")),
                    () -> assertThat(backslashRequest)
                            .isEqualTo(new ResourceLookup.Invalid(
                                    "request contains a backslash; use '/' as the separator")));
        }
    }

    @Test
    @DisplayName("file URI requests resolve while unsupported schemes remain invalid")
    void acceptsFileUris() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.writeString(root.resolve("a b.cfg"), "a");
        final ResourceResolver resolver = ResourceResolvers.directory(root);

        assertAll(
                () -> assertThat(resolver.resolve(file.toUri().toString(), null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.file(file.toRealPath()))),
                () -> assertThat(resolver.resolve("FILE:" + file.toUri().getRawSchemeSpecificPart(), null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.file(file.toRealPath()))));
    }

    @Test
    @DisplayName("existing and missing paths outside roots return the same denial")
    void outsidePathsDoNotExposeExistence() throws IOException {
        final Path root = this.createRoot();
        final Path outside = Files.createDirectory(this.tempDirectory.resolve("outside")).toRealPath();
        final Path existing = Files.writeString(outside.resolve("secret.cfg"), "secret");
        final Path missing = outside.resolve("missing.cfg");
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final ResourceLookup.Denied expected = new ResourceLookup.Denied("outside the allowed roots");

        assertAll(
                () -> assertThat(resolver.resolve(existing.toString(), null)).isEqualTo(expected),
                () -> assertThat(resolver.resolve(missing.toString(), null)).isEqualTo(expected));
    }

    @Test
    @DisplayName("component containment rejects a textual-prefix sibling and parent traversal")
    void containmentUsesPathComponents() throws IOException {
        final Path root = this.createRoot();
        final Path sibling = Files.createDirectory(this.tempDirectory.resolve("root-sibling"));
        final Path siblingFile = Files.writeString(sibling.resolve("secret.cfg"), "secret");
        final Path deep = Files.createDirectories(root.resolve("a/b/c"));
        final Path basePath = Files.writeString(deep.resolve("main.cfg"), "main");
        final ResourceResolver resolver = ResourceResolvers.directory(root);

        assertAll(
                () -> assertThat(resolver.resolve(siblingFile.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("outside the allowed roots")),
                () -> assertThat(resolver.resolve("../../../../../../etc/passwd", ResourceId.file(basePath)))
                        .isEqualTo(new ResourceLookup.Denied("outside the allowed roots")));
    }

    @Test
    @DisplayName("a directory identity used as a base resolves against its parent by contract")
    void directoryBaseUsesItsParent() throws IOException {
        final Path root = this.createRoot();
        final Path directory = Files.createDirectory(root.resolve("dir"));
        final Path sibling = Files.writeString(root.resolve("x.cfg"), "x");
        final ResourceResolver resolver = ResourceResolvers.directory(root);

        assertThat(resolver.resolve("x.cfg", ResourceId.file(directory)))
                .isEqualTo(new ResourceLookup.Found(ResourceId.file(sibling.toRealPath())));
    }

    @Test
    @DisplayName("when supported, symlink policy distinguishes internal, escaping and dangling links")
    void symlinkPoliciesEnforceContainment() throws IOException {
        final Path root = this.createRoot();
        final Path target = Files.writeString(root.resolve("target.cfg"), "inside");
        final Path sub = Files.createDirectory(root.resolve("sub"));
        final Path nested = Files.writeString(sub.resolve("nested.cfg"), "nested");
        final Path outside = Files.createDirectory(this.tempDirectory.resolve("outside")).toRealPath();
        final Path secret = Files.writeString(outside.resolve("secret.cfg"), "secret");
        final Path insideLink = root.resolve("inside-link.cfg");
        final Path escapeLink = root.resolve("escape-link.cfg");
        final Path directoryLink = root.resolve("directory-link");
        final Path dangling = root.resolve("dangling.cfg");
        final Path missingEscapeLink = root.resolve("missing-escape-link.cfg");
        final Path hiddenEscapeLink = root.resolve("hidden-escape-link");
        final Path indirectMissingEscapeLink = root.resolve("indirect-missing-escape-link.cfg");
        final Path outsideDirectoryLink = root.resolve("outside-directory-link");
        final Path absentThroughOutsideDirectoryLink = outsideDirectoryLink.resolve("absent.cfg");
        final boolean created = createSymbolicLinks(
                insideLink, target,
                escapeLink, secret,
                directoryLink, sub,
                dangling, root.resolve("missing.cfg"),
                missingEscapeLink, outside.resolve("absent.cfg"),
                hiddenEscapeLink, outside,
                indirectMissingEscapeLink, hiddenEscapeLink.resolve("absent.cfg"),
                outsideDirectoryLink, outside);
        assumeTrue(created, "symbolic links are unavailable on this host or file system");
        final ResourceResolver following = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000, SourceLoader.strict(), Set.of());
        final ResourceResolver refusing = this.resolver(
                root, SymlinkPolicy.NEVER_FOLLOW, false, 10_000, SourceLoader.strict(), Set.of());

        assertAll(
                () -> assertThat(following.resolve(insideLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.file(target.toRealPath()))),
                () -> assertThat(refusing.resolve(insideLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.resolve(escapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots")),
                () -> assertThat(refusing.resolve(escapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.resolve(directoryLink.resolve("nested.cfg").toString(), null))
                        .isEqualTo(new ResourceLookup.Found(ResourceId.file(nested.toRealPath()))),
                () -> assertThat(refusing.resolve(directoryLink.resolve("nested.cfg").toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.resolve(dangling.toString(), null))
                        .isEqualTo(new ResourceLookup.NotFound(List.of(ResourceId.file(dangling).canonical()))),
                () -> assertThat(refusing.resolve(dangling.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.resolve(missingEscapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots")),
                () -> assertThat(refusing.resolve(missingEscapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.resolve(indirectMissingEscapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots")),
                () -> assertThat(refusing.resolve(indirectMissingEscapeLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(following.load(ResourceId.file(missingEscapeLink), Cancellation.NONE))
                        .isEqualTo(new LoadResult.Failed(new LoadProblem(
                                displayPath(missingEscapeLink), LoadProblem.Kind.IO, -1,
                                "symbolic link leaves the allowed roots"), null)),
                () -> assertThat(following.resolve(outsideDirectoryLink.resolve("secret.cfg").toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots")),
                () -> assertThat(following.resolve(absentThroughOutsideDirectoryLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic link leaves the allowed roots")),
                () -> assertThat(refusing.resolve(outsideDirectoryLink.resolve("secret.cfg").toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")),
                () -> assertThat(refusing.resolve(absentThroughOutsideDirectoryLink.toString(), null))
                        .isEqualTo(new ResourceLookup.Denied("symbolic links are not followed")));
    }

    @Test
    @DisplayName("load decodes an accepted file and uses the platform path as display name")
    void loadsAcceptedFile() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.writeString(root.resolve("a.cfg"), "alpha");
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final LoadResult.Loaded loaded = (LoadResult.Loaded) resolver.load(
                ResourceId.file(file), Cancellation.NONE);

        assertAll(
                () -> assertThat(loaded.text().name()).isEqualTo(displayPath(file)),
                () -> assertThat(loaded.text().asString()).isEqualTo("alpha"));
    }

    @Test
    @DisplayName("load revalidates hand-built identities and reports directories as I/O failures")
    void loadRevalidatesIdentity() throws IOException {
        final Path root = this.createRoot();
        final Path outside = Files.writeString(this.tempDirectory.resolve("outside.cfg"), "secret");
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final LoadResult.Failed denied = (LoadResult.Failed) resolver.load(
                ResourceId.file(outside), Cancellation.NONE);
        final LoadResult.Failed directory = (LoadResult.Failed) resolver.load(
                ResourceId.file(root), Cancellation.NONE);

        assertAll(
                () -> assertThat(denied.problem()).isEqualTo(new LoadProblem(
                        displayPath(outside), LoadProblem.Kind.IO, -1, "outside the allowed roots")),
                () -> assertThat(directory.problem().kind()).isEqualTo(LoadProblem.Kind.IO),
                () -> assertThat(directory.problem().byteOffset()).isEqualTo(-1),
                () -> assertThat(directory.problem().detail())
                        .contains(WINDOWS ? "access denied" : "IOException"));
    }

    @Test
    @Tag("posix")
    @DisplayName("when POSIX traversal restrictions are enforced, load preserves validation access denial")
    void loadReportsValidationAccessDenial() throws IOException {
        final Path root = this.createRoot();
        final Path inaccessible = Files.createDirectory(root.resolve("inaccessible"));
        final Path file = Files.writeString(inaccessible.resolve("secret.cfg"), "secret");
        final PosixFileAttributeView attributes = Files.getFileAttributeView(
                inaccessible, PosixFileAttributeView.class);
        assumeTrue(attributes != null, "POSIX file permissions are unavailable on this file system");
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(inaccessible);
        final ResourceResolver resolver = ResourceResolvers.directory(root);

        try {
            Files.setPosixFilePermissions(inaccessible, EnumSet.of(PosixFilePermission.OWNER_WRITE));
            assumeTrue(this.traversalIsDenied(file),
                    "POSIX permission removal does not restrict traversal for this process");
            final LoadResult.Failed failed = (LoadResult.Failed) resolver.load(
                    ResourceId.file(file), Cancellation.NONE);

            assertThat(failed.problem()).isEqualTo(new LoadProblem(
                    file.toString(), LoadProblem.Kind.IO, -1, "access denied"));
        } finally {
            Files.setPosixFilePermissions(inaccessible, original);
        }
    }

    @Test
    @DisplayName("load preserves source-loader size failures without pre-reading the file")
    void loadUsesBoundedSourceLoader() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.write(root.resolve("large.bin"), new byte[]{1, 2, 3, 4, 5});
        final ResourceResolver resolver = this.resolver(root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000,
                SourceLoader.strict().withMaxBytes(4), Set.of());
        final LoadResult.Failed failed = (LoadResult.Failed) resolver.load(
                ResourceId.file(file), Cancellation.NONE);

        assertAll(
                () -> assertThat(failed.problem().kind()).isEqualTo(LoadProblem.Kind.TOO_LARGE),
                () -> assertThat(failed.problem().byteOffset()).isEqualTo(4),
                () -> assertThat(failed.problem().detail()).isEqualTo("more than 4 bytes"));
    }

    @Test
    @DisplayName("load propagates cancellation after the first mebibyte without a partial result")
    void loadChecksCancellationWhileReading() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.write(root.resolve("large.bin"), new byte[3 * 1_048_576]);
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final CancelAfterPolls cancellation = new CancelAfterPolls(3);

        assertThatThrownBy(() -> resolver.load(ResourceId.file(file), cancellation))
                .isSameAs(CancelledException.shared());
        assertThat(cancellation.polls()).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("a no-cancellation load returns the same text while a supplied token is polled")
    void loadAvoidsPollingNoCancellationToken() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.writeString(root.resolve("a.cfg"), "alpha");
        final ResourceResolver resolver = ResourceResolvers.directory(root);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation neverCancelled = () -> {
            polls.incrementAndGet();
            return false;
        };
        final LoadResult.Loaded withoutCancellation = (LoadResult.Loaded) resolver.load(
                ResourceId.file(file), Cancellation.NONE);
        final LoadResult.Loaded withCancellation = (LoadResult.Loaded) resolver.load(
                ResourceId.file(file), neverCancelled);

        assertAll(
                () -> assertThat(withoutCancellation.text().asString()).isEqualTo("alpha"),
                () -> assertThat(withCancellation.text().asString()).isEqualTo("alpha"),
                () -> assertThat(polls.get()).isGreaterThan(0));
    }

    @Test
    @DisplayName("listing is sorted by UTF-16 name order independently of the default locale")
    void listingIsDeterministicallySorted() throws IOException {
        final Path root = this.createRoot();
        Files.writeString(root.resolve("a.txt"), "a");
        Files.writeString(root.resolve("B.txt"), "b");
        Files.writeString(root.resolve("ı.txt"), "i");
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, true, 10_000, SourceLoader.strict(), Set.of());
        final Locale previous = Locale.getDefault();
        final ListingResult result;
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            result = resolver.list(ResourceId.file(root), Cancellation.NONE);
        } finally {
            Locale.setDefault(previous);
        }

        assertThat(((ListingResult.Listed) result).entries())
                .extracting(DirectoryEntry::name)
                .containsExactly("B.txt", "a.txt", "ı.txt");
    }

    @Test
    @DisplayName("listing accepts exactly the entry cap and fails on one more scanned entry")
    void listingBoundCountsScannedEntries() throws IOException {
        final Path exact = Files.createDirectory(this.tempDirectory.resolve("exact")).toRealPath();
        final Path over = Files.createDirectory(this.tempDirectory.resolve("over")).toRealPath();
        Files.writeString(exact.resolve("a"), "a");
        Files.writeString(exact.resolve("b"), "b");
        Files.writeString(over.resolve("a"), "a");
        Files.writeString(over.resolve("b"), "b");
        Files.writeString(over.resolve("c"), "c");
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(exact)
                .allowRoot(over)
                .allowListing(true)
                .maxListingEntries(2)
                .build();
        final ResourceResolver resolver = ResourceResolvers.fileSystem(policy);

        assertAll(
                () -> assertThat(resolver.list(ResourceId.file(exact), Cancellation.NONE))
                        .isInstanceOf(ListingResult.Listed.class),
                () -> assertThat(resolver.list(ResourceId.file(over), Cancellation.NONE))
                        .isEqualTo(new ListingResult.Failed("more than 2 entries")));
    }

    @Test
    @DisplayName("when supported, listing counts links refused by policy toward its scan bound")
    void listingBoundCountsFilteredEntries() throws IOException {
        final Path root = this.createRoot();
        final Path outside = Files.createDirectory(this.tempDirectory.resolve("outside")).toRealPath();
        final Path first = root.resolve("first-link");
        final Path second = root.resolve("second-link");
        final Path third = root.resolve("third-link");
        final boolean created = createSymbolicLinks(
                first, outside.resolve("first.cfg"),
                second, outside.resolve("second.cfg"),
                third, outside.resolve("third.cfg"));
        assumeTrue(created, "symbolic links are unavailable on this host or file system");
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.NEVER_FOLLOW, true, 2, SourceLoader.strict(), Set.of());

        assertThat(resolver.list(ResourceId.file(root), Cancellation.NONE))
                .isEqualTo(new ListingResult.Failed("more than 2 entries"));
    }

    @Test
    @DisplayName("listing polls cancellation at the 1,024-entry boundary")
    void listingChecksCancellationWhileScanning() throws IOException {
        final Path root = this.createRoot();
        for (int index = 0; index < 1_024; index++) {
            Files.createFile(root.resolve("entry-" + index));
        }
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, true, 2_000, SourceLoader.strict(), Set.of());
        final CancelAfterPolls cancellation = new CancelAfterPolls(2);

        assertThatThrownBy(() -> resolver.list(ResourceId.file(root), cancellation))
                .isSameAs(CancelledException.shared());
        assertThat(cancellation.polls()).isEqualTo(2);
    }

    @Test
    @DisplayName("listing-disabled and non-directory requests return distinct stable results")
    void listingRefusalAndFailureAreDistinct() throws IOException {
        final Path root = this.createRoot();
        final Path file = Files.writeString(root.resolve("a.cfg"), "a");
        final ResourceResolver disabled = ResourceResolvers.directory(root);
        final ResourceResolver enabled = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, true, 10_000, SourceLoader.strict(), Set.of());

        assertAll(
                () -> assertThat(disabled.list(ResourceId.file(file), Cancellation.NONE))
                        .isEqualTo(new ListingResult.Denied("directory listing is not permitted")),
                () -> assertThat(enabled.list(ResourceId.file(file), Cancellation.NONE))
                        .isEqualTo(new ListingResult.Failed("not a directory")),
                () -> assertThat(enabled.list(ResourceId.parse("mem:/"), Cancellation.NONE))
                        .isEqualTo(new ListingResult.Failed("not a file resource: mem:/")));
    }

    @Test
    @DisplayName("when supported, listings retain internal link names and omit refused links")
    void listingFiltersLinksByPolicy() throws IOException {
        final Path root = this.createRoot();
        final Path target = Files.writeString(root.resolve("target.cfg"), "inside");
        final Path outside = Files.writeString(this.tempDirectory.resolve("outside.cfg"), "outside");
        final Path insideLink = root.resolve("inside-link.cfg");
        final Path outsideLink = root.resolve("outside-link.cfg");
        final Path dangling = root.resolve("dangling.cfg");
        final boolean created = createSymbolicLinks(
                insideLink, target,
                outsideLink, outside,
                dangling, root.resolve("missing.cfg"));
        assumeTrue(created, "symbolic links are unavailable on this host or file system");
        final ResourceResolver following = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, true, 10_000, SourceLoader.strict(), Set.of());
        final ResourceResolver refusing = this.resolver(
                root, SymlinkPolicy.NEVER_FOLLOW, true, 10_000, SourceLoader.strict(), Set.of());

        final List<DirectoryEntry> followed = ((ListingResult.Listed) following.list(
                ResourceId.file(root), Cancellation.NONE)).entries();
        final List<DirectoryEntry> never = ((ListingResult.Listed) refusing.list(
                ResourceId.file(root), Cancellation.NONE)).entries();

        assertAll(
                () -> assertThat(followed).contains(new DirectoryEntry(
                        "inside-link.cfg", ResourceId.file(target.toRealPath()), false)),
                () -> assertThat(followed).extracting(DirectoryEntry::name)
                        .doesNotContain("outside-link.cfg", "dangling.cfg"),
                () -> assertThat(never).extracting(DirectoryEntry::name)
                        .doesNotContain("inside-link.cfg", "outside-link.cfg", "dangling.cfg"));
    }

    @Test
    @DisplayName("environment access distinguishes denied, absent and present variables")
    void environmentUsesExactAllowList() throws IOException {
        final Path root = this.createRoot();
        final String absentName = "AETHER_NODES_TEST_MISSING_8FC07966";
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000, SourceLoader.strict(),
                Set.of("PATH", absentName));
        final String path = System.getenv("PATH");
        assumeTrue(path != null, "PATH is unavailable in this process environment");

        assertAll(
                () -> assertThat(resolver.environment("HOME_NOT_ALLOWED"))
                        .isEqualTo(new EnvironmentValue.Denied(
                                "environment variable is not in the allow-list: HOME_NOT_ALLOWED")),
                () -> assertThat(resolver.environment(absentName))
                        .isEqualTo(new EnvironmentValue.Absent()),
                () -> assertThat(resolver.environment("PATH"))
                        .isEqualTo(new EnvironmentValue.Present(path)));
    }

    @Test
    @DisplayName("when available, an allowed empty environment variable remains present")
    void emptyEnvironmentValueRemainsPresent() throws IOException {
        final String emptyName = System.getenv().entrySet().stream()
                .filter(entry -> entry.getValue().isEmpty())
                .map(entry -> entry.getKey())
                .sorted()
                .findFirst()
                .orElse(null);
        assumeTrue(emptyName != null, "the process has no empty-valued environment variable");
        final Path root = this.createRoot();
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, 10_000, SourceLoader.strict(),
                Set.of(emptyName));

        assertThat(resolver.environment(emptyName)).isEqualTo(new EnvironmentValue.Present(""));
    }

    @Test
    @DisplayName("all file-system operations reject null non-null parameters")
    void rejectsNullArguments() throws IOException {
        final Path root = this.createRoot();
        final ResourceResolver resolver = this.resolver(
                root, SymlinkPolicy.FOLLOW_WITHIN_ROOTS, true, 10_000, SourceLoader.strict(), Set.of("PATH"));
        final ResourceId id = ResourceId.file(root);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.resolve(null, null))
                        .withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(null, Cancellation.NONE))
                        .withMessage("resource"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.load(id, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.list(null, Cancellation.NONE))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.list(id, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> resolver.environment(null))
                        .withMessage("name"));
    }

    /**
     * Reports whether a removed traversal permission blocks real-path resolution for this process.
     *
     * @param path the file below the restricted directory
     * @return {@code true} when resolving the file reports an access denial
     */
    private boolean traversalIsDenied(@NotNull final Path path) {
        try {
            path.toRealPath();
            return false;
        } catch (final AccessDeniedException ignored) {
            return true;
        } catch (final IOException ignored) {
            return false;
        }
    }

    /**
     * Creates and resolves the standard allowed root for one test instance.
     *
     * @return the root's real path
     * @throws IOException if directory creation or resolution fails
     */
    @NotNull
    private Path createRoot() throws IOException {
        return Files.createDirectory(this.tempDirectory.resolve("root")).toRealPath();
    }

    /**
     * Creates a file-system resolver from all policy settings exercised by tests.
     *
     * @param root the one allowed real root
     * @param symlinks the symbolic-link rule
     * @param listing whether listing is allowed
     * @param maxEntries the inclusive listing bound
     * @param loader the byte loader
     * @param environment the allowed environment names
     * @return a new file-system resolver
     */
    @NotNull
    private ResourceResolver resolver(@NotNull final Path root, @NotNull final SymlinkPolicy symlinks,
                                      final boolean listing, final int maxEntries,
                                      @NotNull final SourceLoader loader,
                                      @NotNull final Set<String> environment) {
        return ResourceResolvers.fileSystem(ResourcePolicy.builder()
                .allowRoot(root)
                .symlinks(symlinks)
                .allowListing(listing)
                .maxListingEntries(maxEntries)
                .allowEnvironment(environment)
                .loader(loader)
                .build());
    }

    /**
     * Attempts to create alternating link and target pairs without failing unsupported hosts.
     *
     * @param paths alternating link and target paths
     * @return {@code true} when all links were created
     */
    private static boolean createSymbolicLinks(@NotNull final Path... paths) {
        try {
            for (int index = 0; index < paths.length; index += 2) {
                Files.createSymbolicLink(paths[index], paths[index + 1]);
            }
            return true;
        } catch (final IOException | UnsupportedOperationException | SecurityException ignored) {
            return false;
        }
    }

    /**
     * Requests cancellation on and after a configured poll count.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CancelAfterPolls implements Cancellation {

        /**
         * Poll count at which cancellation becomes visible.
         */
        private final int cancelAt;

        /**
         * Thread-safe number of observed polls.
         */
        @NotNull
        private final AtomicInteger polls = new AtomicInteger();

        /**
         * Creates a token that becomes cancelled at one poll count.
         *
         * @param cancelAt the first poll that returns {@code true}
         */
        private CancelAfterPolls(final int cancelAt) {
            this.cancelAt = cancelAt;
        }

        /**
         * Increments the poll counter and compares it with the configured threshold.
         *
         * @return {@code true} at and after the configured poll count
         */
        @Override
        public boolean isCancelled() {
            return this.polls.incrementAndGet() >= this.cancelAt;
        }

        /**
         * Returns the number of cancellation polls observed.
         *
         * @return the current poll count
         */
        private int polls() {
            return this.polls.get();
        }
    }

    /**
     * Returns the platform spelling in which a load names a file.
     *
     * <p>File identities lower-case the drive letter, so the name can differ from the requested path on Windows.
     *
     * @param path the requested path
     * @return the path of its file identity
     */
    @NotNull
    private static String displayPath(@NotNull final Path path) {
        return String.valueOf(ResourceId.file(path).toPath());
    }
}
