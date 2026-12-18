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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reports a snapshot assertion failure with both values, a unified diff and a navigable location.
 *
 * <p>The complete diff is always available through {@link #diff()}. To keep ordinary assertion output bounded, the
 * inherited message includes at most 1,000 diff lines and states how many additional lines the accessor retains. The
 * supplied values are stored verbatim; snapshot assertion entry points pass their normalized values.
 *
 * <h2>Thread safety</h2>
 * The error's snapshot data is immutable and safe to inspect from any thread after construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnifiedDiff
 */
public final class SnapshotMismatchError extends AssertionError {

    /**
     * Serialization version for the stable assertion-error shape.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Maximum number of complete diff lines embedded in the inherited message.
     */
    static final int MESSAGE_DIFF_LINES = 1_000;

    /**
     * Expected normalized snapshot text supplied by the assertion.
     */
    private final String expected;

    /**
     * Actual normalized snapshot text supplied by the assertion.
     */
    private final String actual;

    /**
     * Complete eagerly computed unified diff.
     */
    private final String diff;

    /**
     * Source or golden-file location associated with the assertion.
     */
    private final String location;

    /**
     * Creates a mismatch with an eagerly computed deterministic unified diff.
     *
     * @param summary concise first line explaining the failed assertion and recovery action
     * @param expected expected text, usually already normalized
     * @param actual actual text, usually already normalized
     * @param location source or golden-file location
     * @throws NullPointerException if any argument is {@code null}
     */
    public SnapshotMismatchError(@NotNull final String summary,
            @NotNull final String expected,
            @NotNull final String actual,
            @NotNull final String location) {
        this(prepare(summary, expected, actual, location));
    }

    /**
     * Initializes all fields from one validated constructor payload.
     *
     * @param inputs validated values and computed diff
     */
    private SnapshotMismatchError(@NotNull final Inputs inputs) {
        super(message(inputs.summary(), inputs.diff()), null);
        this.expected = inputs.expected();
        this.actual = inputs.actual();
        this.diff = inputs.diff();
        this.location = inputs.location();
    }

    /**
     * Returns the expected text exactly as supplied to the constructor.
     *
     * @return expected snapshot text
     */
    @NotNull
    @Contract(pure = true)
    public String expected() {
        return this.expected;
    }

    /**
     * Returns the actual text exactly as supplied to the constructor.
     *
     * @return actual snapshot text
     */
    @NotNull
    @Contract(pure = true)
    public String actual() {
        return this.actual;
    }

    /**
     * Returns the complete unified diff, including lines omitted from the inherited message.
     *
     * @return empty text when the supplied values are equal, otherwise a newline-terminated unified diff
     */
    @NotNull
    @Contract(pure = true)
    public String diff() {
        return this.diff;
    }

    /**
     * Returns the source or golden-file location associated with the failure.
     *
     * @return location text exactly as supplied to the constructor
     */
    @NotNull
    @Contract(pure = true)
    public String location() {
        return this.location;
    }

    /**
     * Validates constructor arguments before computing the diff.
     *
     * @param summary failure summary
     * @param expected expected text
     * @param actual actual text
     * @param location failure location
     * @return validated constructor payload
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    private static Inputs prepare(@NotNull final String summary,
            @NotNull final String expected,
            @NotNull final String actual,
            @NotNull final String location) {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(location, "location");
        return new Inputs(summary, expected, actual, location, UnifiedDiff.unified(expected, actual));
    }

    /**
     * Builds the bounded inherited message while retaining the complete diff separately.
     *
     * @param summary failure summary
     * @param diff complete diff
     * @return bounded assertion message
     */
    @NotNull
    private static String message(@NotNull final String summary, @NotNull final String diff) {
        if (diff.isEmpty()) {
            return summary;
        }
        int lines = 0;
        int thousandthEnd = -1;
        for (int index = 0; index < diff.length(); index++) {
            if (diff.charAt(index) == '\n') {
                lines++;
                if (lines == MESSAGE_DIFF_LINES) {
                    thousandthEnd = index;
                }
            }
        }
        if (lines <= MESSAGE_DIFF_LINES) {
            return summary + '\n' + diff.substring(0, diff.length() - 1);
        }
        return summary + '\n' + diff.substring(0, thousandthEnd)
                + "\n... " + (lines - MESSAGE_DIFF_LINES)
                + " more diff lines; see SnapshotMismatchError.diff()";
    }

    /**
     * Carries validated constructor values through the mandatory superclass call.
     *
     * @param summary failure summary
     * @param expected expected text
     * @param actual actual text
     * @param location failure location
     * @param diff complete computed diff
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Inputs(@NotNull String summary,
            @NotNull String expected,
            @NotNull String actual,
            @NotNull String location,
            @NotNull String diff) {

        /**
         * Validates every payload component.
         *
         * @throws NullPointerException if any component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Inputs {
            Objects.requireNonNull(summary, "summary");
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(actual, "actual");
            Objects.requireNonNull(location, "location");
            Objects.requireNonNull(diff, "diff");
        }
    }
}
