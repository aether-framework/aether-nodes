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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes total command-line parsing and the exact legacy-JDK round-trip invariant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WindowsCommandLineFuzzTest {

    @FuzzTest
    void parseIsTotal(@NotNull final byte @NotNull [] input) {
        final String commandLine = decodeUtf16Be(input);
        assertThat(WindowsCommandLine.parse(commandLine)).isNotEmpty();
    }

    @FuzzTest
    void commandLineRoundTrips(@NotNull final byte @NotNull [] input) {
        final String text = decodeUtf16Be(input);
        final List<String> arguments = splitAtNul(text);
        final String program = "C:\\Program Files\\x.exe";
        final String direct = WindowsCommandLine.commandLine(program, arguments);
        final List<String> launchArguments = JdkWindowsQuoting.launchArguments(arguments, true);
        final String throughJdk = JdkWindowsQuoting.commandLine(program, launchArguments, true);
        final List<String> expected = new ArrayList<>(arguments.size() + 1);
        expected.add(program);
        expected.addAll(arguments);
        assertAll(
                () -> assertThat(WindowsCommandLine.parse(direct)).isEqualTo(expected),
                () -> assertThat(throughJdk).isEqualTo(direct));
    }

    /**
     * Decodes complete big-endian UTF-16 code units while retaining unpaired surrogates.
     *
     * @param input arbitrary bytes
     * @return text made from complete byte pairs
     */
    @NotNull
    private static String decodeUtf16Be(@NotNull final byte @NotNull [] input) {
        final char[] units = new char[input.length / 2];
        for (int index = 0; index < units.length; index++) {
            units[index] = (char) (Byte.toUnsignedInt(input[index * 2]) << 8
                    | Byte.toUnsignedInt(input[index * 2 + 1]));
        }
        return new String(units);
    }

    /**
     * Splits text at NUL while preserving empty leading, adjacent, and trailing arguments.
     *
     * @param text decoded text
     * @return immutable NUL-free argument list
     */
    @NotNull
    private static List<String> splitAtNul(@NotNull final String text) {
        final List<String> arguments = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\0') {
                arguments.add(text.substring(start, index));
                start = index + 1;
            }
        }
        arguments.add(text.substring(start));
        return List.copyOf(arguments);
    }
}
