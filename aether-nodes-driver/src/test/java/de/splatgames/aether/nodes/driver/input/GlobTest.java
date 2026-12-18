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

package de.splatgames.aether.nodes.driver.input;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded glob compilation and anchored code-point matching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GlobTest {

    @Test
    @DisplayName("double stars match complete segments including zero segments")
    void matchesDoubleStars() {
        assertAll(
                () -> assertThat(glob("**/*.java").matches("Foo.java")).isTrue(),
                () -> assertThat(glob("**/*.java").matches("src/a/Foo.java")).isTrue(),
                () -> assertThat(glob("src/**/*.java").matches("src/Foo.java")).isTrue(),
                () -> assertThat(glob("src/**/*.java").matches("Foo.java")).isFalse(),
                () -> assertThat(glob("src/**").matches("src")).isTrue(),
                () -> assertThat(glob("src/**").matches("src/a/b")).isTrue(),
                () -> assertThat(glob("src/**").matches("srcx")).isFalse(),
                () -> assertThat(glob("a/**/b").matches("a/b")).isTrue(),
                () -> assertThat(glob("a/**/b").matches("a/x/y/b")).isTrue());
    }

    @Test
    @DisplayName("ordinary patterns are anchored and stars stay within a segment")
    void matchesAnchoredSegments() {
        assertAll(
                () -> assertThat(glob("*.java").matches("src/Foo.java")).isFalse(),
                () -> assertThat(glob("*.java").matches("Foo.java")).isTrue(),
                () -> assertThat(glob("**.java").matches("src/Foo.java")).isFalse(),
                () -> assertThat(glob("**.java").matches("Foo.java")).isTrue(),
                () -> assertThat(glob("*").matches("a/b")).isFalse());
    }

    @Test
    @DisplayName("brace alternatives expand left to right across segments")
    void matchesBraceAlternatives() {
        assertAll(
                () -> assertThat(glob("{a,{b,c}}").matches("c")).isTrue(),
                () -> assertThat(glob("{a,{b,c}}").matches("d")).isFalse(),
                () -> assertThat(glob("src/{,gen/}**/*.x").matches("src/a.x")).isTrue(),
                () -> assertThat(glob("src/{,gen/}**/*.x").matches("src/gen/a/b.x")).isTrue(),
                () -> assertThat(glob("{a/b,c}").matches("a/b")).isTrue());
    }

    @Test
    @DisplayName("default wildcard matching omits leading-dot segments unless a literal dot is present")
    void handlesDotfiles() {
        final GlobOptions dotfiles = new GlobOptions(false, true);
        assertAll(
                () -> assertThat(glob("*").matches(".hidden")).isFalse(),
                () -> assertThat(glob("*", dotfiles).matches(".hidden")).isTrue(),
                () -> assertThat(glob(".*").matches(".hidden")).isTrue(),
                () -> assertThat(glob("**/*.java").matches(".git/Foo.java")).isFalse(),
                () -> assertThat(glob("**/*.java", dotfiles).matches(".git/Foo.java")).isTrue(),
                () -> assertThat(glob(".github/**").matches(".github/x.yml")).isTrue(),
                () -> assertThat(glob("a/**/b").matches("a/.x/b")).isFalse());
    }

    @Test
    @DisplayName("case-insensitive options apply simple folding to literals and classes")
    void handlesCaseInsensitiveMatching() {
        final GlobOptions insensitive = new GlobOptions(true, false);
        assertAll(
                () -> assertThat(glob("*.JAVA").matches("Foo.java")).isFalse(),
                () -> assertThat(glob("*.JAVA", insensitive).matches("Foo.java")).isTrue(),
                () -> assertThat(glob("[A-C]x", insensitive).matches("bx")).isTrue(),
                () -> assertThat(glob("[a-c]x").matches("bx")).isTrue(),
                () -> assertThat(glob("[!a-c]x").matches("bx")).isFalse(),
                () -> assertThat(glob("[!a-c]x").matches("dx")).isTrue());
    }

    @Test
    @DisplayName("escapes and character classes retain literal metacharacters")
    void matchesEscapesAndClasses() {
        assertAll(
                () -> assertThat(glob("[]]").matches("]")).isTrue(),
                () -> assertThat(glob("[!]]").matches("a")).isTrue(),
                () -> assertThat(glob("[!]]").matches("]")).isFalse(),
                () -> assertThat(glob("[a-]").matches("-")).isTrue(),
                () -> assertThat(glob("a\\*b").matches("a*b")).isTrue(),
                () -> assertThat(glob("a\\*b").matches("axb")).isFalse());
    }

    @Test
    @DisplayName("question marks and classes consume Unicode code points rather than UTF-16 units")
    void matchesCodePoints() {
        assertAll(
                () -> assertThat(glob("?").matches("é")).isTrue(),
                () -> assertThat(glob("?").matches("𝄞")).isTrue(),
                () -> assertThat(glob("??").matches("𝄞")).isFalse(),
                () -> assertThat(glob("[𝄞-𝄠]").matches("𝄟")).isTrue());
    }

    @Test
    @DisplayName("basic validation reasons are stable and compilation never throws for pattern text")
    void reportsBasicValidationReasons() {
        assertAll(
                () -> assertProblem("", "the pattern is empty"),
                () -> assertProblem("a".repeat(4_097), "the pattern is longer than 4096 characters"),
                () -> assertProblem("a\0b", "the pattern contains NUL"),
                () -> assertProblem("a\uD800", "the pattern contains an unpaired surrogate"),
                () -> assertProblem("a\\", "the pattern ends with a backslash"),
                () -> assertProblem("a\\/b", "a slash cannot be escaped"));
    }

    @Test
    @DisplayName("brace validation reasons are stable at every configured limit")
    void reportsBraceValidationReasons() {
        final String depthEight = "{".repeat(8) + "a" + "}".repeat(8);
        final String depthNine = "{".repeat(9) + "a" + "}".repeat(9);
        final String alternatives1024 = "{a,b}".repeat(10);
        final String alternatives2048 = "{a,b}".repeat(11);
        assertAll(
                () -> assertThat(Glob.compile(depthEight).isValid()).isTrue(),
                () -> assertProblem(depthNine, "braces are nested deeper than 8"),
                () -> assertProblem("{a", "a brace is not closed"),
                () -> assertProblem("a}", "a closing brace has no opening brace"),
                () -> assertThat(Glob.compile(alternatives1024).isValid()).isTrue(),
                () -> assertProblem(alternatives2048, "the pattern expands to more than 1024 alternatives"));
    }

    @Test
    @DisplayName("alternative and character-class validation reasons are stable")
    void reportsSegmentValidationReasons() {
        assertAll(
                () -> assertProblem("/a", "alternative /a is absolute"),
                () -> assertProblem("a//b", "alternative a//b has an empty segment"),
                () -> assertProblem("a/", "alternative a/ has an empty segment"),
                () -> assertProblem("a/./b", "alternative a/./b has a . or .. segment"),
                () -> assertProblem("[a/b]", "a character class cannot contain a slash"),
                () -> assertProblem("[a", "a character class is not closed"),
                () -> assertProblem("[z-a]", "the range z-a is reversed"));
    }

    @Test
    @DisplayName("pattern length accepts the limit and rejects one UTF-16 unit beyond it")
    void enforcesPatternLength() {
        assertAll(
                () -> assertThat(Glob.compile("a".repeat(4_096)).isValid()).isTrue(),
                () -> assertProblem("a".repeat(4_097), "the pattern is longer than 4096 characters"));
    }

    @Test
    @DisplayName("invalid relative paths never match")
    void rejectsInvalidPaths() {
        final Glob all = glob("**");
        assertAll(
                () -> assertThat(all.matches("a//b")).isFalse(),
                () -> assertThat(all.matches("../a")).isFalse(),
                () -> assertThat(all.matches("/a")).isFalse(),
                () -> assertThat(all.matches("a\\b")).isFalse());
    }

    @Test
    @DisplayName("compiled globs have value equality, deterministic hashes, and bounded text")
    void implementsValueSemantics() {
        final Glob first = glob("*.java");
        final Glob same = glob("*.java");
        final Glob different = glob("*.java", new GlobOptions(true, false));
        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(first.pattern()).isEqualTo("*.java"),
                () -> assertThat(first.options()).isEqualTo(GlobOptions.defaults()),
                () -> assertThat(first.toString()).isEqualTo("*.java"));
    }

    @Test
    @DisplayName("the convenience compiler uses default options")
    void usesDefaultOptions() {
        assertThat(Glob.compile("*.java")).isEqualTo(Glob.compile("*.java", GlobOptions.defaults()));
    }

    @Test
    @DisplayName("compile and matches reject null parameters")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Glob.compile(null))
                        .withMessage("pattern"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Glob.compile("*", null))
                        .withMessage("options"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> glob("*").matches(null))
                        .withMessage("relativePath"));
    }

    @Test
    @Timeout(60)
    @DisplayName("long literal suffix compilation scales with expanded output length")
    void compilesExpandedLongLiteralSuffixLinearly() {
        final String prefix = "{a,b}".repeat(10);
        final String smaller = prefix + "x".repeat(1_011);
        final String larger = prefix + "x".repeat(4_046);
        compileValid(smaller, 1);
        compileValid(larger, 1);

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> compileValid(smaller, 3)));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> compileValid(larger, 3)));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertThat(largerWork)
                .as("CPU work for four times as much literal expansion output")
                .isLessThan(smallerWork * 9L);
    }

    @Test
    @Timeout(60)
    @DisplayName("double-star matching scales with path segment count")
    void avoidsExponentialSegmentMatching() {
        final Glob glob = glob("**/**/**/**/**/**/**/**/**/**/x");
        final String smaller = "a/".repeat(499) + "y";
        final String larger = "a/".repeat(1_999) + "y";
        matchFalse(glob, smaller, 5);
        matchFalse(glob, larger, 5);

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> matchFalse(glob, smaller, 20)));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> matchFalse(glob, larger, 20)));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertThat(largerWork)
                .as("CPU work for four times as many path segments")
                .isLessThan(smallerWork * 9L);
    }

    @Test
    @Timeout(60)
    @DisplayName("ordinary-star matching scales with input length")
    void avoidsExponentialStarMatching() {
        final Glob glob = glob("*a*a*a*a*a*a*a*a*b");
        final String smaller = "a".repeat(1_000);
        final String larger = "a".repeat(4_000);
        matchFalse(glob, smaller, 20);
        matchFalse(glob, larger, 20);

        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> matchFalse(glob, smaller, 300)));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> matchFalse(glob, larger, 300)));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertThat(largerWork)
                .as("CPU work for four times as many candidate characters")
                .isLessThan(smallerWork * 9L);
    }

    /**
     * Compiles one fixture repeatedly and rejects an unexpected diagnostic.
     *
     * @param pattern valid fixture pattern
     * @param repetitions invocation count
     * @throws AssertionError if compilation rejects the pattern
     */
    private static void compileValid(@NotNull final String pattern, final int repetitions) {
        for (int index = 0; index < repetitions; index++) {
            if (!Glob.compile(pattern).isValid()) {
                throw new AssertionError("valid glob fixture was rejected");
            }
        }
    }

    /**
     * Repeats one expected-false match so CPU work is large enough to compare.
     *
     * @param glob compiled fixture
     * @param path non-matching path
     * @param repetitions invocation count
     * @throws AssertionError if the path unexpectedly matches
     */
    private static void matchFalse(@NotNull final Glob glob,
            @NotNull final String path,
            final int repetitions) {
        for (int index = 0; index < repetitions; index++) {
            if (glob.matches(path)) {
                throw new AssertionError("non-matching glob fixture matched");
            }
        }
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }

    /**
     * Compiles one valid glob for matching assertions.
     *
     * @param pattern valid pattern text
     * @return compiled glob
     */
    @NotNull
    private static Glob glob(@NotNull final String pattern) {
        return glob(pattern, GlobOptions.defaults());
    }

    /**
     * Compiles one valid glob with explicit options for matching assertions.
     *
     * @param pattern valid pattern text
     * @param options matching options
     * @return compiled glob
     */
    @NotNull
    private static Glob glob(@NotNull final String pattern, @NotNull final GlobOptions options) {
        final GlobResult result = Glob.compile(pattern, options);
        assertThat(result.problem()).isNull();
        return Objects.requireNonNull(result.glob(), "glob");
    }

    /**
     * Asserts the complete stable invalid-pattern diagnostic message.
     *
     * @param pattern rejected pattern
     * @param reason expected reason text
     */
    private static void assertProblem(@NotNull final String pattern, @NotNull final String reason) {
        final GlobResult result = Glob.compile(pattern);
        assertAll(
                () -> assertThat(result.isValid()).isFalse(),
                () -> assertThat(result.glob()).isNull(),
                () -> assertThat(result.problem()).isNotNull(),
                () -> assertThat(result.problem().code().id()).isEqualTo("AN0822"),
                () -> assertThat(result.problem().message().toPlainString())
                        .isEqualTo("invalid glob `" + pattern + "`: " + reason));
    }
}
