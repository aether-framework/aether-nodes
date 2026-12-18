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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.process.exec.ArgumentFiles;
import de.splatgames.aether.nodes.process.exec.WindowsCommandLine;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Plans GNU-compatible response-file substitution independently of the running host.
 *
 * <p>Installation prefix arguments stay on the command line. The response file contains only operation arguments. An
 * empty, {@code @}-leading, or otherwise unrepresentable argument keeps the direct command so execution reports the
 * platform's ordinary launch failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ResponseFiles {

    /**
     * Stable private-directory response-file name used in pure plans.
     */
    @NotNull
    static final String FILE_NAME = "arguments.rsp";

    /**
     * Prevents construction of the static utility.
     */
    private ResponseFiles() {
    }

    /**
     * Plans direct arguments or one GNU response file.
     *
     * @param os explicit operating-system semantics
     * @param invocation immutable invocation
     * @return immutable planned arguments and optional UTF-8 file text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Plan plan(@NotNull final OsFamily os, @NotNull final Invocation invocation) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(invocation, "invocation");
        final List<String> arguments = invocation.arguments();
        final List<String> measured = new ArrayList<>(invocation.tool().prefixArguments().size() + arguments.size());
        measured.addAll(invocation.tool().prefixArguments());
        measured.addAll(arguments);
        if (!invocation.responseFilesAllowed() || !WindowsCommandLine.needsResponseFile(measured)) {
            return new Plan(arguments, null);
        }
        for (final String argument : arguments) {
            if (argument.isEmpty() || argument.startsWith("@")) {
                return new Plan(arguments, null);
            }
        }
        final String text;
        try {
            text = ArgumentFiles.gnuResponseFile(arguments);
        } catch (final IllegalArgumentException exception) {
            return new Plan(arguments, null);
        }
        final List<String> planned = os.isWindows() && invocation.tool().has(ToolFeature.RSP_QUOTING)
                ? List.of("--rsp-quoting=posix", "@" + FILE_NAME)
                : List.of("@" + FILE_NAME);
        return new Plan(planned, text);
    }

    /**
     * Holds pure response-file planning output before a private directory is allocated.
     *
     * @param arguments direct arguments or a relative response-file reference
     * @param responseFileText UTF-8 response-file text, or {@code null} for direct execution
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Plan(@NotNull List<String> arguments, @Nullable String responseFileText) {

        /**
         * Snapshots planned arguments.
         *
         * @throws NullPointerException if {@code arguments} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Plan {
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        }
    }
}
