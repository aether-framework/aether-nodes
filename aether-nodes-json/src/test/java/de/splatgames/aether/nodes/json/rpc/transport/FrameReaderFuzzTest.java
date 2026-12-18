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

package de.splatgames.aether.nodes.json.rpc.transport;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fuzzes bounded frame scanning and write-then-read round trips for both grammars.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FrameReaderFuzzTest {

    /**
     * Small limits keep regression and fuzz iterations bounded.
     */
    @NotNull
    private static final TransportLimits LIMITS = TransportLimits.defaults()
            .withMaxMessageBytes(1_024)
            .withMaxHeaderLineBytes(64)
            .withMaxHeaders(4);

    @FuzzTest
    @DisplayName("content-length scanning is total under bounded limits")
    void contentLengthIsTotal(@NotNull final byte @NotNull [] data) {
        scan(data, Framing.CONTENT_LENGTH);
        assertNamedContentSeed(data);
    }

    @FuzzTest
    @DisplayName("newline-delimited scanning is total under bounded limits")
    void newlineDelimitedIsTotal(@NotNull final byte @NotNull [] data) {
        scan(data, Framing.NEWLINE_DELIMITED);
        assertNamedNewlineSeed(data);
    }

    @FuzzTest
    @DisplayName("payload lists written by either framing read back byte-for-byte")
    void writeThenReadRoundTrips(@NotNull final FuzzedDataProvider provider) {
        final byte[] data = provider.consumeRemainingAsBytes();
        if (data.length == 0) {
            return;
        }
        final Framing framing = (data[0] & 1) == 0 ? Framing.CONTENT_LENGTH : Framing.NEWLINE_DELIMITED;
        final List<byte[]> payloads = payloads(data, framing);
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final StreamTransport writer = StreamTransport.of(InputStream.nullInputStream(), output, framing, LIMITS);
        try {
            for (final byte[] payload : payloads) {
                writer.send(payload);
            }
            final StreamTransport reader = StreamTransport.of(
                    new ByteArrayInputStream(output.toByteArray()),
                    OutputStreams.nullOutput(),
                    framing,
                    LIMITS);
            for (final byte[] payload : payloads) {
                assertThat(reader.receive()).containsExactly(payload);
            }
            assertThat(reader.receive()).isNull();
        } catch (final IOException exception) {
            fail("in-memory round trip failed", exception);
        }
        if (java.util.Arrays.equals(data, new byte[] {0, 2, 2, '{', '}', 2, '[', ']'})) {
            assertThat(payloads).hasSize(3);
            assertThat(payloads.get(0)).containsExactly('{', '}');
            assertThat(payloads.get(1)).containsExactly('[', ']');
        }
        if (java.util.Arrays.equals(data, new byte[] {1, 2, 2, '{', '}', 3, 'a', '\n', 'b'})) {
            assertThat(payloads).hasSize(3);
            assertThat(payloads.get(0)).containsExactly('{', '}');
            assertThat(payloads.get(1)).containsExactly('a', ' ', 'b');
        }
    }

    /**
     * Scans until clean end or a fatal framing failure and checks every recoverable result.
     *
     * @param data the arbitrary wire bytes
     * @param framing the grammar under test
     */
    private static void scan(@NotNull final byte @NotNull [] data,
            @NotNull final Framing framing) {
        final StreamTransport transport = StreamTransport.of(
                new ByteArrayInputStream(data),
                OutputStreams.nullOutput(),
                framing,
                LIMITS);
        long payloadBytes = 0L;
        int calls = 0;
        boolean terminated = false;
        try {
            while (calls <= data.length + 1) {
                calls++;
                try {
                    final byte[] payload = transport.receive();
                    if (payload == null) {
                        terminated = true;
                        break;
                    }
                    assertThat(payload.length).isLessThanOrEqualTo(1_024);
                    payloadBytes += payload.length;
                } catch (final RejectedFrameException exception) {
                    assertThat(exception.code()).isIn(RpcCodes.MESSAGE_TOO_LARGE, RpcCodes.UNSUPPORTED_CHARSET);
                    assertThat(exception.declaredBytes()).isNotNegative();
                } catch (final FramingException exception) {
                    assertThat(exception.code()).isIn(RpcCodes.MALFORMED_FRAME, RpcCodes.MISSING_CONTENT_LENGTH);
                    terminated = true;
                    break;
                }
            }
        } catch (final IOException exception) {
            fail("byte-array input produced an unexpected I/O failure", exception);
        }
        assertThat(terminated).as("scan must end at clean end or a fatal framing failure").isTrue();
        assertThat(calls).isLessThanOrEqualTo(data.length + 2);
        assertThat(payloadBytes).isLessThanOrEqualTo(data.length);
    }

    /**
     * Builds a small deterministic payload list from front-to-back corpus bytes.
     *
     * @param data the non-empty corpus bytes
     * @param framing the selected framing
     * @return one to eight bounded payloads
     */
    @NotNull
    private static List<byte[]> payloads(@NotNull final byte @NotNull [] data,
            @NotNull final Framing framing) {
        final List<byte[]> payloads = new ArrayList<>();
        final int wanted = data.length > 1 ? Byte.toUnsignedInt(data[1]) % 8 + 1 : 1;
        int index = 2;
        for (int item = 0; item < wanted; item++) {
            final int available = Math.max(0, data.length - index);
            final int requested = available == 0 ? 0 : Byte.toUnsignedInt(data[index]) % 17;
            if (available > 0) {
                index++;
            }
            final int length = Math.min(requested, Math.max(0, data.length - index));
            byte[] payload = java.util.Arrays.copyOfRange(data, index, index + length);
            index += length;
            if (framing == Framing.NEWLINE_DELIMITED) {
                if (payload.length == 0) {
                    payload = new byte[] {'{'};
                }
                for (int byteIndex = 0; byteIndex < payload.length; byteIndex++) {
                    if (payload[byteIndex] == '\n') {
                        payload[byteIndex] = ' ';
                    }
                }
                if (payload[payload.length - 1] == '\r') {
                    payload[payload.length - 1] = ' ';
                }
            }
            payloads.add(payload);
        }
        return payloads;
    }

    /**
     * Proves named content-length seeds reach their intended valid or failure shape.
     *
     * @param data the arbitrary bytes or an exact named seed
     */
    private static void assertNamedContentSeed(@NotNull final byte @NotNull [] data) {
        final String text = new String(data, StandardCharsets.ISO_8859_1);
        if (text.equals("Content-Length: 2\r\n\r\n{}")
                || text.equals("content-length: 2\r\n\r\n{}")) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.CONTENT_LENGTH, LIMITS);
            try {
                assertThat(transport.receive()).containsExactly('{', '}');
            } catch (final IOException exception) {
                fail("valid seed was rejected", exception);
            }
        }
        if (text.startsWith("Content-Type: x; charset=latin1")) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.CONTENT_LENGTH, LIMITS);
            try {
                transport.receive();
                fail("latin1 seed was accepted");
            } catch (final RejectedFrameException exception) {
                assertThat(exception.code()).isSameAs(RpcCodes.UNSUPPORTED_CHARSET);
            } catch (final IOException exception) {
                fail("latin1 seed reached the wrong failure", exception);
            }
        }
        if (text.equals("Content-Length: 1025\r\n\r\n" + "x".repeat(1_025))) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.CONTENT_LENGTH, LIMITS);
            try {
                transport.receive();
                fail("oversized seed was accepted");
            } catch (final RejectedFrameException exception) {
                assertThat(exception.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE);
                assertThat(exception.declaredBytes()).isEqualTo(1_025);
            } catch (final IOException exception) {
                fail("oversized seed reached the wrong failure", exception);
            }
        }
        if (text.equals("Content-Length: 10\r\n\r\nabc")) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.CONTENT_LENGTH, LIMITS);
            try {
                transport.receive();
                fail("truncated-body seed was accepted");
            } catch (final FramingException exception) {
                assertThat(exception.code()).isSameAs(RpcCodes.MALFORMED_FRAME);
            } catch (final IOException exception) {
                fail("truncated-body seed reached the wrong failure", exception);
            }
        }
        if (java.util.Arrays.equals(data, new byte[] {0, (byte) 0x80, '\r', 7})) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.CONTENT_LENGTH, LIMITS);
            try {
                transport.receive();
                fail("garbage seed was accepted");
            } catch (final FramingException exception) {
                assertThat(exception.code()).isSameAs(RpcCodes.MALFORMED_FRAME);
            } catch (final IOException exception) {
                fail("garbage seed reached the wrong failure", exception);
            }
        }
    }

    /**
     * Proves named newline seeds reach valid and oversized-line shapes.
     *
     * @param data the arbitrary bytes or an exact named seed
     */
    private static void assertNamedNewlineSeed(@NotNull final byte @NotNull [] data) {
        if (java.util.Arrays.equals(data, "{}\n".getBytes(StandardCharsets.US_ASCII))) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.NEWLINE_DELIMITED, LIMITS);
            try {
                assertThat(transport.receive()).containsExactly('{', '}');
            } catch (final IOException exception) {
                fail("valid newline seed was rejected", exception);
            }
        }
        if (java.util.Arrays.equals(data, ("x".repeat(1_025) + "\n{}\n").getBytes(StandardCharsets.US_ASCII))) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.NEWLINE_DELIMITED, LIMITS);
            try {
                transport.receive();
                fail("oversized newline seed was accepted");
            } catch (final RejectedFrameException exception) {
                assertThat(exception.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE);
                assertThat(exception.declaredBytes()).isEqualTo(1_025);
                try {
                    assertThat(transport.receive()).containsExactly('{', '}');
                } catch (final IOException continuation) {
                    fail("oversized newline seed did not preserve its next frame", continuation);
                }
            } catch (final IOException exception) {
                fail("oversized newline seed reached the wrong failure", exception);
            }
        }
        if (java.util.Arrays.equals(data, new byte[] {0, (byte) 0x80, '\n'})) {
            final StreamTransport transport = StreamTransport.of(
                    new ByteArrayInputStream(data), OutputStreams.nullOutput(), Framing.NEWLINE_DELIMITED, LIMITS);
            try {
                assertThat(transport.receive()).containsExactly(0, -128);
            } catch (final IOException exception) {
                fail("binary newline seed was rejected", exception);
            }
        }
    }

    /**
     * Supplies a reusable sink without exposing it as mutable state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OutputStreams {

        /**
         * Prevents construction of the sink container.
         */
        private OutputStreams() {
        }

        /**
         * Returns an output stream that discards all bytes.
         *
         * @return the JDK null output stream
         */
        @NotNull
        private static java.io.OutputStream nullOutput() {
            return java.io.OutputStream.nullOutputStream();
        }
    }
}
