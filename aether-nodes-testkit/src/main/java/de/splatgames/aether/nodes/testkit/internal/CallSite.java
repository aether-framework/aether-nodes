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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries the source identity reported for one invocation of the inline-snapshot entry point.
 *
 * <p>Only class, file and line metadata are retained. Capturing never loads a class or reflects over its members.
 *
 * @param className binary name of the calling class
 * @param fileName source-file name from the class-file line table, or {@code null} when unavailable
 * @param line one-based source line, or a negative value when unavailable
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record CallSite(@NotNull String className, @Nullable String fileName, int line) {

    /**
     * Binary name of the public entry point skipped during capture.
     */
    private static final String EXPECT_CLASS = "de.splatgames.aether.nodes.testkit.Expect";

    /**
     * Package prefix of implementation frames skipped during capture.
     */
    private static final String INTERNAL_PREFIX = "de.splatgames.aether.nodes.testkit.internal.";

    /**
     * Shared read-only stack walker; the default options provide class names and source positions.
     */
    private static final StackWalker WALKER = StackWalker.getInstance();

    /**
     * Validates the required class identity.
     *
     * @throws NullPointerException if {@code className} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CallSite {
        Objects.requireNonNull(className, "className");
    }

    /**
     * Captures the first frame outside the public entry point and internal implementation package.
     *
     * <p>An unavailable frame produces an unknown sentinel rather than failing snapshot construction. Calls routed
     * through a method reference may therefore report the JDK frame that invokes the reference.
     *
     * @return the captured call site, or an unknown sentinel when no caller frame remains
     */
    @NotNull
    public static CallSite capture() {
        final StackWalker.StackFrame frame = WALKER.walk(frames -> frames
                .filter(candidate -> !EXPECT_CLASS.equals(candidate.getClassName()))
                .filter(candidate -> !candidate.getClassName().startsWith(INTERNAL_PREFIX))
                .findFirst()
                .orElse(null));
        if (frame == null) {
            return new CallSite("<unknown>", null, -1);
        }
        return new CallSite(frame.getClassName(), frame.getFileName(), frame.getLineNumber());
    }

    /**
     * Converts the binary class package to a slash-separated source path.
     *
     * <p>Nested-class markers are retained in the class segment and do not affect package detection.
     *
     * @return slash-separated package path, or the empty string for the default package
     */
    @NotNull
    public String packagePath() {
        final int separator = this.className.lastIndexOf('.');
        return separator < 0 ? "" : this.className.substring(0, separator).replace('.', '/');
    }

    /**
     * Formats the source path and one-based line for assertion messages.
     *
     * @return {@code package/File.java:line}, or {@code <unknown source>} when metadata is unavailable
     */
    @NotNull
    public String location() {
        if (!this.isKnown()) {
            return "<unknown source>";
        }
        final String packagePath = this.packagePath();
        return packagePath.isEmpty()
                ? this.fileName + ":" + this.line
                : packagePath + '/' + this.fileName + ':' + this.line;
    }

    /**
     * Reports whether both a usable file name and a positive source line are present.
     *
     * @return {@code true} when the call site can participate in source lookup
     */
    public boolean isKnown() {
        return this.fileName != null && this.line >= 1;
    }
}
