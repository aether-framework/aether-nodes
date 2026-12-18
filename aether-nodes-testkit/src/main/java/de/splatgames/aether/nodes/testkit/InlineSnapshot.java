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

import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import de.splatgames.aether.nodes.testkit.internal.CallSite;
import de.splatgames.aether.nodes.testkit.internal.Normalization;
import de.splatgames.aether.nodes.testkit.internal.PatchSession;
import de.splatgames.aether.nodes.testkit.internal.VisibleText;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Compares one actual string with expected text embedded directly in Java source.
 *
 * <p>Both values gain one final line feed when non-empty and unterminated; no spaces, tabs, blank lines, carriage
 * returns or other characters are normalized. Verify and strict modes throw a {@link SnapshotMismatchError} on a
 * mismatch. Update mode finds the captured source literal, verifies that it still evaluates to the running expected
 * value, and replaces it with a safely escaped text block or the empty ordinary literal.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inline :
 * expect("""
 *         FILE@0..5
 *         """).assertMatches(dump);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Repeated assertions</h2>
 * An assertion object may be used any number of times. Updating one source literal twice with the same normalized value
 * is a no-op; a second different value fails so test order cannot silently select the checked-in expectation.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. Matching is thread-safe, and update sessions serialize changes to each source file within
 * one JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Expect#expect(String)
 * @see SnapshotMismatchError
 */
public final class InlineSnapshot {

    /**
     * Raw expected text exactly as supplied by the caller.
     */
    private final String expected;

    /**
     * Captured location used in failures and source lookup.
     */
    private final CallSite callSite;

    /**
     * Normalized values asserted in update mode per compiled literal, retained to reject contradictory assertions.
     */
    private static final ConcurrentHashMap<UpdateKey, String> UPDATED = new ConcurrentHashMap<>();

    /**
     * Creates an assertion bound to a captured call site.
     *
     * @param expected raw expected text
     * @param callSite captured direct caller
     * @throws NullPointerException if {@code expected} or {@code callSite} is {@code null}
     */
    InlineSnapshot(@NotNull final String expected, @NotNull final CallSite callSite) {
        this.expected = Objects.requireNonNull(expected, "expected");
        this.callSite = Objects.requireNonNull(callSite, "callSite");
    }

    /**
     * Compares actual text using the process-wide mode and configured source roots.
     *
     * <p>An equal normalized value performs no file-system I/O in every mode. Update mode records that value so a later
     * contradictory assertion for the same literal fails. Mismatch updates may rewrite the Java source file and may
     * therefore block on file-system access.
     *
     * @param actual actual text to normalize and compare
     * @throws NullPointerException if {@code actual} is {@code null}
     * @throws SnapshotMismatchError if normalized texts differ and the current mode does not rewrite mismatches
     * @throws IllegalStateException if expectation-mode configuration is invalid
     * @throws AssertionError if update cannot locate or safely rewrite the one source literal
     * @throws UncheckedIOException if reading or writing the source file fails
     */
    @Blocking
    public void assertMatches(@NotNull final String actual) {
        Objects.requireNonNull(actual, "actual");
        this.assertMatches(actual, ExpectMode.current(), BaseDirectory.sourceRootCandidates());
    }

    /**
     * Returns the raw expected text before normalization.
     *
     * @return text supplied to {@link Expect#expect(String)}
     */
    @NotNull
    @Contract(pure = true)
    public String expected() {
        return this.expected;
    }

    /**
     * Renders a bounded source location and visible prefix of the raw expected text.
     *
     * <p>At most 60 UTF-16 units are included. Truncation backs off before splitting a surrogate pair and appends an
     * ellipsis.
     *
     * @return bounded assertion rendering
     */
    @Override
    @NotNull
    public String toString() {
        final boolean truncated = this.expected.length() > 60;
        int end = truncated ? 60 : this.expected.length();
        if (truncated && this.expected.charAt(59) >= Character.MIN_HIGH_SURROGATE
                && this.expected.charAt(59) <= Character.MAX_HIGH_SURROGATE) {
            end = 59;
        }
        final String prefix = VisibleText.escape(this.expected.substring(0, end));
        return "InlineSnapshot[" + this.callSite.location() + ", expected=\"" + prefix
                + (truncated ? "...\"]" : "\"]");
    }

    /**
     * Compares using explicit update policy and source roots for deterministic runner integration and tests.
     *
     * @param actual actual text
     * @param mode mode controlling mismatch writes
     * @param sourceRoots ordered Java source roots
     * @throws NullPointerException if any argument is {@code null}
     * @throws SnapshotMismatchError if normalized texts differ and {@code mode} does not rewrite mismatches
     * @throws AssertionError if update cannot locate or safely rewrite the source literal
     * @throws UncheckedIOException if reading or writing the source file fails
     */
    @Blocking
    void assertMatches(@NotNull final String actual,
            @NotNull final ExpectMode mode,
            @NotNull final List<Path> sourceRoots) {
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(sourceRoots, "sourceRoots");
        final String normalizedExpected = Normalization.snapshot(this.expected);
        final String normalizedActual = Normalization.snapshot(actual);
        if (mode.rewritesMismatches()) {
            final UpdateKey key = new UpdateKey(this.callSite, normalizedExpected);
            final String previous = UPDATED.putIfAbsent(key, normalizedActual);
            if (previous != null) {
                if (!previous.equals(normalizedActual)) {
                    throw new AssertionError("cannot update the inline snapshot at " + this.callSite.location()
                            + ": the expectation was updated twice with different values");
                }
                return;
            }
            if (normalizedExpected.equals(normalizedActual)) {
                return;
            }
            try {
                final Path file = PatchSession.findSource(this.callSite, sourceRoots);
                PatchSession.of(file).update(this.callSite, this.expected, normalizedActual);
            } catch (final UncheckedIOException | AssertionError exception) {
                UPDATED.remove(key, normalizedActual);
                throw exception;
            }
            return;
        }
        if (normalizedExpected.equals(normalizedActual)) {
            return;
        }
        final String summary = mode == ExpectMode.STRICT
                ? "inline snapshot mismatch at " + this.callSite.location()
                + "; strict mode never rewrites expectations"
                : "inline snapshot mismatch at " + this.callSite.location()
                + "; run the tests with -Daether.expect=update or AETHER_EXPECT=update "
                + "to rewrite the expected literal";
        throw new SnapshotMismatchError(
                summary,
                normalizedExpected,
                normalizedActual,
                this.callSite.location());
    }

    /**
     * Identifies the compiled literal whose update-mode assertions share one normalized value.
     *
     * @param callSite captured source location of the literal
     * @param expected normalized value compiled from the literal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record UpdateKey(@NotNull CallSite callSite, @NotNull String expected) {

        /**
         * Validates the identity components retained by the update registry.
         *
         * @throws NullPointerException if {@code callSite} or {@code expected} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private UpdateKey {
            Objects.requireNonNull(callSite, "callSite");
            Objects.requireNonNull(expected, "expected");
        }
    }
}
