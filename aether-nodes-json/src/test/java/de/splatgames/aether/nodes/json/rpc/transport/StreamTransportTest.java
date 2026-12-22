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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies content-length framing, resynchronization, stream lifecycle, and exact writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StreamTransportTest {

    /**
     * Empty sink used by receive-only tests.
     */
    @NotNull
    private static final OutputStream NULL_OUT = OutputStream.nullOutputStream();

    @Test
    @DisplayName("send writes UTF-8 byte lengths, exact frames, and one flush")
    void sendsExactFramesAndFlushes() throws IOException {
        final CountingOutputStream output = new CountingOutputStream();
        final StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), output);
        final byte[] unicode = "{\"x\":\"ä𐐀\"}".getBytes(StandardCharsets.UTF_8);

        transport.send("{}".getBytes(StandardCharsets.UTF_8));
        transport.send(unicode);

        assertAll(
                () -> assertThat(output.text()).isEqualTo(
                        "Content-Length: 2\r\n\r\n{}Content-Length: 14\r\n\r\n{\"x\":\"ä𐐀\"}"),
                () -> assertThat(output.flushes()).isEqualTo(2),
                () -> assertThat(transport.framing()).isSameAs(Framing.CONTENT_LENGTH),
                () -> assertThat(transport.limits()).isSameAs(TransportLimits.defaults()),
                () -> assertThat(transport.toString()).isEqualTo("StreamTransport[CONTENT_LENGTH]"));
    }

    @Test
    @DisplayName("header names are ASCII case-insensitive and bare LF is accepted")
    void acceptsHeaderCaseAndBareLf() throws IOException {
        final StreamTransport transport = transport(
                "content-length: 2\r\n\r\n{}CONTENT-LENGTH: 2\n\n[]",
                TransportLimits.defaults());

        assertAll(
                () -> assertThat(utf8(transport.receive())).isEqualTo("{}"),
                () -> assertThat(utf8(transport.receive())).isEqualTo("[]"),
                () -> assertThat(transport.receive()).isNull());
    }

    @Test
    @DisplayName("whitespace before the content-length colon leaves the required header missing")
    void doesNotTrimHeaderNames() {
        final StreamTransport transport = transport("Content-Length : 2\r\n\r\n{}", TransportLimits.defaults());

        final FramingException failure = assertThrows(FramingException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.code()).isSameAs(RpcCodes.MISSING_CONTENT_LENGTH),
                () -> assertThat(failure.getMessage()).isEqualTo("message header has no Content-Length"));
    }

    @Test
    @DisplayName("UTF-8 charset spellings and missing charsets are accepted")
    void acceptsUtf8Charsets() throws IOException {
        final StreamTransport transport = transport(
                "Content-Type: application/vscode-jsonrpc; charset=utf8\r\nContent-Length: 2\r\n\r\n{}"
                        + "Content-Type: x; charset=\"UTF-8\"\r\nContent-Length: 2\r\n\r\n[]"
                        + "Content-Type: application/json\r\nContent-Length: 2\r\n\r\n{}",
                TransportLimits.defaults());

        assertAll(
                () -> assertThat(utf8(transport.receive())).isEqualTo("{}"),
                () -> assertThat(utf8(transport.receive())).isEqualTo("[]"),
                () -> assertThat(utf8(transport.receive())).isEqualTo("{}"));
    }

    @Test
    @DisplayName("unsupported charsets discard exactly one body and preserve the next frame")
    void rejectsUnsupportedCharsetAndContinues() throws IOException {
        final StreamTransport transport = transport(
                "Content-Type: x; charset=latin1\r\nContent-Length: 2\r\n\r\n{}"
                        + "Content-Length: 2\r\n\r\n[]",
                TransportLimits.defaults());

        final RejectedFrameException failure = assertThrows(RejectedFrameException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.code()).isSameAs(RpcCodes.UNSUPPORTED_CHARSET),
                () -> assertThat(failure.declaredBytes()).isEqualTo(2),
                () -> assertThat(failure.getMessage()).isEqualTo("unsupported message charset `latin1`"),
                () -> assertThat(utf8(transport.receive())).isEqualTo("[]"));
    }

    @Test
    @DisplayName("invalid content lengths fail before body allocation")
    void rejectsInvalidContentLengths() {
        final String[] values = {"99999999999", "2147483648", "-1", "+2", "2 2", ""};
        for (final String value : values) {
            final StreamTransport transport = transport(
                    "Content-Length: " + value + "\r\n\r\n",
                    TransportLimits.defaults());
            final FramingException failure = assertThrows(FramingException.class, transport::receive);
            assertAll(
                    () -> assertThat(failure.code()).isSameAs(RpcCodes.MALFORMED_FRAME),
                    () -> assertThat(failure.getMessage()).contains("invalid Content-Length value"));
        }
    }

    @Test
    @DisplayName("oversized content-length bodies are consumed before one recoverable rejection")
    void rejectsOversizedBodyAndContinues() throws IOException {
        final TransportLimits limits = TransportLimits.defaults().withMaxMessageBytes(3);
        final StreamTransport transport = transport(
                "Content-Length: 4\r\n\r\nabcdContent-Length: 2\r\n\r\n{}",
                limits);

        final RejectedFrameException failure = assertThrows(RejectedFrameException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE),
                () -> assertThat(failure.declaredBytes()).isEqualTo(4),
                () -> assertThat(failure.getMessage())
                        .isEqualTo("message of 4 bytes exceeds the limit of 3 bytes"),
                () -> assertThat(utf8(transport.receive())).isEqualTo("{}"));
    }

    @Test
    @DisplayName("the default message bound rejects and drains a lazily generated 70-million-byte body")
    void rejectsDefaultLimitWithoutAllocatingClaimedBody() throws IOException {
        final byte[] header = "Content-Length: 70000000\r\n\r\n".getBytes(StandardCharsets.US_ASCII);
        final byte[] suffix = "Content-Length: 2\r\n\r\n{}".getBytes(StandardCharsets.US_ASCII);
        final StreamTransport transport = StreamTransport.of(
                new GeneratedBodyInputStream(header, 70_000_000, suffix),
                NULL_OUT);

        final RejectedFrameException failure = assertThrows(RejectedFrameException.class, transport::receive);
        assertAll(
                () -> assertThat(failure.declaredBytes()).isEqualTo(70_000_000L),
                () -> assertThat(failure.code()).isSameAs(RpcCodes.MESSAGE_TOO_LARGE),
                () -> assertThat(utf8(transport.receive())).isEqualTo("{}"));
    }

    @Test
    @DisplayName("equal repeated lengths are accepted and conflicting lengths are fatal")
    void handlesRepeatedContentLengths() throws IOException {
        final StreamTransport equal = transport(
                "Content-Length: 2\r\nContent-Length: 2\r\n\r\n{}",
                TransportLimits.defaults());
        final StreamTransport conflict = transport(
                "Content-Length: 2\r\nContent-Length: 3\r\n\r\n{}",
                TransportLimits.defaults());

        final FramingException failure = assertThrows(FramingException.class, conflict::receive);
        assertAll(
                () -> assertThat(utf8(equal.receive())).isEqualTo("{}"),
                () -> assertThat(failure.getMessage())
                        .isEqualTo("malformed message frame: conflicting Content-Length values 2 and 3"));
    }

    @Test
    @DisplayName("clean end repeats null while truncated header and body failures are sticky")
    void handlesEndOfStreamAndStickyFailures() throws IOException {
        final StreamTransport empty = StreamTransport.of(InputStream.nullInputStream(), NULL_OUT);
        final StreamTransport header = transport("Content-Len", TransportLimits.defaults());
        final StreamTransport body = transport("Content-Length: 10\r\n\r\nabc", TransportLimits.defaults());

        final FramingException headerFailure = assertThrows(FramingException.class, header::receive);
        final FramingException repeated = assertThrows(FramingException.class, header::receive);
        final FramingException bodyFailure = assertThrows(FramingException.class, body::receive);
        assertAll(
                () -> assertThat(empty.receive()).isNull(),
                () -> assertThat(empty.receive()).isNull(),
                () -> assertThat(repeated).isSameAs(headerFailure),
                () -> assertThat(headerFailure.getMessage())
                        .isEqualTo("malformed message frame: end of stream inside the message header"),
                () -> assertThat(bodyFailure.getMessage())
                        .isEqualTo("malformed message frame: end of stream after 3 of 10 body bytes"));
    }

    @Test
    @DisplayName("header line and header count limits accept the boundary and reject one over")
    void enforcesHeaderLimitsAtBoundaries() throws IOException {
        final TransportLimits limits = TransportLimits.defaults()
                .withMaxHeaderLineBytes(32)
                .withMaxHeaders(2);
        final String exactLine = "X:" + "a".repeat(30);
        final StreamTransport exact = transport(
                exactLine + "\r\nContent-Length: 2\r\n\r\n{}",
                limits);
        final StreamTransport longLine = transport(
                "X:" + "a".repeat(31) + "\r\nContent-Length: 2\r\n\r\n{}",
                limits);
        final StreamTransport tooMany = transport(
                "X: a\r\nY: b\r\nContent-Length: 2\r\n\r\n{}",
                limits);

        assertAll(
                () -> assertThat(utf8(exact.receive())).isEqualTo("{}"),
                () -> assertThat(assertThrows(FramingException.class, longLine::receive).getMessage())
                        .isEqualTo("malformed message frame: header line longer than 32 bytes"),
                () -> assertThat(assertThrows(FramingException.class, tooMany::receive).getMessage())
                        .isEqualTo("malformed message frame: more than 2 header lines"));
    }

    @Test
    @DisplayName("invalid header bytes and malformed lines report literal reasons")
    void rejectsMalformedHeaderLines() {
        final byte[] highByte = "X: ".getBytes(StandardCharsets.US_ASCII);
        final byte[] wire = new byte[highByte.length + 1];
        System.arraycopy(highByte, 0, wire, 0, highByte.length);
        wire[wire.length - 1] = (byte) 0x80;
        final StreamTransport high = StreamTransport.of(new ByteArrayInputStream(wire), NULL_OUT);
        final StreamTransport nul = StreamTransport.of(
                new ByteArrayInputStream(new byte[] {'X', ':', 0}), NULL_OUT);
        final StreamTransport carriage = transport("X: a\rb\n\n", TransportLimits.defaults());
        final StreamTransport carriageAtEnd = transport("X: a\r", TransportLimits.defaults());
        final StreamTransport noColon = transport("Header\r\n\r\n", TransportLimits.defaults());
        final StreamTransport noName = transport(": value\r\n\r\n", TransportLimits.defaults());

        assertAll(
                () -> assertThat(assertThrows(FramingException.class, high::receive).getMessage())
                        .contains("byte 0x80"),
                () -> assertThat(assertThrows(FramingException.class, nul::receive).getMessage())
                        .contains("byte 0x00"),
                () -> assertThat(assertThrows(FramingException.class, carriage::receive).getMessage())
                        .contains("byte 0x0D"),
                () -> assertThat(assertThrows(FramingException.class, carriageAtEnd::receive).getMessage())
                        .contains("end of stream inside the message header"),
                () -> assertThat(assertThrows(FramingException.class, noColon::receive).getMessage())
                        .contains("has no colon"),
                () -> assertThat(assertThrows(FramingException.class, noName::receive).getMessage())
                        .contains("has no name"));
    }

    @Test
    @DisplayName("an empty initial header is missing content length and tabs in values are trimmed")
    void handlesEmptyHeadersAndTabs() throws IOException {
        final StreamTransport empty = transport("\r\nContent-Length: 2\r\n\r\n{}", TransportLimits.defaults());
        final StreamTransport tabs = transport("Content-Length:\t2\t\r\n\r\n{}", TransportLimits.defaults());

        assertAll(
                () -> assertThat(assertThrows(FramingException.class, empty::receive).code())
                        .isSameAs(RpcCodes.MISSING_CONTENT_LENGTH),
                () -> assertThat(utf8(tabs.receive())).isEqualTo("{}"));
    }

    @Test
    @DisplayName("zero-length bodies are payloads and body header-like bytes remain unchanged")
    void returnsZeroAndHeaderLikeBodies() throws IOException {
        final String body = "x\r\n\r\nContent-Length: 2";
        final byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        final StreamTransport transport = transport(
                "Content-Length: 0\r\n\r\nContent-Length: " + bodyBytes.length + "\r\n\r\n" + body,
                TransportLimits.defaults());

        assertAll(
                () -> assertThat(transport.receive()).isEmpty(),
                () -> assertThat(utf8(transport.receive())).isEqualTo(body));
    }

    @Test
    @DisplayName("two frames in one chunk and one-byte reads produce the same payloads")
    void handlesBufferBoundaries() throws IOException {
        final byte[] wire = "Content-Length: 2\r\n\r\n{}Content-Length: 2\r\n\r\n[]"
                .getBytes(StandardCharsets.US_ASCII);
        final StreamTransport chunked = StreamTransport.of(new ByteArrayInputStream(wire), NULL_OUT);
        final StreamTransport single = StreamTransport.of(new OneByteInputStream(wire), NULL_OUT);

        assertAll(
                () -> assertThat(utf8(chunked.receive())).isEqualTo("{}"),
                () -> assertThat(utf8(chunked.receive())).isEqualTo("[]"),
                () -> assertThat(utf8(single.receive())).isEqualTo("{}"),
                () -> assertThat(utf8(single.receive())).isEqualTo("[]"));
    }

    @Test
    @DisplayName("a large declaration truncated after ten bytes fails with the received count")
    void truncatedLargeDeclarationDoesNotNeedFullAllocation() {
        final StreamTransport transport = transport(
                "Content-Length: 60000000\r\n\r\n0123456789",
                TransportLimits.defaults().withMaxMessageBytes(60_000_000));

        final FramingException failure = assertThrows(FramingException.class, transport::receive);
        assertThat(failure.getMessage())
                .isEqualTo("malformed message frame: end of stream after 10 of 60000000 body bytes");
    }

    @Test
    @DisplayName("a thousand seeded payloads write and read in original order")
    void roundTripsSeededPayloadSequence() throws IOException {
        final SplittableRandom random = new SplittableRandom(0x5a17c0deL);
        final List<byte[]> expected = new ArrayList<>();
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        final StreamTransport writer = StreamTransport.of(InputStream.nullInputStream(), bytes);
        for (int index = 0; index < 1_000; index++) {
            final byte[] payload = new byte[random.nextInt(0, 257)];
            random.nextBytes(payload);
            expected.add(payload);
            writer.send(payload);
        }
        final StreamTransport reader = StreamTransport.of(new ByteArrayInputStream(bytes.toByteArray()), NULL_OUT);
        for (final byte[] payload : expected) {
            assertThat(reader.receive()).containsExactly(payload);
        }
        assertThat(reader.receive()).isNull();
    }

    @Test
    @DisplayName("close is idempotent, receive ends, and send fails")
    void closeIsIdempotentAndChangesOperations() throws IOException {
        final StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), NULL_OUT);

        transport.close();
        transport.close();

        assertAll(
                () -> assertThat(transport.receive()).isNull(),
                () -> assertThatThrownBy(() -> transport.send(new byte[] {1}))
                        .isInstanceOf(IOException.class).hasMessage("transport is closed"));
    }

    @Test
    @DisplayName("close wakes a close-aware blocked read and receive returns null within two seconds")
    void closeWakesCloseAwareRead() throws Exception {
        final BlockingInputStream input = new BlockingInputStream(false);
        final StreamTransport transport = StreamTransport.of(input, NULL_OUT);
        final AtomicReference<byte[]> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread reader = Thread.ofPlatform().daemon().name("stream-close-reader").start(() -> {
            try {
                value.set(transport.receive());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        assertThat(input.entered().await(60, TimeUnit.SECONDS)).isTrue();

        transport.close();
        reader.join(60_000L);

        assertAll(
                () -> assertThat(reader.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(value.get()).isNull());
    }

    @Test
    @DisplayName("a complete frame returned after close is discarded")
    void discardsFrameReadAfterClose() throws Exception {
        final BlockingInputStream input = new BlockingInputStream(true);
        final StreamTransport transport = StreamTransport.of(input, NULL_OUT);
        final AtomicReference<byte[]> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread reader = Thread.ofPlatform().daemon().name("stream-discard-reader").start(() -> {
            try {
                value.set(transport.receive());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        assertThat(input.entered().await(60, TimeUnit.SECONDS)).isTrue();

        transport.close();
        reader.join(60_000L);

        assertAll(
                () -> assertThat(reader.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(value.get()).isNull());
    }

    @Test
    @DisplayName("close does not wait for a send blocked in the buffered output stream")
    void closeDoesNotWaitForBlockedSend() throws Exception {
        final BlockingOutputStream output = new BlockingOutputStream();
        final StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), output);
        final AtomicReference<Throwable> sendFailure = new AtomicReference<>();
        final AtomicReference<Throwable> closeFailure = new AtomicReference<>();
        final Thread sender = Thread.ofPlatform().daemon().name("stream-blocked-sender").start(() -> {
            try {
                transport.send(new byte[1_000_000]);
            } catch (final Throwable throwable) {
                sendFailure.set(throwable);
            }
        });
        assertThat(output.entered().await(60, TimeUnit.SECONDS)).isTrue();
        final Thread closer = Thread.ofPlatform().daemon().name("stream-concurrent-close").start(() -> {
            try {
                transport.close();
            } catch (final Throwable throwable) {
                closeFailure.set(throwable);
            }
        });

        closer.join(60_000L);
        final boolean closeFinished = !closer.isAlive();
        output.release();
        sender.join(60_000L);
        closer.join(60_000L);

        assertAll(
                () -> assertThat(closeFinished).isTrue(),
                () -> assertThat(sender.isAlive()).isFalse(),
                () -> assertThat(closer.isAlive()).isFalse(),
                () -> assertThat(sendFailure.get()).isNull(),
                () -> assertThat(closeFailure.get()).isNull());
    }

    @Test
    @DisplayName("close ends the output first, so a peer waiting for its end releases a blocked close of the input")
    void closeEndsTheOutputBeforeTheInput() throws Exception {
        final CountDownLatch peerGone = new CountDownLatch(1);
        final PeerBoundInputStream input = new PeerBoundInputStream(peerGone);
        final AtomicInteger inputCloses = new AtomicInteger(-1);
        final OutputStream output = new OutputStream() {
            @Override
            public void write(final int value) {
            }

            @Override
            public void close() {
                inputCloses.compareAndSet(-1, input.closes());
                peerGone.countDown();
            }
        };
        assertClosesWhileReceiving(StreamTransport.of(input, output), input, peerGone);
        assertAll(
                () -> assertThat(inputCloses).as("input closes begun before the output ended").hasValue(0),
                () -> assertThat(input.closes()).isEqualTo(1));
    }

    @Test
    @DisplayName("close returns while the input cannot be closed because a receive is blocked in it")
    void closeDoesNotWaitForAnInputHeldByAReceive() throws Exception {
        final CountDownLatch peerGone = new CountDownLatch(1);
        final PeerBoundInputStream input = new PeerBoundInputStream(peerGone);
        assertClosesWhileReceiving(StreamTransport.of(input, NULL_OUT), input, peerGone);
        assertThat(input.closes()).isEqualTo(1);
    }

    /**
     * Closes a transport while a receive is blocked and requires that the close returns before the peer is released.
     *
     * @param transport transport to close
     * @param input its input, which blocks reads and closes until the peer is gone
     * @param peerGone releases the input
     * @throws Exception if the test thread is interrupted
     */
    private static void assertClosesWhileReceiving(@NotNull final StreamTransport transport,
            @NotNull final PeerBoundInputStream input,
            @NotNull final CountDownLatch peerGone) throws Exception {
        final AtomicReference<byte[]> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread reader = Thread.ofPlatform().daemon().name("stream-peer-reader").start(() -> {
            try {
                value.set(transport.receive());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        assertThat(input.entered().await(60, TimeUnit.SECONDS)).isTrue();
        final Thread closer = Thread.ofPlatform().daemon().name("stream-peer-closer").start(() -> {
            try {
                transport.close();
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        closer.join(20_000L);
        final boolean closeFinished = !closer.isAlive();
        peerGone.countDown();
        reader.join(60_000L);
        closer.join(60_000L);
        assertAll(
                () -> assertThat(closeFinished).as("close returned while the peer was alive").isTrue(),
                () -> assertThat(reader.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(value.get()).isNull());
    }

    @Test
    @DisplayName("a rejected frame completed after close is discarded")
    void discardsRejectedFrameReadAfterClose() throws Exception {
        final BlockingRejectedFrameInputStream input = new BlockingRejectedFrameInputStream();
        final StreamTransport transport = StreamTransport.of(
                input,
                NULL_OUT,
                Framing.CONTENT_LENGTH,
                TransportLimits.defaults().withMaxMessageBytes(4));
        final AtomicReference<byte[]> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread reader = Thread.ofPlatform().daemon().name("stream-rejected-discard-reader").start(() -> {
            try {
                value.set(transport.receive());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        assertThat(input.entered().await(60, TimeUnit.SECONDS)).isTrue();

        transport.close();
        reader.join(60_000L);

        assertAll(
                () -> assertThat(reader.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(value.get()).isNull());
    }

    @Test
    @DisplayName("close preserves the first failure and suppresses a distinct second failure")
    void closeAggregatesFailures() {
        final FailingCloseInputStream input = new FailingCloseInputStream();
        final FailingCloseOutputStream output = new FailingCloseOutputStream();
        final StreamTransport transport = StreamTransport.of(input, output);

        final IOException failure = assertThrows(IOException.class, transport::close);
        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo("a"),
                () -> assertThat(failure.getSuppressed()).hasSize(1),
                () -> assertThat(failure.getSuppressed()[0]).hasMessage("b"),
                () -> assertThat(output.closed()).isTrue(),
                () -> assertThatCode(transport::close).doesNotThrowAnyException());
    }

    @Test
    @DisplayName("fatal input failures repeat as the same instance")
    void fatalInputFailureIsSticky() {
        final IOException expected = new IOException("boom");
        final StreamTransport transport = StreamTransport.of(new FailingBodyInputStream(expected), NULL_OUT);

        final IOException first = assertThrows(IOException.class, transport::receive);
        final IOException second = assertThrows(IOException.class, transport::receive);
        assertAll(
                () -> assertThat(first).isSameAs(expected),
                () -> assertThat(second).isSameAs(expected));
    }

    @Test
    @DisplayName("factories and send reject null arguments")
    void rejectsNullArguments() throws IOException {
        final StreamTransport transport = StreamTransport.of(InputStream.nullInputStream(), NULL_OUT);
        assertAll(
                () -> assertThatThrownBy(() -> StreamTransport.of(null, NULL_OUT))
                        .isInstanceOf(NullPointerException.class).hasMessage("in"),
                () -> assertThatThrownBy(() -> StreamTransport.of(InputStream.nullInputStream(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("out"),
                () -> assertThatThrownBy(() -> StreamTransport.of(
                        InputStream.nullInputStream(), NULL_OUT, null, TransportLimits.defaults()))
                        .isInstanceOf(NullPointerException.class).hasMessage("framing"),
                () -> assertThatThrownBy(() -> StreamTransport.of(
                        InputStream.nullInputStream(), NULL_OUT, Framing.CONTENT_LENGTH, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("limits"),
                () -> assertThatThrownBy(() -> transport.send(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("payload"));
    }

    /**
     * Creates one receive-only content-length transport from ASCII wire text.
     *
     * @param wire the exact test stream
     * @param limits the receive bounds
     * @return the new transport
     */
    @NotNull
    private static StreamTransport transport(@NotNull final String wire,
            @NotNull final TransportLimits limits) {
        return StreamTransport.of(
                new ByteArrayInputStream(wire.getBytes(StandardCharsets.UTF_8)),
                NULL_OUT,
                Framing.CONTENT_LENGTH,
                limits);
    }

    /**
     * Converts a received payload to UTF-8 for literal assertions.
     *
     * @param payload the non-null payload
     * @return the decoded text
     */
    @NotNull
    private static String utf8(@Nullable final byte @Nullable [] payload) {
        return new String(ObjectsForTests.requirePayload(payload), StandardCharsets.UTF_8);
    }

    /**
     * Records exact output bytes and flush count without changing close behaviour.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingOutputStream extends ByteArrayOutputStream {

        /**
         * Number of explicit flush calls.
         */
        private int flushes;

        /**
         * Increments the observable flush count.
         */
        @Override
        public void flush() {
            this.flushes++;
        }

        /**
         * Returns the complete recorded UTF-8 text.
         *
         * @return all written bytes decoded as UTF-8
         */
        @NotNull
        String text() {
            return this.toString(StandardCharsets.UTF_8);
        }

        /**
         * Returns the flush count.
         *
         * @return the number of calls
         */
        int flushes() {
            return this.flushes;
        }
    }

    /**
     * Returns one byte per bulk read to force every frame boundary through refill logic.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class OneByteInputStream extends InputStream {

        /**
         * Exact source bytes.
         */
        private final byte @NotNull [] bytes;

        /**
         * Next unread index.
         */
        private int index;

        /**
         * Creates a one-byte reader over the supplied immutable test array.
         *
         * @param bytes the source bytes
         */
        OneByteInputStream(@NotNull final byte @NotNull [] bytes) {
            this.bytes = bytes;
        }

        /**
         * Returns one byte or end of stream.
         *
         * @return the next unsigned byte, or {@code -1}
         */
        @Override
        public int read() {
            if (this.index == this.bytes.length) {
                return -1;
            }
            final int value = Byte.toUnsignedInt(this.bytes[this.index]);
            this.index++;
            return value;
        }

        /**
         * Returns at most one byte regardless of the requested bulk length.
         *
         * @param target the destination
         * @param offset the destination offset
         * @param length the requested maximum
         * @return one, zero for a zero request, or {@code -1} at end
         */
        @Override
        public int read(@NotNull final byte @NotNull [] target, final int offset, final int length) {
            if (length == 0) {
                return 0;
            }
            final int value = this.read();
            if (value < 0) {
                return -1;
            }
            target[offset] = (byte) value;
            return 1;
        }
    }

    /**
     * Generates a large zero-filled body without allocating it, followed by literal suffix bytes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GeneratedBodyInputStream extends InputStream {

        /**
         * Header bytes emitted first.
         */
        private final byte @NotNull [] header;

        /**
         * Suffix bytes emitted after the generated body.
         */
        private final byte @NotNull [] suffix;

        /**
         * Remaining generated zero bytes.
         */
        private int remaining;

        /**
         * Current header index.
         */
        private int headerIndex;

        /**
         * Current suffix index.
         */
        private int suffixIndex;

        /**
         * Creates the composite test stream.
         *
         * @param header the literal header
         * @param bodyBytes the number of generated zero bytes
         * @param suffix the literal bytes after the body
         */
        GeneratedBodyInputStream(@NotNull final byte @NotNull [] header,
                final int bodyBytes,
                @NotNull final byte @NotNull [] suffix) {
            this.header = header;
            this.remaining = bodyBytes;
            this.suffix = suffix;
        }

        /**
         * Reads one byte from the current segment.
         *
         * @return the next unsigned byte, or {@code -1}
         */
        @Override
        public int read() {
            if (this.headerIndex < this.header.length) {
                final int value = Byte.toUnsignedInt(this.header[this.headerIndex]);
                this.headerIndex++;
                return value;
            }
            if (this.remaining > 0) {
                this.remaining--;
                return 0;
            }
            if (this.suffixIndex < this.suffix.length) {
                final int value = Byte.toUnsignedInt(this.suffix[this.suffixIndex]);
                this.suffixIndex++;
                return value;
            }
            return -1;
        }

        /**
         * Fills each bulk request from a single or generated segment.
         *
         * @param target the destination
         * @param offset the destination offset
         * @param length the requested maximum
         * @return the positive count, zero for a zero request, or {@code -1}
         */
        @Override
        public int read(@NotNull final byte @NotNull [] target, final int offset, final int length) {
            if (length == 0) {
                return 0;
            }
            if (this.headerIndex < this.header.length) {
                final int count = Math.min(length, this.header.length - this.headerIndex);
                System.arraycopy(this.header, this.headerIndex, target, offset, count);
                this.headerIndex += count;
                return count;
            }
            if (this.remaining > 0) {
                final int count = Math.min(length, this.remaining);
                java.util.Arrays.fill(target, offset, offset + count, (byte) 0);
                this.remaining -= count;
                return count;
            }
            if (this.suffixIndex < this.suffix.length) {
                final int count = Math.min(length, this.suffix.length - this.suffixIndex);
                System.arraycopy(this.suffix, this.suffixIndex, target, offset, count);
                this.suffixIndex += count;
                return count;
            }
            return -1;
        }
    }

    /**
     * Blocks its first read until close and then either fails or yields one complete frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockingInputStream extends InputStream {

        /**
         * Signals that a read reached the controlled block.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Releases the controlled block during close.
         */
        @NotNull
        private final CountDownLatch released = new CountDownLatch(1);

        /**
         * Whether close causes a complete frame instead of an exception.
         */
        private final boolean returnFrame;

        /**
         * Frame bytes returned after release.
         */
        private final byte @NotNull [] frame = "Content-Length: 2\r\n\r\n{}"
                .getBytes(StandardCharsets.US_ASCII);

        /**
         * Next frame byte.
         */
        private int index;

        /**
         * Whether the first read has crossed the controlled block.
         */
        private boolean started;

        /**
         * Creates the controlled stream.
         *
         * @param returnFrame whether to yield a complete frame after close
         */
        BlockingInputStream(final boolean returnFrame) {
            this.returnFrame = returnFrame;
        }

        /**
         * Blocks with a two-second internal bound until close releases the read.
         *
         * @return a frame byte when configured
         * @throws IOException when released in failure mode or the bound expires
         */
        @Override
        public int read() throws IOException {
            if (!this.started) {
                this.started = true;
                this.entered.countDown();
                try {
                    if (!this.released.await(60, TimeUnit.SECONDS)) {
                        throw new IOException("test read was not released within two seconds");
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("test read interrupted", exception);
                }
                if (!this.returnFrame) {
                    throw new IOException("closed");
                }
            }
            if (this.index == this.frame.length) {
                return -1;
            }
            final int value = Byte.toUnsignedInt(this.frame[this.index]);
            this.index++;
            return value;
        }

        /**
         * Releases the controlled read.
         */
        @Override
        public void close() {
            this.released.countDown();
        }

        /**
         * Returns the read-entry signal.
         *
         * @return the latch counted down by the first read
         */
        @NotNull
        CountDownLatch entered() {
            return this.entered;
        }
    }

    /**
     * Blocks every read and every close until the peer is gone, as a Windows pipe does while a read is pending.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class PeerBoundInputStream extends InputStream {

        /**
         * Signals that a read is blocked.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Opens when the peer has ended.
         */
        @NotNull
        private final CountDownLatch peerGone;

        /**
         * Number of closes begun.
         */
        @NotNull
        private final AtomicInteger closes = new AtomicInteger();

        /**
         * Creates the stream of one peer.
         *
         * @param peerGone opens when the peer has ended
         */
        PeerBoundInputStream(@NotNull final CountDownLatch peerGone) {
            this.peerGone = peerGone;
        }

        /**
         * Waits for the end of the peer.
         *
         * @return the end of the stream
         * @throws IOException if the peer does not end within the bound
         */
        @Override
        public int read() throws IOException {
            this.entered.countDown();
            this.awaitPeer();
            return -1;
        }

        /**
         * Waits for the end of the peer, like the pending read.
         *
         * @throws IOException if the peer does not end within the bound
         */
        @Override
        public void close() throws IOException {
            this.closes.incrementAndGet();
            this.awaitPeer();
        }

        /**
         * Returns the read-entry signal.
         *
         * @return the latch counted down by the first read
         */
        @NotNull
        CountDownLatch entered() {
            return this.entered;
        }

        /**
         * Returns how many closes have begun.
         *
         * @return the number of closes
         */
        int closes() {
            return this.closes.get();
        }

        /**
         * Waits under a test bound until the peer is gone.
         *
         * @throws IOException if the bound expires or the thread is interrupted
         */
        private void awaitPeer() throws IOException {
            try {
                if (!this.peerGone.await(60, TimeUnit.SECONDS)) {
                    throw new IOException("the peer did not end within 60 seconds");
                }
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IOException("test wait interrupted", exception);
            }
        }
    }

    /**
     * Blocks the first raw output write until a close or test cleanup releases it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockingOutputStream extends OutputStream {

        /**
         * Signals that a raw write has reached the controlled block.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Releases the one controlled raw write.
         */
        @NotNull
        private final CountDownLatch released = new CountDownLatch(1);

        /**
         * Whether a raw write has already been held.
         */
        private boolean blocked;

        /**
         * Blocks the first one-byte raw write.
         *
         * @param value the discarded byte
         * @throws IOException if the test cleanup does not release the write
         */
        @Override
        public void write(final int value) throws IOException {
            this.blockOnce();
        }

        /**
         * Blocks the first bulk raw write.
         *
         * @param target the discarded source bytes
         * @param offset the first discarded source index
         * @param length the number of discarded bytes
         * @throws IOException if the test cleanup does not release the write
         */
        @Override
        public void write(@NotNull final byte @NotNull [] target,
                final int offset,
                final int length) throws IOException {
            this.blockOnce();
        }

        /**
         * Releases the controlled write when the transport closes it.
         */
        @Override
        public void close() {
            this.released.countDown();
        }

        /**
         * Returns the raw-write entry signal.
         *
         * @return the latch counted down by the controlled write
         */
        @NotNull
        CountDownLatch entered() {
            return this.entered;
        }

        /**
         * Releases a stuck old close implementation after its deadline assertion.
         */
        void release() {
            this.released.countDown();
        }

        /**
         * Waits once under a test deadline so close behaviour remains observable.
         *
         * @throws IOException if no close or test cleanup releases the write
         */
        private void blockOnce() throws IOException {
            if (!this.blocked) {
                this.blocked = true;
                this.entered.countDown();
                try {
                    if (!this.released.await(60, TimeUnit.SECONDS)) {
                        throw new IOException("test write was not released within two seconds");
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("test write interrupted", exception);
                }
            }
        }
    }

    /**
     * Returns an oversized frame only after close releases its body read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BlockingRejectedFrameInputStream extends InputStream {

        /**
         * Header declaring a body one byte above the test limit.
         */
        private final byte @NotNull [] header = "Content-Length: 5\r\n\r\n"
                .getBytes(StandardCharsets.US_ASCII);

        /**
         * Signals that the body read has reached the controlled block.
         */
        @NotNull
        private final CountDownLatch entered = new CountDownLatch(1);

        /**
         * Releases the body after close.
         */
        @NotNull
        private final CountDownLatch released = new CountDownLatch(1);

        /**
         * Next header byte.
         */
        private int headerIndex;

        /**
         * Number of body bytes returned after release.
         */
        private int bodyBytes;

        /**
         * Returns the header, then blocks before yielding the declared body.
         *
         * @return the next unsigned byte, or end of stream
         * @throws IOException if close does not release the controlled read
         */
        @Override
        public int read() throws IOException {
            if (this.headerIndex < this.header.length) {
                final int value = Byte.toUnsignedInt(this.header[this.headerIndex]);
                this.headerIndex++;
                return value;
            }
            if (this.bodyBytes == 0) {
                this.entered.countDown();
                try {
                    if (!this.released.await(60, TimeUnit.SECONDS)) {
                        throw new IOException("test rejected frame was not released within two seconds");
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("test rejected frame read interrupted", exception);
                }
            }
            if (this.bodyBytes == 5) {
                return -1;
            }
            this.bodyBytes++;
            return 0;
        }

        /**
         * Releases the blocked body read during transport close.
         */
        @Override
        public void close() {
            this.released.countDown();
        }

        /**
         * Returns the body-read entry signal.
         *
         * @return the latch counted down before the body is available
         */
        @NotNull
        CountDownLatch entered() {
            return this.entered;
        }
    }

    /**
     * Throws one literal failure when closed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingCloseInputStream extends InputStream {

        /**
         * Returns end of stream.
         *
         * @return {@code -1}
         */
        @Override
        public int read() {
            return -1;
        }

        /**
         * Throws the first literal close failure.
         *
         * @throws IOException always
         */
        @Override
        public void close() throws IOException {
            throw new IOException("a");
        }
    }

    /**
     * Records close and throws one literal failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingCloseOutputStream extends OutputStream {

        /**
         * Whether close was called.
         */
        private boolean closed;

        /**
         * Discards one byte.
         *
         * @param value the discarded byte
         */
        @Override
        public void write(final int value) {
        }

        /**
         * Records closure and throws the second literal failure.
         *
         * @throws IOException always
         */
        @Override
        public void close() throws IOException {
            this.closed = true;
            throw new IOException("b");
        }

        /**
         * Reports whether close was attempted.
         *
         * @return {@code true} after close
         */
        boolean closed() {
            return this.closed;
        }
    }

    /**
     * Emits a truncated frame prefix and then one stable failure instance.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FailingBodyInputStream extends InputStream {

        /**
         * Prefix ending one byte into a two-byte body.
         */
        private final byte @NotNull [] prefix = "Content-Length: 2\r\n\r\n{"
                .getBytes(StandardCharsets.US_ASCII);

        /**
         * Stable underlying failure.
         */
        @NotNull
        private final IOException failure;

        /**
         * Next prefix byte.
         */
        private int index;

        /**
         * Creates the failing stream.
         *
         * @param failure the stable exception to throw
         */
        FailingBodyInputStream(@NotNull final IOException failure) {
            this.failure = failure;
        }

        /**
         * Returns prefix bytes and then the configured exception.
         *
         * @return the next unsigned prefix byte
         * @throws IOException after the prefix
         */
        @Override
        public int read() throws IOException {
            if (this.index == this.prefix.length) {
                throw this.failure;
            }
            final int value = Byte.toUnsignedInt(this.prefix[this.index]);
            this.index++;
            return value;
        }
    }

    /**
     * Holds the one test-only non-null assertion needed by string conversion.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ObjectsForTests {

        /**
         * Prevents construction of the assertion container.
         */
        private ObjectsForTests() {
        }

        /**
         * Rejects an unexpected end-of-stream payload.
         *
         * @param payload the candidate payload
         * @return the same non-null array
         */
        private static byte @NotNull [] requirePayload(@Nullable final byte @Nullable [] payload) {
            if (payload == null) {
                throw new AssertionError("expected a payload, found end of stream");
            }
            return payload;
        }
    }
}
