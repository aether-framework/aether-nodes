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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import de.splatgames.aether.nodes.testkit.SnapshotMismatchError;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies enum reflection, lock-file mode integration and V14/V15 hard failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeSpaceVerifierAssertValidTest {

    @Test
    @DisplayName("assertValid accepts a valid enum and reports every broken-enum problem")
    void verifiesEnumsWithoutLockFiles() {
        assertAll(
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(SampleCodes.class)),
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(EmptyCodes.class)),
                () -> assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(BrokenCodes.class))
                        .isInstanceOf(AssertionError.class)
                        .hasMessage("code space ZB of " + BrokenCodes.class.getName() + " has 1 problem:\n"
                                + "V4 ZB0001: summary is blank"));
    }

    @Test
    @DisplayName("verify mode creates a missing lock file and passes on the second call")
    void verifyCreatesMissingThenPasses(@TempDir @NotNull final Path temporary) throws IOException {
        final Path relative = Path.of("nested/sample.codes");
        final Path resolved = temporary.resolve(relative);

        final SnapshotMismatchError error = catchThrowableOfType(
                SnapshotMismatchError.class,
                () -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, relative, ExpectMode.VERIFY, temporary));

        assertAll(
                () -> assertThat(error.getMessage()).startsWith(
                        "golden file created: " + resolved + "; review it and run the test again\n"),
                () -> assertThat(error.location()).isEqualTo(resolved.toString()),
                () -> assertThat(Files.readString(resolved, StandardCharsets.UTF_8))
                        .isEqualTo("ZZ0001\tactive\nZZ0002\tactive\n"),
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, relative, ExpectMode.VERIFY, temporary)));
    }

    @Test
    @DisplayName("verify mode creates an empty enum's zero-byte lock file and then passes")
    void verifyCreatesEmptyLockFile(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("empty.codes");

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                EmptyCodes.class, file, ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file created: " + file);

        assertAll(
                () -> assertThat(Files.size(file)).isZero(),
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        EmptyCodes.class, file, ExpectMode.VERIFY, temporary)));
    }

    @Test
    @DisplayName("update creates a missing lock file without failing")
    void updateCreatesMissing(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("sample.codes");

        CodeSpaceVerifier.assertValid(SampleCodes.class, file, ExpectMode.UPDATE, temporary);

        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .isEqualTo("ZZ0001\tactive\nZZ0002\tactive\n");
    }

    @Test
    @DisplayName("strict reports a missing lock file without creating it")
    void strictNeverCreatesMissing(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("strict/sample.codes");

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                SampleCodes.class, file, ExpectMode.STRICT, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageStartingWith("golden file missing: " + file + "; strict mode never creates golden files");
        assertThat(file.getParent()).doesNotExist();
    }

    @Test
    @DisplayName("verify reports an added id without rewriting and update inserts it in order")
    void handlesAddedCode(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("sample.codes");
        Files.writeString(file, "ZZ0001\tactive\n", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                SampleCodes.class, file, ExpectMode.VERIFY, temporary))
                .isInstanceOf(SnapshotMismatchError.class)
                .hasMessageContaining("+ZZ0002\tactive");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("ZZ0001\tactive\n");

        CodeSpaceVerifier.assertValid(SampleCodes.class, file, ExpectMode.UPDATE, temporary);
        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .isEqualTo("ZZ0001\tactive\nZZ0002\tactive\n");
    }

    @Test
    @DisplayName("update permits an active reservation to become retired")
    void updatesRetirement(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("retired.codes");
        Files.writeString(file, "ZR0001\tactive\nZR0002\tactive\n", StandardCharsets.UTF_8);

        CodeSpaceVerifier.assertValid(RetiredCodes.class, file, ExpectMode.UPDATE, temporary);

        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .isEqualTo("ZR0001\tactive\nZR0002\tretired\n");
    }

    @Test
    @DisplayName("V15 rejects reactivation without rewriting in every mode")
    void rejectsReactivationInEveryMode(@TempDir @NotNull final Path temporary) throws IOException {
        for (final ExpectMode mode : ExpectMode.values()) {
            final Path file = temporary.resolve(mode + "-reactivation.codes");
            final String original = "ZR0001\tretired\nZR0002\tretired\n";
            Files.writeString(file, original, StandardCharsets.UTF_8);

            assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                    RetiredCodes.class, file, mode, temporary))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("code space ZR of " + RetiredCodes.class.getName() + " has 1 problem:\n"
                            + "V15 ZR0001: the lock file records it as retired, but the code is active again; "
                            + "a retired code is never re-activated");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(original);
        }
    }

    @Test
    @DisplayName("V14 rejects a removed id without rewriting in every mode")
    void rejectsRemovedCodeInEveryMode(@TempDir @NotNull final Path temporary) throws IOException {
        for (final ExpectMode mode : ExpectMode.values()) {
            final Path file = temporary.resolve(mode + "-removed.codes");
            final String original = "ZZ0001\tactive\nZZ0002\tactive\nZZ9999\tactive\n";
            Files.writeString(file, original, StandardCharsets.UTF_8);

            assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                    SampleCodes.class, file, mode, temporary))
                    .isInstanceOf(AssertionError.class)
                    .hasMessage("code space ZZ of " + SampleCodes.class.getName() + " has 1 problem:\n"
                            + "V14 ZZ9999: listed in the lock file but no longer declared by the enum; "
                            + "codes are never removed or reused");
            assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(original);
        }
    }

    @Test
    @DisplayName("declaration and lock-file problems are combined in numeric rule order without rewriting")
    void combinesRuleAndLockProblems(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("broken.codes");
        final String original = "ZB9999\tactive\n";
        Files.writeString(file, original, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                BrokenCodes.class, file, ExpectMode.UPDATE, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessage("code space ZB of " + BrokenCodes.class.getName() + " has 2 problems:\n"
                        + "V4 ZB0001: summary is blank\n"
                        + "V14 ZB9999: listed in the lock file but no longer declared by the enum; "
                        + "codes are never removed or reused");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(original);
    }

    @Test
    @DisplayName("malformed duplicate and conflict lock-file lines fail without rewriting")
    void rejectsMalformedLockFiles(@TempDir @NotNull final Path temporary) throws IOException {
        assertMalformedFile(temporary, "space.codes", "ZZ0001 active\n");
        assertMalformedFile(
                temporary,
                "duplicate.codes",
                "ZZ0001\tactive\nZZ0001\tactive\nZZ0002\tactive\n");
        assertMalformedFile(temporary, "conflict.codes", "<<<<<<< HEAD\n");
    }

    @Test
    @DisplayName("CRLF lock files pass verify mode without being rewritten")
    void acceptsCrLfCheckout(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("sample.codes");
        final String original = "ZZ0001\tactive\r\nZZ0002\tactive\r\n";
        Files.writeString(file, original, StandardCharsets.UTF_8);

        CodeSpaceVerifier.assertValid(SampleCodes.class, file, ExpectMode.VERIFY, temporary);

        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(original);
    }

    @Test
    @DisplayName("a missing final LF passes verify mode and update mode adds it")
    void handlesMissingFinalLf(@TempDir @NotNull final Path temporary) throws IOException {
        final String original = "ZZ0001\tactive\nZZ0002\tactive";
        final Path verifyFile = temporary.resolve("verify-missing-lf.codes");
        final Path updateFile = temporary.resolve("update-missing-lf.codes");
        final Path strictFile = temporary.resolve("strict-missing-lf.codes");
        Files.writeString(verifyFile, original, StandardCharsets.UTF_8);
        Files.writeString(updateFile, original, StandardCharsets.UTF_8);
        Files.writeString(strictFile, original, StandardCharsets.UTF_8);

        CodeSpaceVerifier.assertValid(SampleCodes.class, verifyFile, ExpectMode.VERIFY, temporary);
        CodeSpaceVerifier.assertValid(SampleCodes.class, updateFile, ExpectMode.UPDATE, temporary);
        CodeSpaceVerifier.assertValid(SampleCodes.class, strictFile, ExpectMode.STRICT, temporary);

        assertAll(
                () -> assertThat(Files.readString(verifyFile, StandardCharsets.UTF_8)).isEqualTo(original),
                () -> assertThat(Files.readString(updateFile, StandardCharsets.UTF_8))
                        .isEqualTo("ZZ0001\tactive\nZZ0002\tactive\n"),
                () -> assertThat(Files.readString(strictFile, StandardCharsets.UTF_8)).isEqualTo(original));
    }

    @Test
    @DisplayName("malformed lock-file lines are reported in numeric line order")
    void ordersMalformedLockFileLinesNumerically(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("ordered-malformed.codes");
        Files.writeString(file, """
                one
                two
                three
                four
                five
                six
                seven
                eight
                nine
                ten
                eleven
                twelve
                """, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                SampleCodes.class, file, ExpectMode.VERIFY, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("""
                        V14 line 1: malformed lock-file line: "one"
                        V14 line 2: malformed lock-file line: "two"
                        V14 line 3: malformed lock-file line: "three"
                        V14 line 4: malformed lock-file line: "four"
                        V14 line 5: malformed lock-file line: "five"
                        V14 line 6: malformed lock-file line: "six"
                        V14 line 7: malformed lock-file line: "seven"
                        V14 line 8: malformed lock-file line: "eight"
                        V14 line 9: malformed lock-file line: "nine"
                        V14 line 10: malformed lock-file line: "ten"
                        V14 line 11: malformed lock-file line: "eleven"
                        V14 line 12: malformed lock-file line: "twelve""".strip());
    }

    @Test
    @DisplayName("absolute and relative paths resolve exactly once against the supplied base")
    void resolvesPaths(@TempDir @NotNull final Path temporary) throws IOException {
        final Path relative = Path.of("locks/../locks/sample.codes");
        final Path relativeResolved = temporary.resolve("locks/sample.codes");
        Files.createDirectories(relativeResolved.getParent());
        Files.writeString(relativeResolved, "ZZ0001\tactive\nZZ0002\tactive\n", StandardCharsets.UTF_8);
        final Path absolute = temporary.resolve("absolute.codes");
        Files.writeString(absolute, "ZZ0001\tactive\nZZ0002\tactive\n", StandardCharsets.UTF_8);

        assertAll(
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, relative, ExpectMode.VERIFY, temporary)),
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, absolute, ExpectMode.VERIFY, temporary.resolve("ignored"))));
    }

    @Test
    @DisplayName("a directory path is diagnosed by the golden-file layer")
    void rejectsDirectory(@TempDir @NotNull final Path temporary) throws IOException {
        final Path directory = Files.createDirectory(temporary.resolve("lock-directory"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, directory, ExpectMode.VERIFY, temporary))
                .withMessage("golden file " + directory + " is a directory");
    }

    @Test
    @DisplayName("raw reflective calls reject non-enum and non-diagnostic enum classes")
    void rejectsRawReflectiveMisuse(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("raw.codes");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> assertRaw(String.class, file, temporary))
                        .withMessage("not an enum class: java.lang.String"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> assertRaw(Severity.class, file, temporary))
                        .withMessage("not a diagnostic code enum: " + Severity.class.getName()));
    }

    @Test
    @DisplayName("allowed ranges are forwarded to lock-file assertions")
    void forwardsAllowedRanges(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("range.codes");
        Files.writeString(file, "ZG0150\tactive\n", StandardCharsets.UTF_8);

        assertAll(
                () -> assertThatNoException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        RangeCodes.class,
                        file,
                        ExpectMode.VERIFY,
                        temporary,
                        new CodeRange(100, 199, "inside"))),
                () -> assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                        RangeCodes.class,
                        file,
                        ExpectMode.VERIFY,
                        temporary,
                        new CodeRange(200, 299, "outside")))
                        .isInstanceOf(AssertionError.class)
                        .hasMessageContaining("V5 ZG0150: number 150 is outside the allowed ranges [200-299]"));
    }

    @Test
    @DisplayName("two different update values for one valid lock path are rejected")
    void rejectsContradictoryUpdates(@TempDir @NotNull final Path temporary) throws IOException {
        final Path file = temporary.resolve("shared.codes");

        CodeSpaceVerifier.assertValid(ActiveStateCodes.class, file, ExpectMode.UPDATE, temporary);

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                RetiredCodes.class, file, ExpectMode.UPDATE, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessage("cannot update the golden file " + file
                        + ": it was updated twice with different values");
        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .isEqualTo("ZR0001\tactive\nZR0002\tactive\n");
    }

    @Test
    @DisplayName("the explicit lock-file overload rejects null arguments and ranges")
    void rejectsNulls(@TempDir @NotNull final Path temporary) {
        final Path file = temporary.resolve("null.codes");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        null, file, ExpectMode.VERIFY, temporary)).withMessage("codeEnum"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, null, ExpectMode.VERIFY, temporary)).withMessage("lockFile"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, file, null, temporary)).withMessage("mode"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class, file, ExpectMode.VERIFY, null)).withMessage("baseDirectory"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class,
                        file,
                        ExpectMode.VERIFY,
                        temporary,
                        (CodeRange[]) null)).withMessage("allowedRanges"),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpaceVerifier.assertValid(
                        SampleCodes.class,
                        file,
                        ExpectMode.VERIFY,
                        temporary,
                        new CodeRange[]{null})));
    }

    /**
     * Writes one malformed fixture and proves update mode leaves its bytes untouched.
     *
     * @param temporary temporary base directory
     * @param name unique file name
     * @param content malformed lock-file text
     * @throws IOException if fixture setup or verification cannot read the file
     */
    private static void assertMalformedFile(@NotNull final Path temporary,
            @NotNull final String name,
            @NotNull final String content) throws IOException {
        final Path file = temporary.resolve(name);
        Files.writeString(file, content, StandardCharsets.UTF_8);

        assertThatThrownBy(() -> CodeSpaceVerifier.assertValid(
                SampleCodes.class, file, ExpectMode.UPDATE, temporary))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("V14 ");
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo(content);
    }

    /**
     * Bypasses the generic bound to exercise reflective misuse handling.
     *
     * @param rawClass raw caller-supplied class
     * @param file lock-file path
     * @param base base directory
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void assertRaw(@NotNull final Class rawClass,
            @NotNull final Path file,
            @NotNull final Path base) {
        CodeSpaceVerifier.assertValid(rawClass, file, ExpectMode.VERIFY, base);
    }

    /**
     * Supplies one declaration with a blank summary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BrokenCodes implements DiagnosticCode {

        /**
         * Broken declaration.
         */
        BROKEN;

        /**
         * Shared owning space.
         */
        private static final CodeSpace SPACE = CodeSpace.numeric("ZB").build();

        /**
         * Returns the stable id.
         *
         * @return {@code ZB0001}
         */
        @NotNull
        @Override
        public String id() {
            return "ZB0001";
        }

        /**
         * Returns the shared space.
         *
         * @return broken-fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns error severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the deliberate blank summary.
         *
         * @return one space
         */
        @NotNull
        @Override
        public String summary() {
            return " ";
        }

        /**
         * Returns the stable id.
         *
         * @return {@code ZB0001}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Supplies one declaration inside selectable allowed ranges.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum RangeCodes implements DiagnosticCode {

        /**
         * In-range declaration.
         */
        VALUE;

        /**
         * Shared owning space.
         */
        private static final CodeSpace SPACE = CodeSpace.numeric("ZG").build();

        /**
         * Returns the stable id.
         *
         * @return {@code ZG0150}
         */
        @NotNull
        @Override
        public String id() {
            return "ZG0150";
        }

        /**
         * Returns the shared space.
         *
         * @return range-fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns informational severity.
         *
         * @return {@link Severity#INFO}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.INFO;
        }

        /**
         * Returns a valid summary.
         *
         * @return {@code range value}
         */
        @NotNull
        @Override
        public String summary() {
            return "range value";
        }

        /**
         * Returns the stable id.
         *
         * @return {@code ZG0150}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Mirrors the retirement fixture ids while keeping every declaration active.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ActiveStateCodes implements DiagnosticCode {

        /**
         * First active id.
         */
        FIRST("ZR0001"),

        /**
         * Second active id.
         */
        SECOND("ZR0002");

        /**
         * Shared same-key space used only by the active-state constants.
         */
        private static final CodeSpace SPACE = CodeSpace.numeric("ZR").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Creates one active declaration.
         *
         * @param id wire id
         */
        ActiveStateCodes(@NotNull final String id) {
            this.id = id;
        }

        /**
         * Returns the stable id.
         *
         * @return configured id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the shared space.
         *
         * @return active-state space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns error severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns a valid summary.
         *
         * @return {@code active state}
         */
        @NotNull
        @Override
        public String summary() {
            return "active state";
        }

        /**
         * Returns the stable id.
         *
         * @return configured id
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }
}
