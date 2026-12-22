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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

import java.net.URI;
import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical resource identities, URI conversion and path-reference resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResourceIdTest {

    /**
     * Whether the default file system has Windows drives and separators.
     */
    private static final boolean WINDOWS = "\\".equals(FileSystems.getDefault().getSeparator());

    @Test
    @DisplayName("parse accepts only lower-case ASCII schemes and preserves the rest")
    void validatesCanonicalScheme() {
        final String longInvalid = "X".repeat(300);

        assertAll(
                () -> assertThat(ResourceId.parse("virtual:").canonical()).isEqualTo("virtual:"),
                () -> assertThat(ResourceId.parse("virtual:").displayName()).isEqualTo("virtual:"),
                () -> assertThat(ResourceId.parse("a+b.c-d:rest").canonical()).isEqualTo("a+b.c-d:rest"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ResourceId.parse("FILE:///x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ResourceId.parse("1ab:x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ResourceId.parse("noscheme")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ResourceId.parse(":x")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceId.parse(longInvalid))
                        .withMessage("invalid resource id \"" + "X".repeat(100)
                                + "...\": expected scheme:rest with a scheme matching [a-z][a-z0-9+.-]*"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceId.parse(null))
                        .withMessage("canonical"));
    }

    @Test
    @DisplayName("virtual identities are opaque and accept arbitrary names")
    void createsOpaqueVirtualIds() {
        final ResourceId virtual = ResourceId.virtual("<input>");

        assertAll(
                () -> assertThat(virtual.canonical()).isEqualTo("virtual:<input>"),
                () -> assertThat(virtual.scheme()).isEqualTo("virtual"),
                () -> assertThat(virtual.toUri()).isNull(),
                () -> assertThat(virtual.toPath()).isNull(),
                () -> assertThat(virtual.displayName()).isEqualTo("<input>"),
                () -> assertThat(virtual.isHierarchical()).isFalse(),
                () -> assertThat(virtual.parent()).isNull(),
                () -> assertThat(virtual.resolve("x")).isNull(),
                () -> assertThat(ResourceId.virtual("a\nb").canonical()).isEqualTo("virtual:a\nb"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceId.virtual(null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("file paths become decoded normalized identities without probing directories")
    void createsFileIdsFromPaths() {
        assertAll(
                () -> assertThat(ResourceId.file(Path.of("/p/a b/\u00E4.cfg")).canonical())
                        .isEqualTo(fileRoot() + "p/a b/\u00E4.cfg"),
                () -> assertThat(ResourceId.file(Path.of("/p/./x/../a.cfg")).canonical())
                        .isEqualTo(fileRoot() + "p/a.cfg"),
                () -> assertThat(ResourceId.file(Path.of("/")).canonical()).isEqualTo(fileRoot()),
                () -> assertThat(ResourceId.file(Path.of("/a\\b")).canonical())
                        .isEqualTo(WINDOWS ? fileRoot() + "a/b" : "file:///a\\b"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceId.file(null))
                        .withMessage("path"));
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows file ids require the Windows file-system provider")
    void formatsWindowsDriveAndUncRoots() {
        assertAll(
                () -> assertThat(ResourceId.file(Path.of("C:\\Work\\a.tiny")).canonical())
                        .isEqualTo("file:///c:/Work/a.tiny"),
                () -> assertThat(ResourceId.file(Path.of("\\\\Server\\share\\x.cfg")).canonical())
                        .isEqualTo("file://server/share/x.cfg"));
    }

    @Test
    @DisplayName("file URI canonicalization decodes strict UTF-8 and normalizes authority and drive")
    void canonicalizesFileUris() {
        assertAll(
                () -> assertThat(ResourceId.of(URI.create("file:///c%3A/Work/a.tiny")).canonical())
                        .isEqualTo("file:///c:/Work/a.tiny"),
                () -> assertThat(ResourceId.of(URI.create("FILE://LocalHost/p/x")).canonical())
                        .isEqualTo("file:///p/x"),
                () -> assertThat(ResourceId.of(URI.create("file://Server/share/x")).canonical())
                        .isEqualTo("file://server/share/x"),
                () -> assertThat(ResourceId.of(URI.create("file:/home/x")).canonical())
                        .isEqualTo("file:///home/x"),
                () -> assertThat(ResourceId.of(URI.create("file://host")).canonical())
                        .isEqualTo("file://host/"),
                () -> assertThat(ResourceId.of(URI.create(fileRoot() + "p/a%20b/%C3%A4.cfg")))
                        .isEqualTo(ResourceId.file(Path.of("/p/a b/\u00E4.cfg"))),
                () -> assertThat(ResourceId.of(URI.create("file:///a/%FF")).canonical())
                        .isEqualTo("file:///a/%FF"),
                () -> assertThat(ResourceId.of(URI.create("file:///%E2%82")).canonical())
                        .isEqualTo("file:///%E2%82"),
                () -> assertThat(ResourceId.of(URI.create("file:///a%2Fb")).canonical())
                        .isEqualTo("file:///a/b"));
    }

    @Test
    @Tag("windows")
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows file URI canonicalization lower-cases drive letters")
    void canonicalizesWindowsDriveUris() {
        assertThat(ResourceId.of(URI.create("file:///C:/Work/a.tiny")).canonical())
                .isEqualTo("file:///c:/Work/a.tiny");
    }

    @Test
    @Tag("posix")
    @DisabledOnOs(OS.WINDOWS)
    @DisplayName("non-Windows providers preserve a drive-shaped first directory component")
    void preservesDriveShapedPosixDirectoryComponents() {
        final ResourceId id = ResourceId.file(Path.of("/C:/x"));

        assertAll(
                () -> assertThat(id.canonical()).isEqualTo("file:///C:/x"),
                () -> assertThat(ResourceId.of(id.toUri())).isEqualTo(id),
                () -> assertThat(ResourceId.of(URI.create("file:///C:/x")).toPath())
                        .isEqualTo(Path.of("/C:/x")));
    }

    @Test
    @DisplayName("URI canonicalization rejects unsupported file URI shapes")
    void rejectsInvalidFileUris() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceId.of(URI.create("file:a.txt")))
                        .withMessage("file URI is not hierarchical: file:a.txt"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceId.of(URI.create("file:///a?x")))
                        .withMessage("file URI must not have a query or fragment: file:///a?x"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceId.of(URI.create("file:///a#y")))
                        .withMessage("file URI must not have a query or fragment: file:///a#y"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ResourceId.of(URI.create("a/b")))
                        .withMessage("URI has no scheme: a/b"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ResourceId.of(null))
                        .withMessage("uri"));
    }

    @Test
    @DisplayName("non-file URI schemes are lower-cased while their remainder stays raw")
    void preservesNonFileUriRemainder() {
        assertAll(
                () -> assertThat(ResourceId.of(URI.create("Untitled:Untitled-1")).canonical())
                        .isEqualTo("untitled:Untitled-1"),
                () -> assertThat(ResourceId.of(URI.create("https://Example.org/A?q=1#f")).canonical())
                        .isEqualTo("https://Example.org/A?q=1#f"));
    }

    @Test
    @DisplayName("scheme case normalization is independent of the default locale")
    void ignoresDefaultLocale() {
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertThat(ResourceId.of(URI.create("FILE:///x")).canonical()).isEqualTo("file:///x");
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    @DisplayName("file URI conversion encodes UTF-8 and reserved path characters")
    void encodesFileUris() {
        assertAll(
                () -> assertThat(ResourceId.parse("file:///p/a b/\u00E4.cfg").toUri())
                        .isEqualTo(URI.create("file:///p/a%20b/%C3%A4.cfg")),
                () -> assertThat(ResourceId.parse("file:///p/a%20b").toUri())
                        .isEqualTo(URI.create("file:///p/a%2520b")),
                () -> assertThat(ResourceId.parse("file:///c:/Work/a:b").toUri())
                        .isEqualTo(URI.create("file:///c:/Work/a%3Ab")),
                () -> assertThat(ResourceId.parse("file:///x+y@z#q?r").toUri())
                        .isEqualTo(URI.create("file:///x%2By%40z%23q%3Fr")),
                () -> assertThat(ResourceId.parse("file:/p/q").toUri())
                        .isEqualTo(URI.create("file:/p/q")),
                () -> assertThat(ResourceId.parse("file:///a\uD800").toUri()).isNull(),
                () -> assertThat(ResourceId.parse("mem://a/b c").toUri()).isNull(),
                () -> assertThat(ResourceId.parse("untitled:Untitled-1").toUri())
                        .isEqualTo(URI.create("untitled:Untitled-1")));
    }

    @Test
    @DisplayName("file path conversion decodes exactly one URI encoding layer")
    void convertsFileIdsToPaths() {
        assertAll(
                () -> assertThat(ResourceId.parse("file:///p/a b/\u00E4.cfg").toPath())
                        .isEqualTo(Path.of("/p/a b/\u00E4.cfg")),
                () -> assertThat(ResourceId.parse("file:///p/a%20b").toPath())
                        .isEqualTo(Path.of("/p/a%20b")),
                () -> assertThat(ResourceId.parse("file:///p/").toPath()).isEqualTo(Path.of("/p")),
                () -> assertThat(ResourceId.parse("file://server/share/x").toPath())
                        .isEqualTo(WINDOWS ? Path.of("\\\\server\\share\\x") : null),
                () -> assertThat(ResourceId.parse("file:///x\u0000y").toPath()).isNull(),
                () -> assertThat(ResourceId.virtual("x").toPath()).isNull());
    }

    @Test
    @DisplayName("path-reference resolution follows literal RFC examples")
    void resolvesDotSegments() {
        final ResourceId base = ResourceId.parse("http://a/b/c/d");
        final String[][] rows = {
                {"g", "http://a/b/c/g"},
                {"./g", "http://a/b/c/g"},
                {"g/", "http://a/b/c/g/"},
                {"/g", "http://a/g"},
                {"..", "http://a/b/"},
                {"../", "http://a/b/"},
                {"../g", "http://a/b/g"},
                {"../..", "http://a/"},
                {"../../", "http://a/"},
                {"../../g", "http://a/g"},
                {"../../../g", "http://a/g"},
                {"../../../../g", "http://a/g"},
                {"/./g", "http://a/g"},
                {"/../g", "http://a/g"},
                {"g.", "http://a/b/c/g."},
                {".g", "http://a/b/c/.g"},
                {"g..", "http://a/b/c/g.."},
                {"..g", "http://a/b/c/..g"},
                {"./../g", "http://a/b/g"},
                {"./g/.", "http://a/b/c/g/"},
                {"g/./h", "http://a/b/c/g/h"},
                {"g/../h", "http://a/b/c/h"},
                {".", "http://a/b/c/"},
                {"./", "http://a/b/c/"},
                {"sub/../a.cfg", "http://a/b/c/a.cfg"},
                {"a b/%41.cfg", "http://a/b/c/a b/%41.cfg"}
        };

        for (final String[] row : rows) {
            assertThat(base.resolve(row[0]).canonical()).isEqualTo(row[1]);
        }
        assertThat(base.resolve("")).isSameAs(base);
    }

    @Test
    @DisplayName("resolution preserves authority form and treats requests as decoded paths")
    void resolvesResourceSpecificCases() {
        final ResourceId file = ResourceId.parse("file:///p/x.cfg");

        assertAll(
                () -> assertThat(ResourceId.parse("mem://host").resolve("x").canonical())
                        .isEqualTo("mem://host/x"),
                () -> assertThat(ResourceId.parse("file:/p/x.cfg").resolve("../y").canonical())
                        .isEqualTo("file:/y"),
                () -> assertThat(file.resolve("//x").canonical()).isEqualTo("file:////x"),
                () -> assertThat(ResourceId.parse("file:///project/conf/app.cfg")
                        .resolve("../shared/net.cfg").canonical())
                        .isEqualTo("file:///project/shared/net.cfg"),
                () -> assertThat(file.resolve("sub/../a.cfg").canonical()).isEqualTo("file:///p/a.cfg"),
                () -> assertThat(file.resolve("./a.cfg").canonical()).isEqualTo("file:///p/a.cfg"),
                () -> assertThat(file.resolve("../../../up.cfg").canonical()).isEqualTo("file:///up.cfg"),
                () -> assertThat(file.resolve("a\\b").canonical()).isEqualTo("file:///p/a\\b"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> file.resolve(null))
                        .withMessage("relative"));
    }

    @Test
    @DisplayName("resolution keeps double-slash paths out of the authority position")
    void resolvesDoubleSlashPathsWithoutCreatingAuthorities() {
        final ResourceId direct = ResourceId.parse("file:/p/x.cfg").resolve("//etc/passwd");
        final ResourceId throughParent = ResourceId.parse("file:/p/").resolve("..//q");

        assertAll(
                () -> assertThat(direct.canonical()).isEqualTo("file:/.//etc/passwd"),
                () -> assertThat(direct.toUri()).isEqualTo(URI.create("file:/.//etc/passwd")),
                () -> assertThat(throughParent.canonical()).isEqualTo("file:/.//q"),
                () -> assertThat(throughParent.toUri()).isEqualTo(URI.create("file:/.//q")));
    }

    @Test
    @DisplayName("parent and display names distinguish roots authorities and opaque ids")
    void computesParentsAndDisplayNames() {
        assertParentAndName("file:///a/b.cfg", "file:///a/", "b.cfg");
        assertParentAndName("file:///a/", "file:///", "a");
        assertParentAndName("file:///", null, "file:///");
        assertParentAndName("mem://host/x", "mem://host/", "x");
        assertParentAndName("mem://host", null, "mem://host");
        assertParentAndName("mem://host/", null, "mem://host/");
        assertParentAndName("file:/p/q", "file:/p/", "q");
        assertParentAndName("untitled:Untitled-1", null, "Untitled-1");

        ResourceId current = ResourceId.parse("file:///a/b/c/d.cfg");
        int parents = 0;
        while (current.parent() != null) {
            current = current.parent();
            parents++;
        }
        assertThat(parents).isEqualTo(4);
    }

    @Test
    @DisplayName("display names skip every trailing empty path component")
    void skipsTrailingEmptyPathComponentsInDisplayNames() {
        assertThat(ResourceId.parse("file:///a//").displayName()).isEqualTo("a");
    }

    @Test
    @DisplayName("equality ordering hashing and text use the canonical UTF-16 string")
    void comparesCanonicalStrings() {
        final ResourceId first = ResourceId.parse("file:///B");
        final ResourceId equal = ResourceId.parse("file:///B");
        final ResourceId later = ResourceId.parse("file:///a");

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.compareTo(later)).isNegative(),
                () -> assertThat(first.toString()).isEqualTo("file:///B"),
                () -> assertThat(first).isNotEqualTo("file:///B"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> first.compareTo(null))
                        .withMessage("other"));
    }

    @Test
    @DisplayName("canonical file URI round trips preserve literal reserved and non-ASCII names")
    void roundTripsCanonicalFileUris() {
        final String[] canonicalIds = {
                "file:///p/a%20b",
                "file:///p/a b/\u00E4.cfg",
                "file:///p/x+y@z#q?r",
                "file:///c:/Work/a:b",
                "file:///p/\uD83D\uDE00"
        };
        for (final String canonical : canonicalIds) {
            final ResourceId id = ResourceId.parse(canonical);
            assertThat(ResourceId.of(id.toUri())).isEqualTo(id);
        }
    }

    /**
     * Verifies one literal parent and display-name row.
     *
     * @param canonical the input identity
     * @param parent the expected parent canonical string, or {@code null}
     * @param displayName the expected display name
     */
    private static void assertParentAndName(@NotNull final String canonical, @Nullable final String parent,
                                            @NotNull final String displayName) {
        final ResourceId id = ResourceId.parse(canonical);
        assertAll(
                () -> assertThat(id.parent() == null ? null : id.parent().canonical()).isEqualTo(parent),
                () -> assertThat(id.displayName()).isEqualTo(displayName));
    }

    /**
     * Returns the canonical prefix of absolute file identities on this platform.
     *
     * <p>A rooted path has no drive of its own on Windows. Making it absolute adds the current drive.
     *
     * @return {@code file:///}, followed on Windows by the lower-case current drive and a slash
     */
    @NotNull
    private static String fileRoot() {
        final String root = Path.of("/").toAbsolutePath().toString();
        return WINDOWS ? "file:///" + root.substring(0, 2).toLowerCase(Locale.ROOT) + "/" : "file:///";
    }
}
