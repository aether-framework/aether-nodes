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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.driver.DriverCodes;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Binds output paths, jobs, and I/O reasons to locationless driver diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutputDiagnostics {

    /**
     * Prevents construction of the stateless diagnostic factory.
     */
    private OutputDiagnostics() {
    }

    /**
     * Reports two differently spelled paths with the same portable fold.
     *
     * @param first earlier path
     * @param second later path
     * @return case-collision diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic caseCollision(@NotNull final OutputPath first, @NotNull final OutputPath second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        return Diagnostic.builder(
                DriverCodes.OUTPUT_CASE_COLLISION,
                DriverCodes.OUTPUT_CASE_COLLISION.template().bind(
                        Arg.path("first", first.value()),
                        Arg.path("second", second.value()))).build();
    }

    /**
     * Reports a target I/O failure.
     *
     * @param path displayed output path
     * @param reason concise path-free reason
     * @return unwritable-output diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic unwritable(@NotNull final String path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.UNWRITABLE_OUTPUT,
                DriverCodes.UNWRITABLE_OUTPUT.template().bind(
                        Arg.path("path", path),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports an exact path claimed by two jobs.
     *
     * @param first earlier job id
     * @param second later job id
     * @param path duplicate path
     * @return duplicate-output bug diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic duplicate(@NotNull final String first,
            @NotNull final String second,
            @NotNull final OutputPath path) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.DUPLICATE_OUTPUT,
                DriverCodes.DUPLICATE_OUTPUT.template().bind(
                        Arg.code("first", first),
                        Arg.code("second", second),
                        Arg.path("path", path.value()))).build();
    }

    /**
     * Reports a reserved path or file/directory structural conflict.
     *
     * @param path rejected output path
     * @param reason target-specific reason
     * @return invalid-output-path bug diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic invalidPath(@NotNull final OutputPath path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.INVALID_OUTPUT_PATH,
                DriverCodes.INVALID_OUTPUT_PATH.template().bind(
                        Arg.code("path", path.value()),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports a stale output that cleanup could not safely remove.
     *
     * @param path stale portable path
     * @param reason safety or I/O reason
     * @return stale-removal warning
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Diagnostic staleNotRemoved(@NotNull final OutputPath path, @NotNull final String reason) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(reason, "reason");
        return Diagnostic.builder(
                DriverCodes.STALE_OUTPUT_NOT_REMOVED,
                DriverCodes.STALE_OUTPUT_NOT_REMOVED.template().bind(
                        Arg.path("path", path.value()),
                        Arg.text("reason", reason))).build();
    }

    /**
     * Reports invalid or unreadable persisted output metadata.
     *
     * @param path metadata path relative to the output root
     * @return unreadable-manifest warning
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    static Diagnostic unreadableManifest(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Diagnostic.builder(
                DriverCodes.UNREADABLE_OUTPUT_MANIFEST,
                DriverCodes.UNREADABLE_OUTPUT_MANIFEST.template().bind(Arg.path("path", path))).build();
    }
}
