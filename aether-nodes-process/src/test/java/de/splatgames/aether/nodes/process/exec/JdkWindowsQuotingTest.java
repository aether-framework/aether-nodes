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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the literal legacy and strict Windows command lines constructed by the JDK port.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JdkWindowsQuotingTest {

    /**
     * JDK property under test.
     */
    private static final String PROPERTY = "jdk.lang.Process.allowAmbiguousCommands";

    @Test
    @DisplayName("strict mode reproduces safe executable and batch-command quoting")
    void constructsStrictCommandLines() {
        assertAll(
                () -> assertThat(strict("C:\\x.exe", "a b"))
                        .isEqualTo("\"C:\\x.exe\" \"a b\""),
                () -> assertThat(strict("C:\\x.exe", "a\"b c"))
                        .isEqualTo("\"C:\\x.exe\" \"a\\\"b c\""),
                () -> assertThat(strict("C:\\x.exe", "a\\\"b c"))
                        .isEqualTo("\"C:\\x.exe\" \"a\\\\\\\"b c\""),
                () -> assertThat(strict("C:\\x.exe", "x y\\"))
                        .isEqualTo("\"C:\\x.exe\" \"x y\\\\\""),
                () -> assertThat(strict("C:\\x.exe", "a\"b"))
                        .isEqualTo("\"C:\\x.exe\" \"a\\\"b\""),
                () -> assertThat(strict("C:\\x.exe", "\"x\""))
                        .isEqualTo("\"C:\\x.exe\" \"x\""),
                () -> assertThat(strict("C:\\x.exe", "\"\""))
                        .isEqualTo("\"C:\\x.exe\" \"\""),
                () -> assertThat(strict("C:\\x.exe", "\"a\\\""))
                        .isEqualTo("\"C:\\x.exe\" \"a\\\\\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> strict("C:\\x.exe", "\"a\"b\""))
                        .withMessage("argument 0 has an embedded quote the JDK rejects"),
                () -> assertThat(strict("C:\\x.exe", "<"))
                        .isEqualTo("\"C:\\x.exe\" \"<\""),
                () -> assertThat(strict("C:\\x.exe", "a>b"))
                        .isEqualTo("\"C:\\x.exe\" \"a>b\""),
                () -> assertThat(strict("C:\\x.exe", ""))
                        .isEqualTo("\"C:\\x.exe\" \"\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> strict("C:\\x.com", "a\"b"))
                        .withMessage("argument 0 has an embedded quote the JDK rejects"),
                () -> assertThat(strict("C:\\x.com", "a&b"))
                        .isEqualTo("\"C:\\x.com\" \"a&b\""),
                () -> assertThat(strict("C:\\x.com", "a b\\"))
                        .isEqualTo("\"C:\\x.com\" \"a b\\\""),
                () -> assertThat(strict("C:\\x", "a b"))
                        .isEqualTo("\"C:\\x\" \"a b\""),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JdkWindowsQuoting.commandLine(
                                "C:\\bad\"path.exe", List.of(), false))
                        .withMessage("program path has an embedded quote the JDK rejects"));
    }

    @Test
    @DisplayName("strict command lines parse to the pinned received arguments")
    void strictModeReceivedArgumentsArePinned() {
        assertAll(
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "a b")))
                        .containsExactly("C:\\x.exe", "a b"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "a\"b c")))
                        .containsExactly("C:\\x.exe", "a\"b c"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "a\\\"b c")))
                        .containsExactly("C:\\x.exe", "a\\\"b c"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "x y\\")))
                        .containsExactly("C:\\x.exe", "x y\\"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "\"x\"")))
                        .containsExactly("C:\\x.exe", "x"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "\"\"")))
                        .containsExactly("C:\\x.exe", ""),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.exe", "\"a\\\"")))
                        .containsExactly("C:\\x.exe", "a\\"),
                () -> assertThat(WindowsCommandLine.parse(strict("C:\\x.com", "a b\\")))
                        .containsExactly("C:\\x.com", "a b\""));
    }

    @Test
    @DisplayName("legacy mode pins the raw corruption that pre-quoting prevents")
    void constructsLegacyCommandLines() {
        assertAll(
                () -> assertThat(legacy("C:\\x.exe", "a\"b")).isEqualTo("C:\\x.exe a\"b"),
                () -> assertThat(legacy("C:\\x.exe", "C:\\my dir\\"))
                        .isEqualTo("C:\\x.exe \"C:\\my dir\\\\\""),
                () -> assertThat(legacy("C:\\x.exe", "")).isEqualTo("C:\\x.exe \"\""),
                () -> assertThat(legacy("C:\\x.exe", "\"x\"")).isEqualTo("C:\\x.exe \"x\""),
                () -> assertThat(legacy("C:\\x.exe", "a\nb")).isEqualTo("C:\\x.exe \"a\nb\""),
                () -> assertThat(legacy("C:\\Program Files\\x.exe", "a"))
                        .isEqualTo("\"C:\\Program Files\\x.exe\" a"),
                () -> assertThat(WindowsCommandLine.parse(legacy("C:\\x.exe", "a\"b")))
                        .containsExactly("C:\\x.exe", "ab"),
                () -> assertThat(WindowsCommandLine.parse(legacy("C:\\x.exe", "\"x\"")))
                        .containsExactly("C:\\x.exe", "x"));
    }

    @Test
    @DisplayName("launchArguments pre-quotes only legacy mode and returns immutable copies")
    void preparesLaunchArguments() {
        final List<String> source = List.of("a b", "q\"t", "plain");
        final List<String> legacy = JdkWindowsQuoting.launchArguments(source, true);
        final List<String> strict = JdkWindowsQuoting.launchArguments(source, false);
        assertAll(
                () -> assertThat(legacy).containsExactly("\"a b\"", "\"q\\\"t\"", "plain"),
                () -> assertThat(strict).containsExactlyElementsOf(source),
                () -> assertThatThrownBy(() -> legacy.add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> strict.add("x"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("allowAmbiguousCommands reads the property on every call with a true default")
    void readsAmbiguousCommandsProperty() {
        final String previous = System.getProperty(PROPERTY);
        try {
            System.clearProperty(PROPERTY);
            assertThat(JdkWindowsQuoting.allowAmbiguousCommands()).isTrue();
            System.setProperty(PROPERTY, "false");
            assertThat(JdkWindowsQuoting.allowAmbiguousCommands()).isFalse();
            System.setProperty(PROPERTY, "FALSE");
            assertThat(JdkWindowsQuoting.allowAmbiguousCommands()).isFalse();
            System.setProperty(PROPERTY, "no");
            assertThat(JdkWindowsQuoting.allowAmbiguousCommands()).isTrue();
        } finally {
            if (previous == null) {
                System.clearProperty(PROPERTY);
            } else {
                System.setProperty(PROPERTY, previous);
            }
        }
    }

    /**
     * Builds one strict-mode line with a single argument.
     *
     * @param program Windows program path
     * @param argument raw argument
     * @return strict JDK command line
     */
    @NotNull
    private static String strict(@NotNull final String program, @NotNull final String argument) {
        return JdkWindowsQuoting.commandLine(program, List.of(argument), false);
    }

    /**
     * Builds one legacy-mode line with a single raw argument.
     *
     * @param program Windows program path
     * @param argument raw argument
     * @return legacy JDK command line
     */
    @NotNull
    private static String legacy(@NotNull final String program, @NotNull final String argument) {
        return JdkWindowsQuoting.commandLine(program, List.of(argument), true);
    }
}
