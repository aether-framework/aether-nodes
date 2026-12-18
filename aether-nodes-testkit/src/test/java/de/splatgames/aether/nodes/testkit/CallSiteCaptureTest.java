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
import de.splatgames.aether.nodes.testkit.internal.CallSite;
import de.splatgames.aether.nodes.testkit.internal.CallSiteCaptureBridge;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies capture reaches an external caller after internal implementation frames.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CallSiteCaptureTest {

    @Test
    @DisplayName("capture reports the external caller after an internal helper frame")
    void captureSkipsInternalHelper() throws IOException {
        final CallSite captured = CallSiteCaptureBridge.capture(); // capture-external-caller
        final int line = lineContaining("capture-external-caller");

        assertAll(
                () -> assertThat(captured.className())
                        .isEqualTo("de.splatgames.aether.nodes.testkit.CallSiteCaptureTest"),
                () -> assertThat(captured.fileName()).isEqualTo("CallSiteCaptureTest.java"),
                () -> assertThat(captured.line()).isEqualTo(line));
    }

    /**
     * Reads the test source and returns the unique one-based line containing a marker.
     *
     * @param marker marker comment to find
     * @return one-based source line
     * @throws IOException if the source cannot be read
     */
    private static int lineContaining(@NotNull final String marker) throws IOException {
        final Path source = BaseDirectory.current().resolve(
                "src/test/java/de/splatgames/aether/nodes/testkit/CallSiteCaptureTest.java");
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
