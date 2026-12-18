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

import de.splatgames.aether.nodes.testkit.internal.BaseDirectory;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static de.splatgames.aether.nodes.testkit.Expect.expect;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatNoException;

/**
 * Verifies inline-snapshot construction and direct call-site capture.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectTest {

    @Test
    @DisplayName("expect rejects a null expected value")
    void rejectsNullExpected() {
        assertThatNullPointerException()
                .isThrownBy(() -> expect(null).expected())
                .withMessage("expected");
    }

    @Test
    @DisplayName("expected preserves the raw argument before normalization")
    void preservesRawExpected() {
        assertThat(expect("a").expected()).isEqualTo("a");
    }

    @Test
    @DisplayName("expect captures the source line containing its opening parenthesis")
    void capturesCallLine() throws IOException {
        final InlineSnapshot captured = expect("x"); // call-site-marker-1
        final int line = lineContaining("call-site-marker-1");

        assertThat(captured.toString())
                .contains("de/splatgames/aether/nodes/testkit/ExpectTest.java:" + line);
    }

    @Test
    @DisplayName("expect uses the parenthesis line when the method name is on the preceding line")
    void capturesSeparatedParenthesisLine() throws IOException {
        final InlineSnapshot captured = expect
                ( // call-site-marker-2
                        "x");
        final int line = lineContaining("call-site-marker-2");

        assertThat(captured.toString())
                .contains("de/splatgames/aether/nodes/testkit/ExpectTest.java:" + line);
    }

    @Test
    @DisplayName("matching normalized text completes without an assertion failure")
    void matchingTextPasses() {
        assertThatNoException().isThrownBy(() -> expect("same").assertMatches("same\n"));
    }

    /**
     * Reads the test source and returns the unique one-based line containing a marker.
     *
     * @param marker marker comment to find
     * @return one-based line number
     * @throws IOException if the source cannot be read
     */
    private static int lineContaining(@NotNull final String marker) throws IOException {
        final Path source = BaseDirectory.current().resolve(
                "src/test/java/de/splatgames/aether/nodes/testkit/ExpectTest.java");
        final String text = Files.readString(source, StandardCharsets.UTF_8);
        int line = 1;
        for (int index = 0; index < text.length(); index++) {
            final int end = text.indexOf('\n', index);
            final int lineEnd = end < 0 ? text.length() : end;
            if (text.substring(index, lineEnd).contains(marker)) {
                return line;
            }
            if (end < 0) {
                break;
            }
            line++;
            index = end;
        }
        throw new AssertionError("marker not found: " + marker);
    }
}
