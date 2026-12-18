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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.build.UnitReport;
import de.splatgames.aether.nodes.driver.build.UnitStatus;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-event record shapes, lifecycle and sticky I/O failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildEventWriterTest {

    @Test
    @DisplayName("writes artifact timing and exit records with fixed key order")
    void writesAllEventKinds() {
        final TrackingWriter out = new TrackingWriter(0);
        final BuildEventWriter writer = BuildEventWriter.of(out);

        writer.artifact(OutputPath.of("classes/Main.class"), new UnitId("src", "Main.calc"), OutputKind.CLASS);
        writer.unit(new UnitReport(
                new UnitId("src", "Main.calc"),
                UnitStatus.COMPILED,
                List.of(new RebuildReason.SourceChanged()),
                Duration.ofSeconds(7L)));
        writer.timing("parse", Duration.ofNanos(1_500_000L));
        assertThat(writer.toString()).isEqualTo("BuildEventWriter[events=3, exited=false]");
        writer.exit(ExitCode.COMPILATION_FAILED);

        final String expected = "{\"type\":\"artifact\",\"version\":1,\"path\":\"classes/Main.class\","
                + "\"unit\":\"src:Main.calc\",\"kind\":\"class\"}\n"
                + "{\"type\":\"unit\",\"version\":1,\"unit\":\"src:Main.calc\",\"status\":\"compiled\","
                + "\"reasons\":[\"source-changed\"]}\n"
                + "{\"type\":\"timing\",\"version\":1,\"phase\":\"parse\",\"nanos\":1500000}\n"
                + "{\"type\":\"exit\",\"version\":1,\"code\":1,\"status\":\"compilation-failed\"}\n";
        assertAll(
                () -> assertThat(out.content()).isEqualTo(expected),
                () -> assertThat(out.writes()).isEqualTo(4),
                () -> assertThat(out.flushes()).isEqualTo(1),
                () -> assertThat(out.closed()).isFalse(),
                () -> assertThat(writer.toString()).isEqualTo("BuildEventWriter[events=4, exited=true]"));
    }

    @Test
    @DisplayName("spells executable and cancelled event values literally")
    void spellsOpenEnumsMechanically() {
        final StringWriter out = new StringWriter();
        final BuildEventWriter writer = BuildEventWriter.of(out);

        writer.artifact(OutputPath.of("bin/tool"), new UnitId("src", "tool.calc"), OutputKind.EXECUTABLE);
        writer.exit(ExitCode.CANCELLED);

        assertThat(out.toString()).isEqualTo("""
                {"type":"artifact","version":1,"path":"bin/tool","unit":"src:tool.calc","kind":"executable"}
                {"type":"exit","version":1,"code":130,"status":"cancelled"}
                """);
    }

    @Test
    @DisplayName("escapes Unicode separators in event text")
    void escapesUnicodeSeparators() {
        final StringWriter out = new StringWriter();
        final BuildEventWriter writer = BuildEventWriter.of(out);
        final String phase = "front" + (char) 0x2028 + "end";

        writer.timing(phase, Duration.ZERO);

        assertThat(out.toString())
                .isEqualTo("{\"type\":\"timing\",\"version\":1,\"phase\":\"front\\u2028end\",\"nanos\":0}\n");
    }

    @Test
    @DisplayName("saturates durations whose nanoseconds exceed a signed long")
    void saturatesLargeDuration() {
        final StringWriter out = new StringWriter();
        final BuildEventWriter writer = BuildEventWriter.of(out);

        writer.timing("link", Duration.ofSeconds(Long.MAX_VALUE));

        assertThat(out.toString()).isEqualTo(
                "{\"type\":\"timing\",\"version\":1,\"phase\":\"link\",\"nanos\":9223372036854775807}\n");
    }

    @Test
    @DisplayName("rejects empty phases and negative durations before writing")
    void rejectsInvalidTiming() {
        final StringWriter out = new StringWriter();
        final BuildEventWriter writer = BuildEventWriter.of(out);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> writer.timing("", Duration.ZERO))
                        .withMessageContaining("phase"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> writer.timing("parse", Duration.ofNanos(-1)))
                        .withMessageContaining("negative"),
                () -> assertThat(out.toString()).isEmpty());
    }

    @Test
    @DisplayName("the exit record makes every later event illegal")
    void rejectsEventsAfterExit() {
        final BuildEventWriter writer = BuildEventWriter.of(new StringWriter());
        writer.exit(ExitCode.SUCCESS);

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.artifact(
                                OutputPath.of("a"), new UnitId("r", "a"), OutputKind.OTHER))
                        .withMessage("exit already written"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.timing("parse", Duration.ZERO))
                        .withMessage("exit already written"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.unit(new UnitReport(
                                new UnitId("r", "a"), UnitStatus.CACHED, List.of(), Duration.ZERO)))
                        .withMessage("exit already written"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.exit(ExitCode.SUCCESS))
                        .withMessage("exit already written"));
    }

    @Test
    @DisplayName("the first I/O failure is sticky and prevents later writes")
    void retainsFirstIoFailure() {
        final TrackingWriter out = new TrackingWriter(2);
        final BuildEventWriter writer = BuildEventWriter.of(out);
        writer.artifact(OutputPath.of("a"), new UnitId("r", "a"), OutputKind.OTHER);

        final UncheckedIOException first = catchThrowableOfType(
                () -> writer.timing("parse", Duration.ZERO), UncheckedIOException.class);
        final UncheckedIOException later = catchThrowableOfType(
                () -> writer.artifact(OutputPath.of("b"), new UnitId("r", "b"), OutputKind.OTHER),
                UncheckedIOException.class);

        assertAll(
                () -> assertThat(first).isNotNull(),
                () -> assertThat(later).isNotNull(),
                () -> assertThat(later).isNotSameAs(first),
                () -> assertThat(later.getCause()).isSameAs(first.getCause()),
                () -> assertThat(out.writes()).isEqualTo(2),
                () -> assertThat(out.content()).isEqualTo(
                        "{\"type\":\"artifact\",\"version\":1,\"path\":\"a\",\"unit\":\"r:a\",\"kind\":\"other\"}\n"));
    }

    @Test
    @DisplayName("all non-null public arguments reject null by name")
    void rejectsNullArguments() {
        final BuildEventWriter writer = BuildEventWriter.of(new StringWriter());
        final OutputPath path = OutputPath.of("a");
        final UnitId unit = new UnitId("r", "a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BuildEventWriter.of(null))
                        .withMessage("out"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.artifact(null, unit, OutputKind.OTHER))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.artifact(path, null, OutputKind.OTHER))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.artifact(path, unit, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.unit(null))
                        .withMessage("report"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.timing(null, Duration.ZERO))
                        .withMessage("phase"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.timing("parse", null))
                        .withMessage("duration"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.exit(null))
                        .withMessage("code"));
    }

    /**
     * Records destination calls and optionally fails one write operation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingWriter extends Writer {

        /**
         * Accumulates successfully written text.
         */
        @NotNull
        private final StringBuilder content = new StringBuilder();

        /**
         * One-based write call that throws, or zero for no failure.
         */
        private final int failingWrite;

        /**
         * Stable exception instance thrown by the configured write.
         */
        @NotNull
        private final IOException failure = new IOException("destination failed");

        /**
         * Number of attempted write calls.
         */
        private int writes;

        /**
         * Number of flush calls.
         */
        private int flushes;

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Creates a tracking destination.
         *
         * @param failingWrite one-based write to reject, or zero
         */
        private TrackingWriter(final int failingWrite) {
            this.failingWrite = failingWrite;
        }

        /**
         * Records or rejects one write operation.
         *
         * @param characters source characters
         * @param offset first source offset
         * @param length number of characters
         * @throws IOException on the configured failing operation
         */
        @Override
        public void write(@NotNull final char[] characters, final int offset, final int length) throws IOException {
            this.writes++;
            if (this.writes == this.failingWrite) {
                throw this.failure;
            }
            this.content.append(characters, offset, length);
        }

        /**
         * Records a flush without changing buffered text.
         */
        @Override
        public void flush() {
            this.flushes++;
        }

        /**
         * Records caller ownership violations.
         */
        @Override
        public void close() {
            this.closed = true;
        }

        /**
         * Returns all text accepted so far.
         *
         * @return accumulated output
         */
        @NotNull
        private String content() {
            return this.content.toString();
        }

        /**
         * Returns the number of attempted write operations.
         *
         * @return write call count
         */
        private int writes() {
            return this.writes;
        }

        /**
         * Returns the number of flush operations.
         *
         * @return flush call count
         */
        private int flushes() {
            return this.flushes;
        }

        /**
         * Reports whether the destination was closed.
         *
         * @return {@code true} after a close call
         */
        private boolean closed() {
            return this.closed;
        }
    }
}
