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

import de.splatgames.aether.nodes.testkit.internal.ModeResolver;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Selects whether snapshot assertions verify, update or prohibit writes.
 *
 * <p>The current mode is resolved lazily once for the JVM from system property {@code aether.expect} and environment
 * variable {@code AETHER_EXPECT}. Values are {@code verify}, {@code update} and {@code strict}, ignoring surrounding
 * whitespace and case. An invalid non-blank value is an error even when the other source would take precedence. Strict
 * from either source wins; otherwise the property wins over the environment. With neither source set, the mode is
 * {@link #VERIFY}. For example, {@code mvn verify -Daether.expect=update} enables updating.
 *
 * <table class="striped">
 *   <caption>Mode behavior</caption>
 *   <thead><tr><th>Mode</th><th>Mismatch</th><th>Missing golden</th><th>Writes</th></tr></thead>
 *   <tbody>
 *     <tr><th>{@code VERIFY}</th><td>fails</td><td>creates and fails</td><td>missing goldens only</td></tr>
 *     <tr><th>{@code UPDATE}</th><td>rewrites and passes</td><td>creates and passes</td><td>yes</td></tr>
 *     <tr><th>{@code STRICT}</th><td>fails</td><td>fails</td><td>never</td></tr>
 *   </tbody>
 * </table>
 *
 * <p>The table governs {@link Golden} and other generic golden-file assertions. Diagnostic renderer assertions use
 * {@link de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots} and deliberately keep {@code VERIFY}
 * read-only, so their type documentation defines the applicable table.
 *
 * <h2>Thread safety</h2>
 * The constant set is closed. Enum values are immutable and thread-safe, and the process configuration is resolved by
 * class initialization exactly once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Golden
 * @see InlineSnapshot
 */
public enum ExpectMode {

    /**
     * Verifies generic snapshots, creating a missing golden file for review before failing.
     */
    VERIFY,

    /**
     * Rewrites mismatched snapshots and creates missing golden files without failing.
     */
    UPDATE,

    /**
     * Verifies snapshots without performing any write.
     */
    STRICT;

    /**
     * Returns the process-wide expectation mode resolved on first use.
     *
     * <p>If resolution failed, each invocation throws a new exception carrying the stable configuration error message.
     *
     * @return the process-wide expectation mode
     * @throws IllegalStateException if a system property or environment variable holds an invalid value
     */
    @NotNull
    public static ExpectMode current() {
        if (Holder.RESOLUTION.error() != null) {
            throw new IllegalStateException(Holder.RESOLUTION.error());
        }
        return Holder.RESOLUTION.mode();
    }

    /**
     * Reports whether the mode permits a generic golden assertion to create a missing file.
     *
     * <p>Diagnostic renderer assertions deliberately make {@link #VERIFY} read-only; see
     * {@link de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots}.
     *
     * @return {@code true} for {@link #VERIFY} and {@link #UPDATE}
     */
    @Contract(pure = true)
    public boolean writesMissing() {
        return this != STRICT;
    }

    /**
     * Reports whether the mode rewrites an existing mismatched expectation.
     *
     * @return {@code true} only for {@link #UPDATE}
     */
    @Contract(pure = true)
    public boolean rewritesMismatches() {
        return this == UPDATE;
    }

    /**
     * Holds the lazily initialized mode or configuration-error message.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Holder {

        /**
         * Resolution outcome cached by class initialization.
         */
        private static final Resolution RESOLUTION = resolve();

        /**
         * Prevents holder instantiation.
         */
        private Holder() {
        }

        /**
         * Captures an invalid configuration as data so class initialization itself succeeds.
         *
         * @return the mode or stable error message
         */
        @NotNull
        private static Resolution resolve() {
            try {
                return new Resolution(ModeResolver.fromSystem(), null);
            } catch (final IllegalStateException exception) {
                return new Resolution(null, exception.getMessage());
            }
        }
    }

    /**
     * Stores exactly one successful mode or failed-resolution message.
     *
     * @param mode the resolved mode, or {@code null} after failure
     * @param error the failure message, or {@code null} after success
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Resolution(@Nullable ExpectMode mode, @Nullable String error) {
    }
}
