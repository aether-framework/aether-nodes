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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests language-server launcher argument parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LaunchArgumentsTest {

    @Test
    @DisplayName("no arguments and explicit stdio both select standard streams")
    void defaultsToStdio() {
        assertThat(LaunchArguments.parse(new String[0]))
                .isEqualTo(new LaunchArguments(true, "127.0.0.1", 0, 0));
        assertThat(LaunchArguments.parse(new String[]{"--stdio", "--clientProcessId=12"}))
                .isEqualTo(new LaunchArguments(true, "127.0.0.1", 0, 12));
    }

    @Test
    @DisplayName("socket arguments accept boundary port, host and process id values")
    void parsesSocket() {
        assertThat(LaunchArguments.parse(new String[]{
                "--clientProcessId=" + Long.MAX_VALUE, "--host=editor", "--socket=65535"}))
                .isEqualTo(new LaunchArguments(false, "editor", 65_535, Long.MAX_VALUE));
        assertThat(LaunchArguments.parse(new String[]{"--socket=1"}))
                .isEqualTo(new LaunchArguments(false, "127.0.0.1", 1, 0));
    }

    @Test
    @DisplayName("unknown, pipe, conflict and host failures have literal reasons")
    void rejectsUnsupportedArguments() {
        assertReason(new String[]{"--other"}, "unknown argument \"--other\"");
        assertReason(new String[]{"--pipe"},
                "\"--pipe\" is not supported; use \"--stdio\" or \"--socket=<port>\"");
        assertReason(new String[]{"--pipe=name"},
                "\"--pipe\" is not supported; use \"--stdio\" or \"--socket=<port>\"");
        assertReason(new String[]{"--stdio", "--socket=1"},
                "\"--stdio\" and \"--socket\" cannot be combined");
        assertReason(new String[]{"--host=editor"}, "\"--host\" requires \"--socket\"");
        assertReason(new String[]{"--socket=1", "--host="}, "empty host");
    }

    @Test
    @DisplayName("each option may appear at most once")
    void rejectsDuplicateOptions() {
        assertReason(new String[]{"--stdio", "--stdio"}, "\"--stdio\" given more than once");
        assertReason(new String[]{"--socket=1", "--socket=2"}, "\"--socket\" given more than once");
        assertReason(new String[]{"--socket=1", "--host=a", "--host=b"},
                "\"--host\" given more than once");
        assertReason(new String[]{"--clientProcessId=1", "--clientProcessId=2"},
                "\"--clientProcessId\" given more than once");
    }

    @Test
    @DisplayName("malformed ports have literal bounded reasons")
    void rejectsInvalidPorts() {
        assertReason(new String[]{"--socket="}, "invalid port \"\"");
        assertReason(new String[]{"--socket=x"}, "invalid port \"x\"");
        assertReason(new String[]{"--socket=0"}, "invalid port \"0\"");
        assertReason(new String[]{"--socket=65536"}, "invalid port \"65536\"");
        assertReason(new String[]{"--socket=000001"}, "invalid port \"000001\"");
    }

    @Test
    @DisplayName("malformed process ids have literal bounded reasons")
    void rejectsInvalidProcessIds() {
        assertReason(new String[]{"--clientProcessId="}, "invalid client process id \"\"");
        assertReason(new String[]{"--clientProcessId=x"}, "invalid client process id \"x\"");
        assertReason(new String[]{"--clientProcessId=0"}, "invalid client process id \"0\"");
        assertReason(new String[]{"--clientProcessId=9223372036854775808"},
                "invalid client process id \"9223372036854775808\"");
    }

    @Test
    @DisplayName("untrusted values are cut to one hundred surrogate-safe units")
    void boundsReasonValues() {
        final String longValue = "x".repeat(1_000);
        assertReason(new String[]{longValue}, "unknown argument \"" + "x".repeat(100) + "...\"");

        final String splitPair = "x".repeat(99) + "𐐀" + "y".repeat(100);
        assertReason(new String[]{splitPair}, "unknown argument \"" + "x".repeat(99) + "...\"");
    }

    @Test
    @DisplayName("argument arrays and elements reject null")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> LaunchArguments.parse(null)).withMessage("args");
        assertThatNullPointerException().isThrownBy(() -> LaunchArguments.parse(new String[]{null}))
                .withMessage("args element");
    }

    /**
     * Requires parsing to fail with one exact reason.
     *
     * @param args argument vector
     * @param reason expected reason
     */
    private static void assertReason(@NotNull final String @NotNull [] args, @NotNull final String reason) {
        assertThatIllegalArgumentException().isThrownBy(() -> LaunchArguments.parse(args)).withMessage(reason);
    }
}
