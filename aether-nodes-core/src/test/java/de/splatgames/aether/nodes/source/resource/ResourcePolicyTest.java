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

import de.splatgames.aether.nodes.source.load.SourceLoader;
import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies resource policy defaults, builder validation and structural semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourcePolicyTest {

    @Test
    @DisplayName("deny-all and a default builder carry the literal default settings")
    void defaultsAreDenyByDefault() {
        final ResourcePolicy denied = ResourcePolicy.denyAll();
        final ResourcePolicy built = ResourcePolicy.builder().build();

        assertAll(
                () -> assertThat(denied).isEqualTo(built),
                () -> assertThat(denied.roots()).isEmpty(),
                () -> assertThat(denied.symlinks()).isEqualTo(SymlinkPolicy.FOLLOW_WITHIN_ROOTS),
                () -> assertThat(denied.allowsListing()).isFalse(),
                () -> assertThat(denied.maxListingEntries()).isEqualTo(10_000),
                () -> assertThat(denied.allowsEnvironment("HOME")).isFalse(),
                () -> assertThat(denied.loader()).isEqualTo(SourceLoader.strict()));
    }

    @Test
    @DisplayName("deny-all returns one cached instance")
    // The factory explicitly promises identity reuse.
    @SuppressWarnings("ReferenceEquality")
    void denyAllIsCached() {
        assertThat(ResourcePolicy.denyAll() == ResourcePolicy.denyAll()).isTrue();
    }

    @Test
    @DisplayName("allowed roots accumulate, normalize and deduplicate in insertion order")
    void rootsAccumulateNormalizeAndDeduplicate(@NotNull @TempDir final Path temp) {
        final Path first = temp.resolve("a/b/../c");
        final Path normalized = temp.resolve("a/c");
        final Path second = temp.resolve("d");
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowRoot(first)
                .allowRoot(second)
                .allowRoot(normalized)
                .build();

        assertThat(policy.roots()).containsExactly(normalized, second);
    }

    @Test
    @DisplayName("an existing root spelled through a symbolic link is stored as its real target")
    void existingSymlinkRootStoresRealPath(@NotNull @TempDir final Path temp) throws IOException {
        final Path target = Files.createDirectory(temp.resolve("target"));
        final Path link = temp.resolve("link");
        final boolean created = createSymbolicLink(link, target);
        assumeTrue(created, "symbolic links are unavailable on this host or file system");

        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(link).build();

        assertThat(policy.roots()).containsExactly(target.toRealPath());
    }

    @Test
    @DisplayName("allow-root rejects relative paths and paths from a non-default provider")
    void allowRootRejectsUnsupportedPaths(@NotNull @TempDir final Path temp) throws IOException {
        final Path archive = temp.resolve("test.zip");
        final URI uri = URI.create("jar:" + archive.toUri());
        try (FileSystem zip = FileSystems.newFileSystem(uri, Map.of("create", "true"))) {
            assertAll(
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> ResourcePolicy.builder().allowRoot(Path.of("relative")))
                            .withMessage("root must be absolute: relative"),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> ResourcePolicy.builder().allowRoot(zip.getPath("/")))
                            .withMessage("root does not belong to the default file system: jar"));
        }
    }

    @Test
    @DisplayName("environment grants union over calls and use exact case-sensitive equality")
    void environmentGrantsAccumulate() {
        final ResourcePolicy policy = ResourcePolicy.builder()
                .allowEnvironment(Set.of("HOME"))
                .allowEnvironment(Set.of("PATH"))
                .build();

        assertAll(
                () -> assertThat(policy.allowsEnvironment("HOME")).isTrue(),
                () -> assertThat(policy.allowsEnvironment("PATH")).isTrue(),
                () -> assertThat(policy.allowsEnvironment("home")).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> policy.allowsEnvironment(null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("builder collection methods reject null collections and elements")
    void collectionMethodsRejectNulls() {
        final Set<String> names = new HashSet<>();
        names.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourcePolicy.builder().allowRoot(null))
                        .withMessage("root"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourcePolicy.builder().allowEnvironment(null))
                        .withMessage("names"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourcePolicy.builder().allowEnvironment(names)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourcePolicy.builder().symlinks(null))
                        .withMessage("policy"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourcePolicy.builder().loader(null))
                        .withMessage("loader"));
    }

    @Test
    @DisplayName("listing bound accepts both endpoints and rejects values outside them")
    void listingBoundValidatesEndpoints() {
        assertAll(
                () -> assertThat(ResourcePolicy.builder().maxListingEntries(1).build().maxListingEntries())
                        .isEqualTo(1),
                () -> assertThat(ResourcePolicy.builder().maxListingEntries(1_000_000).build()
                        .maxListingEntries()).isEqualTo(1_000_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourcePolicy.builder().maxListingEntries(0))
                        .withMessage("maxListingEntries must be in [1, 1000000]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourcePolicy.builder().maxListingEntries(1_000_001))
                        .withMessage("maxListingEntries must be in [1, 1000000]: 1000001"));
    }

    @Test
    @DisplayName("roots are an unmodifiable snapshot")
    void rootsAreUnmodifiable(@NotNull @TempDir final Path temp) {
        final ResourcePolicy policy = ResourcePolicy.builder().allowRoot(temp).build();

        assertThatThrownBy(() -> policy.roots().add(temp.resolve("other")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("equality and hash code include every policy setting")
    void equalityIncludesEverySetting(@NotNull @TempDir final Path temp) {
        final ResourcePolicy base = ResourcePolicy.builder().build();
        final ResourcePolicy equal = ResourcePolicy.builder().build();

        assertAll(
                () -> assertThat(base).isEqualTo(equal),
                () -> assertThat(base.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder().allowRoot(temp).build()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder()
                        .symlinks(SymlinkPolicy.NEVER_FOLLOW).build()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder().allowListing(true).build()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder().maxListingEntries(1).build()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder()
                        .allowEnvironment(Set.of("HOME")).build()),
                () -> assertThat(base).isNotEqualTo(ResourcePolicy.builder()
                        .loader(SourceLoader.strict().withMaxBytes(1)).build()),
                () -> assertThat(base).isNotEqualTo(null),
                () -> assertThat(base).isNotEqualTo("policy"));
    }

    @Test
    @DisplayName("toString lists environment names in deterministic code-unit order")
    void toStringIsDeterministic() {
        final ResourcePolicy policy = ResourcePolicy.builder()
                .symlinks(SymlinkPolicy.NEVER_FOLLOW)
                .allowListing(true)
                .maxListingEntries(64)
                .allowEnvironment(Set.of("PATH", "HOME"))
                .loader(SourceLoader.strict().withMaxBytes(8))
                .build();

        assertThat(policy.toString()).isEqualTo(
                "ResourcePolicy[roots=[], symlinks=NEVER_FOLLOW, listing=true, maxListingEntries=64, "
                        + "environment=[HOME, PATH], loader=SourceLoader[charset=UTF-8, bom=STRIP_MATCHING, "
                        + "malformed=REPORT, maxBytes=8, replacementOnFailure=false]]");
    }

    @Test
    @DisplayName("a builder can build repeatedly without mutating prior policies")
    void builderIsReusable(@NotNull @TempDir final Path temp) throws IOException {
        final ResourcePolicy.Builder builder = ResourcePolicy.builder().allowEnvironment(Set.of("HOME"));
        final ResourcePolicy first = builder.build();
        final ResourcePolicy equal = builder.build();
        final ResourcePolicy changed = builder.allowRoot(temp)
                .allowEnvironment(Set.of("PATH"))
                .build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first).isNotSameAs(equal),
                () -> assertThat(first.roots()).isEmpty(),
                () -> assertThat(first.allowsEnvironment("PATH")).isFalse(),
                () -> assertThat(changed.roots()).containsExactly(temp.toRealPath()),
                () -> assertThat(changed.allowsEnvironment("PATH")).isTrue());
    }

    /**
     * Attempts to create a symbolic link without making unsupported hosts fail the suite.
     *
     * @param link the link path to create
     * @param target the link target
     * @return {@code true} when creation succeeded
     */
    private static boolean createSymbolicLink(@NotNull final Path link, @NotNull final Path target) {
        try {
            Files.createSymbolicLink(link, target);
            return true;
        } catch (final IOException | UnsupportedOperationException | SecurityException ignored) {
            return false;
        }
    }
}
