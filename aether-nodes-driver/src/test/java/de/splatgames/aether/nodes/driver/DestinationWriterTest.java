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

package de.splatgames.aether.nodes.driver;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies sticky, ownership-aware destination writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DestinationWriterTest {

    @Test
    @DisplayName("records the first failure and makes every later operation a no-op")
    void recordsFirstFailure() {
        final IOException expected = new IOException("append failed");
        final FailingAppendable target = new FailingAppendable(expected);
        final DestinationWriter writer = DestinationWriter.appendable(target, "test stream");

        assertAll(
                () -> assertThatCode(() -> writer.write("first", 0, 5)).doesNotThrowAnyException(),
                () -> assertThatCode(() -> writer.write(new char[] {'x'}, 0, 1)).doesNotThrowAnyException(),
                () -> assertThatCode(writer::flush).doesNotThrowAnyException(),
                () -> assertThatCode(writer::close).doesNotThrowAnyException(),
                () -> assertThat(writer.failure()).isSameAs(expected),
                () -> assertThat(writer.display()).isEqualTo("test stream"),
                () -> assertThat(target.calls()).isEqualTo(1));
    }

    @Test
    @DisplayName("records an unchecked append failure without letting it escape")
    void recordsUncheckedAppendFailure() {
        final DestinationWriter writer = DestinationWriter.appendable(CharBuffer.allocate(1), "buffer");

        assertAll(
                () -> assertThatCode(() -> writer.write("xy", 0, 2)).doesNotThrowAnyException(),
                () -> assertThatCode(writer::flush).doesNotThrowAnyException(),
                () -> assertThatCode(writer::close).doesNotThrowAnyException(),
                () -> assertThat(writer.failure()).isInstanceOf(IOException.class)
                        .hasCauseInstanceOf(java.nio.BufferOverflowException.class));
    }

    @Test
    @DisplayName("records a PrintStream error indicator after flushing")
    void recordsPrintStreamErrorIndicator() {
        try (PrintStream target = new PrintStream(new FailingOutputStream(), true, StandardCharsets.UTF_8)) {
            final DestinationWriter writer = DestinationWriter.appendable(target, "standard output");

            writer.write("x", 0, 1);
            writer.flush();

            assertAll(
                    () -> assertThat(target.checkError()).isTrue(),
                    () -> assertThat(writer.failure()).isInstanceOf(IOException.class),
                    () -> assertThatCode(writer::close).doesNotThrowAnyException());
        }
    }

    @Test
    @DisplayName("flushes but does not close caller-owned writers")
    void flushesCallerOwnedWriter() {
        final TrackingWriter target = new TrackingWriter();
        final DestinationWriter writer = DestinationWriter.appendable(target, "caller");

        writer.write("abc", 0, 3);
        writer.close();
        writer.close();

        assertAll(
                () -> assertThat(target.toString()).isEqualTo("abc"),
                () -> assertThat(target.flushes()).isEqualTo(1),
                () -> assertThat(target.closes()).isZero(),
                () -> assertThat(writer.failure()).isNull());
    }

    @Test
    @DisplayName("closes owned writers exactly once")
    void closesOwnedWriter() {
        final TrackingWriter target = new TrackingWriter();
        final DestinationWriter writer = DestinationWriter.owned(target, "file");

        writer.write(new char[] {'a', 'b', 'c'}, 1, 2);
        writer.close();
        writer.close();

        assertAll(
                () -> assertThat(target.toString()).isEqualTo("bc"),
                () -> assertThat(target.closes()).isEqualTo(1),
                () -> assertThat(writer.failure()).isNull());
    }

    @Test
    @DisplayName("closes an owned writer after its first write failure")
    void closesFailedOwnedWriter() {
        final FailingWriter target = new FailingWriter();
        final DestinationWriter writer = DestinationWriter.owned(target, "file");

        writer.write("x", 0, 1);
        writer.close();
        writer.close();

        assertAll(
                () -> assertThat(writer.failure()).hasMessage("write failed"),
                () -> assertThat(target.closes()).isEqualTo(1));
    }

    /**
     * Appendable that fails once and counts attempted appends.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingAppendable implements Appendable {

        /**
         * Failure returned by every attempted append.
         */
        @NotNull
        private final IOException failure;

        /**
         * Number of append calls.
         */
        private int calls;

        /**
         * Creates one failure target.
         *
         * @param failure expected failure
         */
        private FailingAppendable(@NotNull final IOException failure) {
            this.failure = failure;
        }

        /**
         * Fails one complete sequence append.
         *
         * @param sequence ignored text
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence) throws IOException {
            this.calls++;
            throw this.failure;
        }

        /**
         * Fails one ranged sequence append.
         *
         * @param sequence ignored text
         * @param start ignored start
         * @param end ignored end
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(@NotNull final CharSequence sequence,
                final int start,
                final int end) throws IOException {
            this.calls++;
            throw this.failure;
        }

        /**
         * Fails one character append.
         *
         * @param character ignored character
         * @return never returns normally
         * @throws IOException always
         */
        @NotNull
        @Override
        public Appendable append(final char character) throws IOException {
            this.calls++;
            throw this.failure;
        }

        /**
         * Returns the number of attempted appends.
         */
        private int calls() {
            return this.calls;
        }
    }

    /**
     * Owned writer that fails writes and records close calls.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingWriter extends Writer {

        /**
         * Number of close calls.
         */
        private int closes;

        /**
         * Rejects every character range.
         *
         * @param characters ignored characters
         * @param offset ignored offset
         * @param length ignored length
         * @throws IOException always
         */
        @Override
        public void write(@NotNull final char[] characters, final int offset, final int length) throws IOException {
            throw new IOException("write failed");
        }

        /**
         * Does nothing because no bytes are buffered.
         */
        @Override
        public void flush() {
            // Nothing to flush.
        }

        /**
         * Records one close call.
         */
        @Override
        public void close() {
            this.closes++;
        }

        /**
         * Returns close count.
         */
        private int closes() {
            return this.closes;
        }
    }

    /**
     * Writer that exposes flush and close counts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TrackingWriter extends Writer {

        /**
         * Captures written text.
         */
        @NotNull
        private final StringWriter text = new StringWriter();

        /**
         * Number of flush calls.
         */
        private int flushes;

        /**
         * Number of close calls.
         */
        private int closes;

        /**
         * Captures one character range.
         *
         * @param characters source characters
         * @param offset first source index
         * @param length character count
         */
        @Override
        public void write(@NotNull final char[] characters, final int offset, final int length) {
            this.text.write(characters, offset, length);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void flush() {
            this.flushes++;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            this.closes++;
        }

        /**
         * Returns flush count.
         */
        private int flushes() {
            return this.flushes;
        }

        /**
         * Returns close count.
         */
        private int closes() {
            return this.closes;
        }

        /**
         * Returns captured text.
         *
         * @return captured text
         */
        @NotNull
        @Override
        public String toString() {
            return this.text.toString();
        }
    }

    /**
     * Output stream that rejects every byte to make {@link PrintStream} retain its error indicator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingOutputStream extends OutputStream {

        /**
         * Rejects one byte.
         *
         * @param value ignored byte value
         * @throws IOException always
         */
        @Override
        public void write(final int value) throws IOException {
            throw new IOException("output failed");
        }
    }
}
