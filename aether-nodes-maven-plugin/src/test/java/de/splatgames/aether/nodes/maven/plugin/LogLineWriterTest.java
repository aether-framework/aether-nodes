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

package de.splatgames.aether.nodes.maven.plugin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line splitting, classification, finalization, and appendable contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogLineWriterTest {

    @Test
    @DisplayName("LF, CRLF, and lone CR terminate and classify non-empty diagnostic lines")
    void splitsAllLineEndings() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);

        writer.append("error: a\r\nwarning: b\rinfo: c\n");
        writer.finish();

        assertThat(log.entries()).containsExactly(
                "ERROR|error: a",
                "WARN|warning: b",
                "INFO|info: c");
    }

    @Test
    @DisplayName("a CR and LF split across appends remain one terminator")
    void joinsSplitCrLf() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);

        writer.append("error: a\r");
        writer.append("\nwarning: b");
        writer.finish();

        assertThat(log.entries()).containsExactly("ERROR|error: a", "WARN|warning: b");
    }

    @Test
    @DisplayName("empty terminated lines are dropped")
    void dropsEmptyLines() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);

        writer.append("\n\n\r\n");
        writer.finish();

        assertThat(log.entries()).isEmpty();
    }

    @Test
    @DisplayName("finish logs a partial line once and is idempotent")
    void finishesPartialLineOnce() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);

        writer.append("warning: tail");
        writer.finish();
        writer.finish();

        assertThat(log.entries()).containsExactly("WARN|warning: tail");
    }

    @Test
    @DisplayName("character-by-character appends match one whole append")
    void characterAppendsMatchWholeAppend() {
        final TestProviders.RecordingLog wholeLog = new TestProviders.RecordingLog();
        final LogLineWriter whole = new LogLineWriter(wholeLog, true);
        final TestProviders.RecordingLog characterLog = new TestProviders.RecordingLog();
        final LogLineWriter characters = new LogLineWriter(characterLog, true);
        final String text = "error: a\r\nwarning: b\rinfo: c\n";

        whole.append(text);
        whole.finish();
        for (int index = 0; index < text.length(); index++) {
            characters.append(text.charAt(index));
        }
        characters.finish();

        assertThat(characterLog.entries()).isEqualTo(wholeLog.entries());
    }

    @Test
    @DisplayName("standard output is informational even when its text looks like an error")
    void logsStandardOutputAtInfo() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, false);

        writer.append("error: x\n");
        writer.finish();

        assertThat(log.entries()).containsExactly("INFO|error: x");
    }

    @Test
    @DisplayName("null appendable text is the four-character string null")
    void appendsNullText() {
        final TestProviders.RecordingLog log = new TestProviders.RecordingLog();
        final LogLineWriter writer = new LogLineWriter(log, true);

        writer.append((CharSequence) null).append('\n');
        writer.append(null, 1, 3).append('\n');
        writer.finish();

        assertThat(log.entries()).containsExactly("INFO|null", "INFO|ul");
    }

    @Test
    @DisplayName("an invalid append range and appends after finish are rejected")
    void rejectsInvalidLifecycleOperations() {
        final LogLineWriter writer = new LogLineWriter(new TestProviders.RecordingLog(), true);

        assertThatThrownBy(() -> writer.append("abc", 2, 1))
                .isInstanceOf(IndexOutOfBoundsException.class);
        writer.finish();

        assertAll(
                () -> assertThatThrownBy(() -> writer.append("x"))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> writer.append('x'))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> writer.append("x", 0, 1))
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("the writer rejects a null Maven log")
    void rejectsNullLog() {
        assertThatThrownBy(() -> new LogLineWriter(null, true))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("log");
    }
}
