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

import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies newline-delimited stream framing and recoverable line-size rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StreamTransportNewlineTest {

    @Test
    @DisplayName("receive skips empty lines, strips CR, and returns an unterminated final line")
    void receivesNonEmptyLines() throws IOException {
        final StreamTransport transport = reader("{}\n\n\r\n{\"a\":1}\r\n[1]");

        assertAll(
                () -> assertThat(text(transport.receive())).isEqualTo("{}"),
                () -> assertThat(text(transport.receive())).isEqualTo("{\"a\":1}"),
                () -> assertThat(text(transport.receive())).isEqualTo("[1]"),
                () -> assertThat(transport.receive()).isNull());
    }

    @Test
    @DisplayName("line size accepts the boundary including a stripped CR and rejects one over")
    void enforcesLineLimitAndContinues() throws IOException {
        final TransportLimits limits = TransportLimits.defaults().withMaxMessageBytes(3);
        final StreamTransport transport = StreamTransport.of(
                new ByteArrayInputStream("abc\nabc\r\nabcd\n{}\n".getBytes(StandardCharsets.UTF_8)),
                ByteArrayOutputStream.nullOutputStream(),
                Framing.NEWLINE_DELIMITED,
                limits);

        assertThat(text(transport.receive())).isEqualTo("abc");
        assertThat(text(transport.receive())).isEqualTo("abc");
        final RejectedFrameException failure = assertThrows(RejectedFrameException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE),
                () -> assertThat(failure.declaredBytes()).isEqualTo(4),
                () -> assertThat(text(transport.receive())).isEqualTo("{}"));
    }

    @Test
    @DisplayName("an oversized final unterminated line is rejected once and then ends")
    void rejectsOversizedLineAtEnd() throws IOException {
        final StreamTransport transport = StreamTransport.of(
                new ByteArrayInputStream("abcd".getBytes(StandardCharsets.UTF_8)),
                ByteArrayOutputStream.nullOutputStream(),
                Framing.NEWLINE_DELIMITED,
                TransportLimits.defaults().withMaxMessageBytes(3));

        final RejectedFrameException failure = assertThrows(RejectedFrameException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.declaredBytes()).isEqualTo(4),
                () -> assertThat(transport.receive()).isNull());
    }

    @Test
    @DisplayName("send appends one LF and rejects payloads that newline framing cannot preserve")
    void sendsAndValidatesLines() throws IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final StreamTransport transport = StreamTransport.of(
                InputStream.nullInputStream(),
                output,
                Framing.NEWLINE_DELIMITED,
                TransportLimits.defaults());

        transport.send("{}".getBytes(StandardCharsets.UTF_8));
        final int before = output.size();
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> transport.send(new byte[0]))
                        .withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> transport.send("{\n}".getBytes(StandardCharsets.UTF_8)))
                        .withMessageContaining("LF"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> transport.send("{}\r".getBytes(StandardCharsets.UTF_8)))
                        .withMessageContaining("CR"),
                () -> assertThat(output.size()).isEqualTo(before),
                () -> assertThat(output.toString(StandardCharsets.UTF_8)).isEqualTo("{}\n"));
    }

    @Test
    @DisplayName("a written payload sequence reads back byte-for-byte in order")
    void roundTripsPayloadSequence() throws IOException {
        final List<byte[]> payloads = List.of(
                "{}".getBytes(StandardCharsets.UTF_8),
                "[1]".getBytes(StandardCharsets.UTF_8),
                "ä".getBytes(StandardCharsets.UTF_8));
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final StreamTransport writer = StreamTransport.of(
                InputStream.nullInputStream(),
                output,
                Framing.NEWLINE_DELIMITED,
                TransportLimits.defaults());
        for (final byte[] payload : payloads) {
            writer.send(payload);
        }
        final StreamTransport reader = StreamTransport.of(
                new ByteArrayInputStream(output.toByteArray()),
                ByteArrayOutputStream.nullOutputStream(),
                Framing.NEWLINE_DELIMITED,
                TransportLimits.defaults());
        for (final byte[] payload : payloads) {
            assertThat(reader.receive()).containsExactly(payload);
        }
        assertThat(reader.receive()).isNull();
    }

    /**
     * Creates a receive-only newline-delimited transport.
     *
     * @param wire the exact UTF-8 wire text
     * @return the transport
     */
    @NotNull
    private static StreamTransport reader(@NotNull final String wire) {
        return StreamTransport.of(
                new ByteArrayInputStream(wire.getBytes(StandardCharsets.UTF_8)),
                ByteArrayOutputStream.nullOutputStream(),
                Framing.NEWLINE_DELIMITED,
                TransportLimits.defaults());
    }

    /**
     * Converts one required payload to UTF-8.
     *
     * @param payload the required payload
     * @return its UTF-8 text
     */
    @NotNull
    private static String text(@NotNull final byte @NotNull [] payload) {
        return new String(payload, StandardCharsets.UTF_8);
    }
}
