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
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Starts an inline snapshot assertion while capturing the direct caller's source location.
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
 * <h2>Update workflow</h2>
 * The default mode verifies expectations. A local review cycle runs tests with
 * {@code mvn verify -Daether.expect=update}, reviews the source changes, and then reruns in verify mode.
 * Environment-only invocations can set {@code AETHER_EXPECT=update}. Continuous integration can select strict mode
 * explicitly so tests never write.
 *
 * <h2>Rewritable call shape</h2>
 * Updating requires the argument to be one ordinary string literal or one text block, with no concatenation. Only one
 * {@code expect(} opening parenthesis may start on the reported source line, and the call must be direct rather than a
 * method reference. The updater searches source roots from system property {@value #SOURCE_ROOTS_PROPERTY}, a platform
 * path-separator list whose relative entries use the module base directory, followed by
 * {@code ${basedir}/src/test/java} and {@code ${user.dir}/src/test/java}. One JVM at a time may update a source file.
 *
 * <p>A rewritten non-empty value is a text block whose content and closing delimiter begin four spaces beyond the
 * indentation of the line containing {@code (}. Long snapshot lines remain long and may then violate a consuming
 * project's line-length policy; the snapshot author chooses whether to keep such output inline.
 *
 * <h2>Thread safety</h2>
 * The entry point is stateless and thread-safe. Source updates are serialized per normalized file path within one JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InlineSnapshot
 * @see ExpectMode
 */
public final class Expect {

    /**
     * System property selecting {@code verify}, {@code update} or {@code strict}.
     */
    public static final String MODE_PROPERTY = "aether.expect";

    /**
     * Environment variable selecting {@code verify}, {@code update} or {@code strict}.
     */
    public static final String MODE_ENVIRONMENT = "AETHER_EXPECT";

    /**
     * System property containing a platform path-separator list of Java test source roots.
     */
    public static final String SOURCE_ROOTS_PROPERTY = "aether.expect.sourceRoots";

    /**
     * Prevents static-entry-point instantiation.
     */
    private Expect() {
    }

    /**
     * Captures the caller and returns an assertion carrying the raw expected text.
     *
     * <p>Construction does not resolve the update mode and performs no file-system access. Configuration and I/O
     * failures therefore occur only when {@link InlineSnapshot#assertMatches(String)} is invoked.
     *
     * @param expected raw expected text before final-line-feed normalization
     * @return a new inline snapshot assertion bound to the direct call site
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public static InlineSnapshot expect(@NotNull final String expected) {
        Objects.requireNonNull(expected, "expected");
        return new InlineSnapshot(expected, CallSite.capture());
    }
}
