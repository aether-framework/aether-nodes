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
package de.splatgames.aether.nodes.lsp;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Holds validated language-server transport and client-process command-line arguments.
 *
 * @param stdio whether standard input and output are selected
 * @param host socket peer host, defaulting to loopback
 * @param port socket peer port, or zero for stdio
 * @param clientProcessId client process id, or zero when absent
 * @author Erik Pförtner
 * @since 0.1.0
 */
record LaunchArguments(boolean stdio, @NotNull String host, int port, long clientProcessId) {

    /**
     * Maximum untrusted argument units included in an error.
     */
    private static final int MAX_VALUE = 100;

    /**
     * Validates the already parsed representation.
     *
     * @throws NullPointerException if {@code host} is {@code null}
     * @throws IllegalArgumentException if fields do not represent stdio or one socket
     */
    LaunchArguments {
        Objects.requireNonNull(host, "host");
        if (stdio && port != 0 || !stdio && (port < 1 || port > 65_535) || clientProcessId < 0) {
            throw new IllegalArgumentException("invalid launch argument representation");
        }
    }

    /**
     * Parses supported launcher arguments, with stdio as the transport default.
     *
     * @param args non-null argument array with non-null elements
     * @return validated launch arguments
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if an argument is unknown, repeated, conflicting or malformed
     */
    @NotNull
    static LaunchArguments parse(@NotNull final String @NotNull [] args) {
        Objects.requireNonNull(args, "args");
        boolean stdio = false;
        boolean stdioSeen = false;
        boolean socketSeen = false;
        boolean hostSeen = false;
        boolean pidSeen = false;
        int port = 0;
        String host = "127.0.0.1";
        long pid = 0L;
        for (final String argumentValue : args) {
            final String argument = Objects.requireNonNull(argumentValue, "args element");
            if (argument.equals("--stdio")) {
                if (stdioSeen) {
                    throw duplicate("--stdio");
                }
                stdioSeen = true;
                stdio = true;
            } else if (argument.startsWith("--socket=")) {
                if (socketSeen) {
                    throw duplicate("--socket");
                }
                socketSeen = true;
                port = parsePort(argument.substring("--socket=".length()));
            } else if (argument.startsWith("--host=")) {
                if (hostSeen) {
                    throw duplicate("--host");
                }
                hostSeen = true;
                host = argument.substring("--host=".length());
                if (host.isEmpty()) {
                    throw new IllegalArgumentException("empty host");
                }
            } else if (argument.startsWith("--clientProcessId=")) {
                if (pidSeen) {
                    throw duplicate("--clientProcessId");
                }
                pidSeen = true;
                final String value = argument.substring("--clientProcessId=".length());
                pid = parsePid(value);
            } else if (argument.equals("--pipe") || argument.startsWith("--pipe=")) {
                throw new IllegalArgumentException(
                        "\"--pipe\" is not supported; use \"--stdio\" or \"--socket=<port>\"");
            } else {
                throw new IllegalArgumentException("unknown argument \"" + bounded(argument) + '"');
            }
        }
        if (stdioSeen && socketSeen) {
            throw new IllegalArgumentException("\"--stdio\" and \"--socket\" cannot be combined");
        }
        if (hostSeen && !socketSeen) {
            throw new IllegalArgumentException("\"--host\" requires \"--socket\"");
        }
        return new LaunchArguments(!socketSeen, host, port, pid);
    }

    /**
     * Parses a decimal TCP port.
     *
     * @param value candidate digits
     * @return port in {@code [1, 65535]}
     * @throws IllegalArgumentException if the spelling is not a decimal port in range
     */
    private static int parsePort(@NotNull final String value) {
        if (!digits(value) || value.length() > 5) {
            throw new IllegalArgumentException("invalid port \"" + bounded(value) + '"');
        }
        try {
            final int parsed = Integer.parseInt(value);
            if (parsed < 1 || parsed > 65_535) {
                throw new IllegalArgumentException("invalid port \"" + bounded(value) + '"');
            }
            return parsed;
        } catch (final NumberFormatException failure) {
            throw new IllegalArgumentException("invalid port \"" + bounded(value) + '"');
        }
    }

    /**
     * Parses a positive decimal process id.
     *
     * @param value candidate digits
     * @return positive process id
     * @throws IllegalArgumentException if the spelling is not a positive decimal process id
     */
    private static long parsePid(@NotNull final String value) {
        if (!digits(value)) {
            throw new IllegalArgumentException("invalid client process id \"" + bounded(value) + '"');
        }
        try {
            final long parsed = Long.parseLong(value);
            if (parsed <= 0) {
                throw new IllegalArgumentException("invalid client process id \"" + bounded(value) + '"');
            }
            return parsed;
        } catch (final NumberFormatException failure) {
            throw new IllegalArgumentException("invalid client process id \"" + bounded(value) + '"');
        }
    }

    /**
     * Checks a non-empty ASCII decimal spelling.
     *
     * @param value candidate value
     * @return whether every character is an ASCII digit
     */
    private static boolean digits(@NotNull final String value) {
        if (value.isEmpty()) {
            return false;
        }
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) < '0' || value.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    /**
     * Builds a duplicate-option failure.
     *
     * @param option stable option name
     * @return parsing exception
     */
    @NotNull
    private static IllegalArgumentException duplicate(@NotNull final String option) {
        return new IllegalArgumentException('"' + option + "\" given more than once");
    }

    /**
     * Bounds an untrusted argument without splitting a surrogate pair.
     *
     * <p>The same local form occurs at different limits in
     * {@code de.splatgames.aether.nodes.lsp.convert.DocumentUris} and
     * {@code de.splatgames.aether.nodes.lsp.internal.ClientChannel}.
     *
     * @param value argument value
     * @return bounded text
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= MAX_VALUE) {
            return value;
        }
        int end = MAX_VALUE;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
