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

package de.splatgames.aether.nodes.testkit;

import de.splatgames.aether.nodes.testkit.internal.CallSite;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies inline comparison, mode messages and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InlineSnapshotTest {

    /**
     * Stable synthetic site used by mode tests.
     */
    private static final CallSite SITE = new CallSite("x.Y", "Y.java", 7);

    @Test
    @DisplayName("verify mismatch carries normalized values and an actionable source location")
    void verifyMismatch() {
        final InlineSnapshot snapshot = new InlineSnapshot("old", SITE);

        final SnapshotMismatchError error = catchThrowableOfType(
                SnapshotMismatchError.class,
                () -> snapshot.assertMatches("new", ExpectMode.VERIFY, List.of()));

        assertAll(
                () -> assertThat(error.getMessage()).startsWith(
                        "inline snapshot mismatch at x/Y.java:7; run the tests with "
                                + "-Daether.expect=update or AETHER_EXPECT=update "
                                + "to rewrite the expected literal\n"),
                () -> assertThat(error.expected()).isEqualTo("old\n"),
                () -> assertThat(error.actual()).isEqualTo("new\n"),
                () -> assertThat(error.location()).isEqualTo("x/Y.java:7"));
    }

    @Test
    @DisplayName("strict mismatch states that expectations are never rewritten")
    void strictMismatch() {
        final InlineSnapshot snapshot = new InlineSnapshot("old", SITE);

        assertThatThrownBy(() -> snapshot.assertMatches("new", ExpectMode.STRICT, List.of()))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("inline snapshot mismatch at x/Y.java:7; "
                        + "strict mode never rewrites expectations\n");
    }

    @Test
    @DisplayName("a missing final line feed compares equal without looking for source files")
    void normalizationCanMatchWithoutIo() {
        final InlineSnapshot snapshot = new InlineSnapshot("a\n", SITE);

        assertThatNoException().isThrownBy(() -> snapshot.assertMatches(
                "a",
                ExpectMode.UPDATE,
                List.of(Path.of("directory-that-does-not-exist"))));
    }

    @Test
    @DisplayName("update rewrites a source literal through the inline snapshot seam")
    void updateRewritesSourceLiteral(@TempDir @NotNull final Path temporary) throws IOException {
        final Path root = temporary.resolve("src/test/java");
        final Path file = root.resolve("sample/C.java");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "package sample;\nexpect(\"a\");\n", StandardCharsets.UTF_8);
        final InlineSnapshot snapshot = new InlineSnapshot("a", new CallSite("sample.C", "C.java", 2));

        snapshot.assertMatches("b", ExpectMode.UPDATE, List.of(root));

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(
                "package sample;\nexpect(\"\"\"\n    b\n    \"\"\");\n");
    }

    @Test
    @DisplayName("update reports every searched source candidate when no source file exists")
    void updateReportsMissingSource() {
        final InlineSnapshot snapshot = new InlineSnapshot("old", SITE);
        final Path first = Path.of("first-root");
        final Path second = Path.of("second-root");

        assertThatThrownBy(() -> snapshot.assertMatches(
                "new",
                ExpectMode.UPDATE,
                List.of(first, second)))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at x/Y.java:7: the source file was not found in "
                        + first.resolve("x").resolve("Y.java") + ", "
                        + second.resolve("x").resolve("Y.java")
                        + "; set the system property aether.expect.sourceRoots to the test source directory");
    }

    @Test
    @DisplayName("update rejects a call site without usable source metadata")
    void updateRejectsUnknownSource() {
        final InlineSnapshot snapshot = new InlineSnapshot(
                "old",
                new CallSite("x.Y", null, -1));

        assertThatThrownBy(() -> snapshot.assertMatches("new", ExpectMode.UPDATE, List.of()))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the inline snapshot at <unknown source>: the calling class x.Y "
                        + "has no usable source file name or line number");
    }

    @Test
    @DisplayName("snapshot construction and matching reject null required values")
    void rejectsNulls() {
        final InlineSnapshot snapshot = new InlineSnapshot("", SITE);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new InlineSnapshot(null, SITE).expected())
                        .withMessage("expected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new InlineSnapshot("", null).expected())
                        .withMessage("callSite"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.assertMatches(null))
                        .withMessage("actual"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.assertMatches(null, ExpectMode.VERIFY, List.of()))
                        .withMessage("actual"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.assertMatches("", null, List.of()))
                        .withMessage("mode"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> snapshot.assertMatches("", ExpectMode.VERIFY, null))
                        .withMessage("sourceRoots"));
    }

    @Test
    @DisplayName("toString escapes content and avoids splitting a surrogate pair at the limit")
    void boundedToString() {
        final String expected = "x".repeat(59) + "😀tail";
        final InlineSnapshot snapshot = new InlineSnapshot(expected, SITE);

        assertThat(snapshot.toString()).isEqualTo(
                "InlineSnapshot[x/Y.java:7, expected=\"" + "x".repeat(59) + "...\"]");
    }
}
