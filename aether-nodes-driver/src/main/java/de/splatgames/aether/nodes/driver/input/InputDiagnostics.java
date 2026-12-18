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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Binds scanner and glob values to locationless driver diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputDiagnostics {

    /**
     * Prevents construction of the stateless diagnostic factory.
     */
    private InputDiagnostics() {
    }

    /**
     * Reports a missing input operand or source root.
     *
     * <p>The binding intentionally matches {@code FacadeDiagnostics.inputNotFound}; both factories serve package-local
     * callers without exposing an input-package implementation to the facade.
     *
     * @param path displayed path
     * @return locationless missing-input diagnostic
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Diagnostic notFound(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.INPUT_NOT_FOUND,
                DriverCodes.INPUT_NOT_FOUND.template().bind(Arg.path("path", path))).build();
    }

    /**
     * Reports an input of an unsupported file-system type.
     *
     * @param path displayed path
     * @return locationless input-type diagnostic
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Diagnostic notFileOrDirectory(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.INPUT_NOT_FILE_OR_DIRECTORY,
                DriverCodes.INPUT_NOT_FILE_OR_DIRECTORY.template().bind(Arg.path("path", path))).build();
    }

    /**
     * Reports a malformed or over-limit glob.
     *
     * @param pattern rejected pattern
     * @param reason stable grammar reason
     * @return locationless invalid-glob diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic invalidGlob(@NotNull final String pattern, @NotNull final String reason) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.INVALID_GLOB,
                DriverCodes.INVALID_GLOB.template().bind(
                        Arg.code("glob", pattern),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports one lexical file selected through two roots.
     *
     * @param path later displayed path
     * @param first first root id
     * @param second later root id
     * @return locationless duplicate-unit diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic duplicate(@NotNull final String path,
            @NotNull final String first,
            @NotNull final String second) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        return Diagnostic.builder(
                DriverCodes.DUPLICATE_UNIT_FILE,
                DriverCodes.DUPLICATE_UNIT_FILE.template().bind(
                        Arg.path("path", path),
                        Arg.code("first", first),
                        Arg.code("second", second))).build();
    }

    /**
     * Reports an explicit file outside its synthetic root.
     *
     * @param path operand as written
     * @param root synthetic root id
     * @return locationless outside-root diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic outsideRoot(@NotNull final String path, @NotNull final String root) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(root, "root");
        return Diagnostic.builder(
                DriverCodes.INPUT_OUTSIDE_ROOT,
                DriverCodes.INPUT_OUTSIDE_ROOT.template().bind(
                        Arg.path("path", path),
                        Arg.code("root", root))).build();
    }

    /**
     * Reports a directory symbolic link omitted from a walk.
     *
     * @param path displayed link path
     * @return locationless skipped-link warning
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Diagnostic skippedDirectoryLink(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.SKIPPED_DIRECTORY_LINK,
                DriverCodes.SKIPPED_DIRECTORY_LINK.template().bind(Arg.path("path", path))).build();
    }

    /**
     * Reports metadata or directory-listing failure.
     *
     * @param path displayed input path
     * @param reason concise path-free reason
     * @return locationless unreadable-input diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic unreadable(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.UNREADABLE_INPUT,
                DriverCodes.UNREADABLE_INPUT.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports a selected name outside the portable unit grammar.
     *
     * @param path displayed file path
     * @param reason violated naming rule
     * @return locationless invalid-unit-name diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic invalidUnitName(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.INVALID_UNIT_NAME,
                DriverCodes.INVALID_UNIT_NAME.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports discovery beyond the configured unit limit.
     *
     * @param limit maximum accepted units
     * @return locationless unit-limit diagnostic
     */
    @NotNull
    static Diagnostic tooManyUnits(final int limit) {
        return Diagnostic.builder(
                DriverCodes.TOO_MANY_UNITS,
                DriverCodes.TOO_MANY_UNITS.template().bind(Arg.number("limit", limit))).build();
    }
}
