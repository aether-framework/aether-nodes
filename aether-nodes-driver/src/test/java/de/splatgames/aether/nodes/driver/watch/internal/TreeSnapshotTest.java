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

package de.splatgames.aether.nodes.driver.watch.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic registration, bounded walking, hashing, and stat shortcuts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeSnapshotTest {

    /**
     * Fixed scan time used to control the two-second racy window.
     */
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Test
    @DisplayName("a baseline reports no changes")
    void baselineReportsNoChanges(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW));

        final TreeSnapshot.Scan scan = scan(scope(directory), null, path -> { }, NOW.plusSeconds(1));

        assertAll(
                () -> assertThat(scan.changed()).isEmpty(),
                () -> assertThat(scan.snapshot().size()).isEqualTo(2),
                () -> assertThat(scan.snapshot().directories()).containsExactly(directory),
                () -> assertThat(scan.snapshot().truncated()).isFalse());
    }

    @Test
    @DisplayName("registers each directory before its sorted depth-first listing")
    void registersDirectoriesBeforeListing(@TempDir @NotNull final Path directory) throws Exception {
        final Path first = Files.createDirectories(directory.resolve("a/b"));
        Files.createDirectory(directory.resolve("z"));
        Files.writeString(first.resolve("a.calc"), "a", UTF_8);
        final List<Path> registrations = new ArrayList<>();

        scan(scope(directory), null, registrations::add, NOW);

        assertThat(registrations).containsExactly(
                directory,
                directory.resolve("a"),
                directory.resolve("a/b"),
                directory.resolve("z"));
    }

    @Test
    @DisplayName("tracks only an explicit file and registers its parent once")
    void tracksExplicitFileWithoutSibling(@TempDir @NotNull final Path directory) throws Exception {
        final Path parent = Files.createDirectory(directory.resolve("src"));
        final Path explicit = Files.writeString(parent.resolve("a.calc"), "a", UTF_8);
        Files.writeString(parent.resolve("b.calc"), "b", UTF_8);
        final WatchScope scope = WatchScope.of(List.of(), List.of(explicit), List.of(), (root, path) -> false);
        final List<Path> registrations = new ArrayList<>();

        final TreeSnapshot.Scan baseline = scan(scope, null, registrations::add, NOW);

        assertAll(
                () -> assertThat(baseline.snapshot().directories()).containsExactly(parent),
                () -> assertThat(baseline.snapshot().size()).isEqualTo(2),
                () -> assertThat(registrations).containsExactly(parent));
    }

    @Test
    @DisplayName("tracks a missing explicit file when its parent later creates it")
    void tracksLaterCreatedExplicitFile(@TempDir @NotNull final Path directory) throws Exception {
        final Path parent = Files.createDirectory(directory.resolve("src"));
        final Path missing = parent.resolve("new.calc");
        final WatchScope scope = WatchScope.of(List.of(), List.of(missing), List.of(), (root, path) -> false);
        final TreeSnapshot.Scan baseline = scan(scope, null, path -> { }, NOW);
        Files.writeString(missing, "new", UTF_8);

        final TreeSnapshot.Scan current = scan(scope, baseline.snapshot(), path -> { }, NOW);

        assertAll(
                () -> assertThat(baseline.snapshot().directories()).containsExactly(parent),
                () -> assertThat(current.changed()).containsExactly(missing));
    }

    @Test
    @DisplayName("does not register an explicit file whose parent is missing")
    void skipsExplicitFileWithMissingParent(@TempDir @NotNull final Path directory) throws Exception {
        final Path missing = directory.resolve("missing/a.calc");
        final WatchScope scope = WatchScope.of(List.of(), List.of(missing), List.of(), (root, path) -> false);
        final List<Path> registrations = new ArrayList<>();

        final TreeSnapshot.Scan baseline = scan(scope, null, registrations::add, NOW);

        assertAll(
                () -> assertThat(baseline.snapshot().size()).isZero(),
                () -> assertThat(registrations).isEmpty());
    }

    @Test
    @DisplayName("keeps an explicit file that matches an ignore glob")
    void keepsExplicitFileMatchingIgnoreGlob(@TempDir @NotNull final Path directory) throws Exception {
        final Path parent = Files.createDirectory(directory.resolve("src"));
        final Path explicit = Files.writeString(parent.resolve("a.calc~"), "one", UTF_8);
        final WatchScope scope = WatchScope.of(
                List.of(), List.of(explicit), WatchOptions.defaults().ignored(), (root, path) -> false);
        final TreeSnapshot.Scan baseline = scan(scope, null, path -> { }, NOW);
        Files.writeString(explicit, "two", UTF_8);

        final TreeSnapshot.Scan current = scan(scope, baseline.snapshot(), path -> { }, NOW);

        assertThat(current.changed()).containsExactly(explicit);
    }

    @Test
    @DisplayName("follows a symbolic-link directory operand when polling registers it")
    void followsSymbolicLinkRootWithPollingRegistrar(@TempDir @NotNull final Path directory) throws Exception {
        final Path target = Files.createDirectory(directory.resolve("target"));
        final Path file = Files.writeString(target.resolve("a.calc"), "a", UTF_8);
        final Path link = directory.resolve("src");
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | UnsupportedOperationException | SecurityException _) {
            Assumptions.abort("symbolic links are unavailable");
            return;
        }
        try (PollingChangeSource source = new PollingChangeSource(Duration.ofMillis(1))) {
            final TreeSnapshot.Scan baseline = scan(scope(link), null, source::register, NOW);

            assertAll(
                    () -> assertThat(baseline.snapshot().directories()).containsExactly(link),
                    () -> assertThat(baseline.snapshot().size()).isEqualTo(2),
                    () -> assertThat(file).exists());
        }
    }

    @Test
    @DisplayName("detects added, modified, and removed files")
    void detectsAddedModifiedRemoved(@TempDir @NotNull final Path directory) throws Exception {
        final Path modified = Files.writeString(directory.resolve("a.calc"), "old", UTF_8);
        final Path removed = Files.writeString(directory.resolve("b.calc"), "gone", UTF_8);
        Files.setLastModifiedTime(modified, FileTime.from(NOW));
        Files.setLastModifiedTime(removed, FileTime.from(NOW));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW.plusSeconds(1));

        Files.writeString(modified, "new content", UTF_8);
        Files.delete(removed);
        final Path added = Files.writeString(directory.resolve("c.calc"), "new", UTF_8);
        final TreeSnapshot.Scan current = scan(
                scope(directory), baseline.snapshot(), path -> { }, NOW.plusSeconds(2));

        assertThat(current.changed()).containsExactly(modified, removed, added);
    }

    @Test
    @DisplayName("preserves an inaccessible subtree despite an intervening sibling path")
    void preservesInaccessibleSubtreeWithInterveningSibling(@TempDir @NotNull final Path directory) throws Exception {
        final Path inaccessible = Files.createDirectory(directory.resolve("lib"));
        Files.writeString(inaccessible.resolve("b.calc"), "kept", UTF_8);
        Files.writeString(directory.resolve("lib.calc"), "sibling", UTF_8);
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        final Set<PosixFilePermission> original;
        try {
            original = Files.getPosixFilePermissions(inaccessible);
            Files.setPosixFilePermissions(inaccessible, EnumSet.noneOf(PosixFilePermission.class));
        } catch (final UnsupportedOperationException _) {
            Assumptions.abort("POSIX permissions are unavailable");
            return;
        }
        try {
            Assumptions.assumeFalse(Files.isReadable(inaccessible), "the current user bypasses file permissions");
            final TreeSnapshot.Scan current = scan(scope(directory), baseline.snapshot(), path -> { }, NOW);

            assertThat(current.changed()).isEmpty();
        } finally {
            Files.setPosixFilePermissions(inaccessible, original);
        }
    }

    @Test
    @DisplayName("a metadata-only change with an existing digest is ignored")
    void ignoresStatOnlyChange(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "same", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(3_600)));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(1_800)));

        final TreeSnapshot.Scan touched = scan(
                scope(directory), baseline.snapshot(), path -> { }, NOW);
        final TreeSnapshot.Scan unchanged = scan(
                scope(directory), touched.snapshot(), path -> { }, NOW.plusSeconds(3));

        assertAll(
                () -> assertThat(touched.changed()).isEmpty(),
                () -> assertThat(unchanged.changed()).isEmpty());
    }

    @Test
    @DisplayName("an atomic replacement with identical bytes is unchanged")
    void sameBytesNewInodeIsUnchanged(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "same", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(3_600)));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        final Path temporary = Files.writeString(directory.resolve(".a.tmp"), "same", UTF_8);
        Files.setLastModifiedTime(temporary, FileTime.from(NOW.minusSeconds(1_800)));
        try {
            Files.move(
                    temporary,
                    file,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (final AtomicMoveNotSupportedException _) {
            Assumptions.abort("the file system does not support atomic replacement");
        }

        final TreeSnapshot.Scan current = scan(
                scope(directory), baseline.snapshot(), path -> { }, NOW.plusSeconds(1));

        assertThat(current.changed()).isEmpty();
    }

    @Test
    @DisplayName("a content change from an old baseline counts as changed")
    void contentChangeFromOldBaselineCountsAsChanged(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(3_600)));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        Files.writeString(file, "longer", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW.minusSeconds(1_800)));

        final TreeSnapshot.Scan current = scan(scope(directory), baseline.snapshot(), path -> { }, NOW);

        assertThat(current.changed()).containsExactly(file);
    }

    @Test
    @DisplayName("racy entries are rehashed despite equal size and timestamp")
    void rehashesRacyEntries(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "aa", UTF_8);
        final FileTime modified = FileTime.from(NOW);
        Files.setLastModifiedTime(file, modified);
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW.plusSeconds(1));
        overwrite(file, "bb");
        Files.setLastModifiedTime(file, modified);

        final TreeSnapshot.Scan current = scan(
                scope(directory), baseline.snapshot(), path -> { }, NOW.plusSeconds(1));

        assertThat(current.changed()).containsExactly(file);
    }

    @Test
    @DisplayName("old files trust equal size timestamp and identity")
    void trustsStatForOldFiles(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "aa", UTF_8);
        final FileTime modified = FileTime.from(NOW);
        Files.setLastModifiedTime(file, modified);
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW.plusSeconds(3_600));
        overwrite(file, "bb");
        Files.setLastModifiedTime(file, modified);

        final TreeSnapshot.Scan current = scan(
                scope(directory), baseline.snapshot(), path -> { }, NOW.plusSeconds(3_600));

        assertThat(current.changed()).isEmpty();
    }

    @Test
    @DisplayName("does not follow directory symbolic links below a root")
    void skipsDirectoryLinks(@TempDir @NotNull final Path directory) throws Exception {
        final Path outside = Files.createDirectory(directory.resolve("outside"));
        Files.writeString(outside.resolve("hidden.calc"), "hidden", UTF_8);
        final Path root = Files.createDirectory(directory.resolve("root"));
        try {
            Files.createSymbolicLink(root.resolve("link"), outside);
        } catch (final IOException | UnsupportedOperationException | SecurityException _) {
            Assumptions.abort("symbolic links are unavailable");
        }

        final TreeSnapshot.Scan scan = scan(scope(root), null, path -> { }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().directories()).containsExactly(root),
                () -> assertThat(scan.snapshot().size()).isEqualTo(1));
    }

    @Test
    @DisplayName("prunes reserved trees and excludes ignored files")
    void prunesReservedAndIgnored(@TempDir @NotNull final Path directory) throws Exception {
        final Path output = Files.createDirectories(directory.resolve("out"));
        Files.writeString(output.resolve("generated.calc"), "generated", UTF_8);
        final Path metadata = Files.createDirectories(directory.resolve(".aether-nodes/cache"));
        Files.writeString(metadata.resolve("blob"), "blob", UTF_8);
        final Path generated = Files.createDirectory(directory.resolve("generated"));
        Files.writeString(generated.resolve("ignored.calc"), "ignored", UTF_8);
        final Path kept = Files.writeString(directory.resolve("kept.calc"), "kept", UTF_8);
        final WatchScope scope = WatchScope.of(
                List.of(directory),
                List.of(),
                WatchOptions.defaults().withIgnored(List.of("**/generated/**")).ignored(),
                (root, path) -> path.startsWith(root.resolve("out")));

        final TreeSnapshot.Scan scan = scan(scope, null, path -> { }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().directories()).containsExactly(directory, generated),
                () -> assertThat(scan.snapshot().size()).isEqualTo(3),
                () -> assertThat(scan.changed()).isEmpty(),
                () -> assertThat(kept).exists());
    }

    @Test
    @DisplayName("the first containing root keeps pruning a nested operand")
    void firstRootPrunesNestedOperand(@TempDir @NotNull final Path directory) throws Exception {
        final Path nested = Files.createDirectory(directory.resolve("out"));
        Files.writeString(nested.resolve("generated.calc"), "generated", UTF_8);
        final WatchScope scope = WatchScope.of(
                List.of(directory, nested),
                List.of(),
                List.of(),
                (root, path) -> root.equals(directory) && path.startsWith(nested));

        final TreeSnapshot.Scan scan = scan(scope, null, path -> { }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().directories()).containsExactly(directory),
                () -> assertThat(scan.snapshot().size()).isEqualTo(1));
    }

    @Test
    @DisplayName("a vanished directory during registration skips its subtree")
    void vanishedDirectoryRegistrationSkipsSubtree(@TempDir @NotNull final Path directory) throws Exception {
        final Path vanished = Files.createDirectory(directory.resolve("a"));
        Files.writeString(vanished.resolve("hidden.calc"), "hidden", UTF_8);
        final Path keptDirectory = Files.createDirectory(directory.resolve("b"));
        Files.writeString(keptDirectory.resolve("kept.calc"), "kept", UTF_8);

        final TreeSnapshot.Scan scan = scan(scope(directory), null, path -> {
            if (path.equals(vanished)) {
                throw new NoSuchFileException(path.toString());
            }
        }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().directories()).containsExactly(directory, keptDirectory),
                () -> assertThat(scan.snapshot().size()).isEqualTo(3));
    }

    @Test
    @DisplayName("access-denied registration does not abandon the platform source")
    void skipsUnreadableDirectory(@TempDir @NotNull final Path directory) throws Exception {
        final Path denied = Files.createDirectory(directory.resolve("a"));
        final Path kept = Files.createDirectory(directory.resolve("b"));
        Files.writeString(kept.resolve("kept.calc"), "kept", UTF_8);

        final TreeSnapshot.Scan scan = scan(scope(directory), null, path -> {
            if (path.equals(denied)) {
                throw new AccessDeniedException(path.toString());
            }
        }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().directories()).contains(directory, denied, kept),
                () -> assertThat(scan.snapshot().size()).isEqualTo(4));
    }

    @Test
    @DisplayName("a non-recoverable registration failure propagates")
    void otherRegistrationFailurePropagates(@TempDir @NotNull final Path directory) {
        assertThatThrownBy(() -> scan(scope(directory), null, path -> {
            throw new IOException("limit");
        }, NOW))
                .isInstanceOf(IOException.class)
                .hasMessage("limit");
    }

    @Test
    @DisplayName("a forced known directory is registered again")
    void forceRegisterReRegistersKnownDirectory(@TempDir @NotNull final Path directory) throws Exception {
        final Path child = Files.createDirectory(directory.resolve("a"));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        final List<Path> registrations = new ArrayList<>();

        TreeSnapshot.scan(
                scope(directory),
                baseline.snapshot(),
                Set.of(child),
                false,
                registrations::add,
                InstantSource.fixed(NOW),
                Cancellation.NONE);

        assertThat(registrations).containsExactly(child);
    }

    @Test
    @DisplayName("register-all registers every known directory")
    void registerAllRegistersEverything(@TempDir @NotNull final Path directory) throws Exception {
        final Path child = Files.createDirectory(directory.resolve("a"));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        final List<Path> registrations = new ArrayList<>();

        TreeSnapshot.scan(
                scope(directory),
                baseline.snapshot(),
                Set.of(),
                true,
                registrations::add,
                InstantSource.fixed(NOW),
                Cancellation.NONE);

        assertThat(registrations).containsExactly(directory, child);
    }

    @Test
    @DisplayName("does not report a path beyond depth-first truncation as removed")
    void ignoresRemovalBeyondDepthFirstTruncation(@TempDir @NotNull final Path directory) throws Exception {
        final Path nested = Files.createDirectory(directory.resolve("a"));
        Files.writeString(nested.resolve("z1"), "one", UTF_8);
        final Path later = Files.writeString(directory.resolve("a.txt"), "later", UTF_8);
        final TreeSnapshot.Scan baseline = TreeSnapshot.scan(
                scope(directory),
                null,
                Set.of(),
                false,
                path -> { },
                InstantSource.fixed(NOW),
                Cancellation.NONE,
                4);
        final Path added = Files.writeString(nested.resolve("z2"), "two", UTF_8);

        final TreeSnapshot.Scan current = TreeSnapshot.scan(
                scope(directory),
                baseline.snapshot(),
                Set.of(),
                false,
                path -> { },
                InstantSource.fixed(NOW),
                Cancellation.NONE,
                4);

        assertAll(
                () -> assertThat(current.snapshot().truncated()).isTrue(),
                () -> assertThat(current.changed()).containsExactly(added),
                () -> assertThat(later).exists());
    }

    @Test
    @DisplayName("stops at the entry limit without claiming later paths were removed")
    void stopsAtEntryLimit(@TempDir @NotNull final Path directory) throws Exception {
        Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        Files.writeString(directory.resolve("b.calc"), "b", UTF_8);
        Files.writeString(directory.resolve("c.calc"), "c", UTF_8);
        final Path later = Files.writeString(directory.resolve("d.calc"), "d", UTF_8);
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW);
        Files.delete(later);

        final TreeSnapshot.Scan limited = TreeSnapshot.scan(
                scope(directory),
                baseline.snapshot(),
                Set.of(),
                false,
                path -> { },
                InstantSource.fixed(NOW),
                Cancellation.NONE,
                3);

        assertAll(
                () -> assertThat(limited.snapshot().size()).isEqualTo(3),
                () -> assertThat(limited.snapshot().truncated()).isTrue(),
                () -> assertThat(limited.changed()).isEmpty());
    }

    @Test
    @DisplayName("an unreadable regular file changes kind")
    void unreadableFileIsAChange(@TempDir @NotNull final Path directory) throws Exception {
        final Path file = Files.writeString(directory.resolve("a.calc"), "a", UTF_8);
        Files.setLastModifiedTime(file, FileTime.from(NOW));
        final TreeSnapshot.Scan baseline = scan(scope(directory), null, path -> { }, NOW.plusSeconds(1));
        final Set<PosixFilePermission> original;
        try {
            original = Files.getPosixFilePermissions(file);
            Files.setPosixFilePermissions(file, EnumSet.noneOf(PosixFilePermission.class));
        } catch (final UnsupportedOperationException _) {
            Assumptions.abort("POSIX permissions are unavailable");
            return;
        }
        try {
            Assumptions.assumeFalse(Files.isReadable(file), "the current user bypasses file permissions");
            final TreeSnapshot.Scan current = scan(
                    scope(directory), baseline.snapshot(), path -> { }, NOW.plusSeconds(1));
            assertThat(current.changed()).containsExactly(file);
        } finally {
            Files.setPosixFilePermissions(file, original);
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("a FIFO is classified without opening it")
    void fifoIsNeverOpened(@TempDir @NotNull final Path directory) throws Exception {
        final Path fifo = directory.resolve("pipe");
        final Process process;
        try {
            process = new ProcessBuilder("mkfifo", fifo.toString()).start();
        } catch (final IOException _) {
            Assumptions.abort("mkfifo is unavailable");
            return;
        }
        assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        Assumptions.assumeTrue(process.exitValue() == 0, "mkfifo failed");

        final TreeSnapshot.Scan scan = scan(scope(directory), null, path -> { }, NOW);

        assertAll(
                () -> assertThat(scan.snapshot().size()).isEqualTo(2),
                () -> assertThat(scan.changed()).isEmpty());
    }

    @Test
    @DisplayName("honours cancellation before walking")
    void honoursCancellation(@TempDir @NotNull final Path directory) {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();

            assertThatThrownBy(() -> TreeSnapshot.scan(
                    scope(directory),
                    null,
                    Set.of(),
                    true,
                    path -> { },
                    InstantSource.fixed(NOW),
                    source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Creates a directory-only scope without watch exclusions.
     *
     * @param directory absolute directory root
     * @return immutable scope
     */
    @NotNull
    private static WatchScope scope(@NotNull final Path directory) {
        return WatchScope.of(List.of(directory), List.of(), List.of(), (root, path) -> false);
    }

    /**
     * Runs a full baseline or comparison scan with no forced registrations.
     *
     * @param scope fixed scope
     * @param previous prior snapshot, or {@code null}
     * @param registrar registration callback
     * @param now fixed wall-clock time
     * @return immutable scan result
     * @throws IOException if registration fails
     */
    @NotNull
    private static TreeSnapshot.Scan scan(@NotNull final WatchScope scope,
            @Nullable final TreeSnapshot previous,
            @NotNull final TreeSnapshot.Registrar registrar,
            @NotNull final Instant now) throws IOException {
        return TreeSnapshot.scan(
                scope,
                previous,
                Set.of(),
                false,
                registrar,
                InstantSource.fixed(now),
                Cancellation.NONE);
    }

    /**
     * Replaces an existing file's bytes through its current channel to retain provider identity.
     *
     * @param file existing regular file
     * @param text equal-length replacement text
     * @throws IOException if writing fails
     */
    private static void overwrite(@NotNull final Path file, @NotNull final String text) throws IOException {
        try (FileChannel channel = FileChannel.open(
                file, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            channel.write(UTF_8.encode(text));
        }
    }
}
