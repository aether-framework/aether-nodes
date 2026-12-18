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

package de.splatgames.aether.nodes.process.toolchain.c;

import de.splatgames.aether.nodes.process.toolchain.ToolFeature;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolVersion;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.OptionalInt;

/**
 * Creates bounded POSIX shell compiler fixtures whose observations survive private build-directory cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FakeCompilers {

    /**
     * Prevents construction of the fixture utility.
     */
    private FakeCompilers() {
    }

    /**
     * Creates a compiler that records arguments, working directory, temporary directory and unit bytes before producing
     * the requested output.
     *
     * @param directory caller-owned fixture directory
     * @param name unique script name
     * @param kind installation kind
     * @param vendor installation vendor
     * @param features successful diagnostic feature probes
     * @return immutable fake installation
     * @throws IOException if the script cannot be written or made executable
     */
    @NotNull
    static ToolInstallation recording(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final ToolFeature @NotNull ... features) throws IOException {
        final String body = """
                set -e
                count=1
                if [ -f "$0.count" ]; then
                    count=$(($(cat "$0.count") + 1))
                fi
                printf '%s\n' "$count" > "$0.count"
                printf '%s\n' "$@" > "$0.args-$count.txt"
                pwd > "$0.cwd.txt"
                printf '%s\n' "$TMPDIR" > "$0.tmpdir.txt"
                if [ -f program.c ]; then
                    cp program.c "$0.unit-copy"
                fi
                previous=''
                for argument in "$@"; do
                    if [ "$previous" = '-o' ]; then
                        : > "$argument"
                        previous=''
                    else
                        previous="$argument"
                    fi
                done
                exit 0
                """;
        final Path script = writeScript(directory.resolve(name), body);
        return installation(kind, vendor, script, features);
    }

    /**
     * Creates a compiler that rejects an input whose name aliases its requested output.
     *
     * <p>The fixture models the behaviour of compiler drivers that refuse to overwrite an input file. It creates every
     * other requested output so a test can distinguish the safe output name from a compiler rejection.
     *
     * @param directory caller-owned fixture directory
     * @param name unique script name
     * @param kind installation kind
     * @param vendor installation vendor
     * @return immutable fake installation
     * @throws IOException if the script cannot be written or made executable
     */
    @NotNull
    static ToolInstallation rejectingOutputCollision(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor) throws IOException {
        final String body = """
                source=false
                previous=''
                output=''
                for argument in "$@"; do
                    if [ "$argument" = output ]; then
                        source=true
                    fi
                    if [ "$previous" = '-o' ]; then
                        output="$argument"
                        previous=''
                    else
                        previous="$argument"
                    fi
                done
                if [ "$source" = true ] && [ "$output" = output ]; then
                    printf '%s\\n' "input file 'output' is the same as output file" >&2
                    exit 1
                fi
                : > "$output"
                """;
        final Path script = writeScript(directory.resolve(name), body);
        return installation(kind, vendor, script);
    }

    /**
     * Creates a compiler that records its build directory, signals readiness and blocks in an owned child process.
     *
     * @param directory caller-owned fixture directory
     * @param name unique script name
     * @param kind installation kind
     * @param vendor installation vendor
     * @return immutable fake installation
     * @throws IOException if the script cannot be written or made executable
     */
    @NotNull
    static ToolInstallation blocking(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor) throws IOException {
        final String body = """
                pwd > "$0.cwd.txt"
                mkfifo "$0.fifo"
                cat "$0.fifo" &
                child=$!
                printf '%s\n' "$$" > "$0.pid"
                printf '%s\n' "$child" > "$0.child-pid"
                : > "$0.ready"
                wait "$child"
                """;
        final Path script = writeScript(directory.resolve(name), body);
        return installation(kind, vendor, script);
    }

    /**
     * Creates a compiler that prints fixed standard error and exits with code one.
     *
     * @param directory caller-owned fixture directory
     * @param name unique script name
     * @param kind installation kind
     * @param vendor installation vendor
     * @param stderrText exact standard-error text
     * @param features successful diagnostic feature probes
     * @return immutable fake installation
     * @throws IOException if the script cannot be written or made executable
     */
    @NotNull
    static ToolInstallation failing(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final String stderrText,
            @NotNull final ToolFeature @NotNull ... features) throws IOException {
        final String body = "pwd > \"$0.cwd.txt\"\nprintf '%s' "
                + shellQuote(stderrText) + " >&2\nexit 1\n";
        final Path script = writeScript(directory.resolve(name), body);
        return installation(kind, vendor, script, features);
    }

    /**
     * Wraps a script in an installation with a supported LLVM identity when it represents clang.
     *
     * @param kind installation kind
     * @param vendor installation vendor
     * @param script executable script
     * @param features successful diagnostic feature probes
     * @return immutable fake installation
     */
    @NotNull
    private static ToolInstallation installation(@NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final Path script,
            @NotNull final ToolFeature @NotNull ... features) {
        if (vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE) {
            final ToolVersion version = new ToolVersion(
                    vendor, "", 21, 1, 8, OptionalInt.of(21), "clang version 21.1.8");
            return ToolInstallations.versioned(kind, version, script, features);
        }
        return ToolInstallations.of(kind, vendor, script, features);
    }

    /**
     * Writes one executable POSIX shell script.
     *
     * @param path script path
     * @param body script body after the interpreter line
     * @return the supplied path
     * @throws IOException if the script cannot be written or made executable
     */
    @NotNull
    private static Path writeScript(@NotNull final Path path, @NotNull final String body) throws IOException {
        Files.writeString(path, "#!/bin/sh\n" + body, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwxr-xr-x"));
        return path;
    }

    /**
     * Quotes arbitrary text as one POSIX shell word.
     *
     * @param text exact text to quote
     * @return single-quoted spelling with embedded quotes separated safely
     */
    @NotNull
    private static String shellQuote(@NotNull final String text) {
        return '\'' + text.replace("'", "'\"'\"'") + '\'';
    }
}
