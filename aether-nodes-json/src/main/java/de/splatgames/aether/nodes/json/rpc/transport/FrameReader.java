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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.rpc.RpcCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * Scans one bounded frame at a time while retaining bytes already read for the next frame.
 *
 * <p>Header and line scanning runs over an 8 KiB array rather than locking a buffered stream once per byte. Declared
 * bodies grow only as bytes arrive, so a truncated large declaration does not allocate its full claimed size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FrameReader {

    /**
     * Reusable input and skip buffer size.
     */
    private static final int BUFFER_SIZE = 8_192;

    /**
     * Initial body allocation cap before geometric growth.
     */
    private static final int INITIAL_BODY_BYTES = 65_536;

    /**
     * Initial newline-delimited payload allocation.
     */
    private static final int INITIAL_LINE_BYTES = 256;

    /**
     * Owned raw input stream.
     */
    @NotNull
    private final InputStream in;

    /**
     * Selected frame grammar.
     */
    @NotNull
    private final Framing framing;

    /**
     * Bounds applied while scanning.
     */
    @NotNull
    private final TransportLimits limits;

    /**
     * Reusable buffered input region.
     */
    private final byte @NotNull [] buffer = new byte[BUFFER_SIZE];

    /**
     * First unread byte in {@link #buffer}.
     */
    private int position;

    /**
     * Exclusive end of buffered bytes.
     */
    private int limit;

    /**
     * Records that an underlying read observed end of stream.
     */
    private boolean ended;

    /**
     * Creates one confined frame scanner.
     *
     * @param in the owned raw input stream
     * @param framing the frame grammar
     * @param limits the scanning bounds
     * @throws NullPointerException if an argument is {@code null}
     */
    FrameReader(@NotNull final InputStream in,
            @NotNull final Framing framing,
            @NotNull final TransportLimits limits) {
        this.in = Objects.requireNonNull(in, "in");
        this.framing = Objects.requireNonNull(framing, "framing");
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Reads and removes one frame according to the selected grammar.
     *
     * @return a fresh payload, or {@code null} after clean end of stream
     * @throws RejectedFrameException if one complete frame was discarded
     * @throws FramingException if the stream cannot be resynchronized
     * @throws IOException if the underlying stream fails
     */
    byte @Nullable [] next() throws IOException {
        if (this.ended) {
            return null;
        }
        return switch (this.framing) {
            case CONTENT_LENGTH -> this.nextContentLength();
            case NEWLINE_DELIMITED -> this.nextNewlineDelimited();
        };
    }

    /**
     * Reports whether an underlying read has observed end of stream.
     *
     * @return {@code true} after clean end or an end-terminated rejected line
     */
    boolean ended() {
        return this.ended;
    }

    /**
     * Closes the owned input stream.
     *
     * @throws IOException if the stream cannot be closed
     */
    void close() throws IOException {
        this.in.close();
    }

    /**
     * Parses a content-length header section and its exact body.
     *
     * @return the next payload or {@code null} at clean end before a frame
     * @throws RejectedFrameException if one complete frame was discarded
     * @throws FramingException if the stream cannot be resynchronized
     * @throws IOException if the underlying stream fails
     */
    private byte @Nullable [] nextContentLength() throws IOException {
        int contentLength = -1;
        int headerCount = 0;
        String badCharset = null;
        boolean firstLine = true;
        while (true) {
            final byte[] line = this.readHeaderLine(firstLine);
            if (line == null) {
                return null;
            }
            firstLine = false;
            if (line.length == 0) {
                break;
            }
            headerCount++;
            if (headerCount > this.limits.maxHeaders()) {
                throw malformed("more than " + this.limits.maxHeaders() + " header lines");
            }
            final String text = new String(line, StandardCharsets.US_ASCII);
            final int colon = text.indexOf(':');
            if (colon < 0) {
                throw malformed("header line " + new JsonString(text) + " has no colon");
            }
            if (colon == 0) {
                throw malformed("header line " + new JsonString(text) + " has no name");
            }
            final String name = text.substring(0, colon);
            final String value = trimAscii(text.substring(colon + 1));
            if (name.equalsIgnoreCase("Content-Length")) {
                final int parsed = parseContentLength(value);
                if (contentLength >= 0 && contentLength != parsed) {
                    throw malformed("conflicting Content-Length values " + contentLength + " and " + parsed);
                }
                contentLength = parsed;
            } else if (name.equalsIgnoreCase("Content-Type")) {
                final String rejected = unsupportedCharset(value);
                if (badCharset == null && rejected != null) {
                    badCharset = rejected;
                }
            }
        }
        if (contentLength < 0) {
            throw new FramingException(
                    RpcCodes.MISSING_CONTENT_LENGTH,
                    RpcCodes.MISSING_CONTENT_LENGTH.template().bind().toPlainString());
        }
        if (contentLength > this.limits.maxMessageBytes()) {
            this.skipBody(contentLength);
            throw tooLarge(contentLength, this.limits.maxMessageBytes());
        }
        if (badCharset != null) {
            this.skipBody(contentLength);
            final String shown = badCharset.length() <= 64 ? badCharset : badCharset.substring(0, 64) + "...";
            throw new RejectedFrameException(
                    RpcCodes.UNSUPPORTED_CHARSET,
                    RpcCodes.UNSUPPORTED_CHARSET.template()
                            .bind(Arg.code("charset", shown))
                            .toPlainString(),
                    contentLength);
        }
        return this.readBody(contentLength);
    }

    /**
     * Reads one header line, validates its ASCII subset, and strips its line terminator.
     *
     * @param cleanEofAllowed whether EOF before the first byte is a clean stream end
     * @return the line content, or {@code null} for clean end of stream
     * @throws IOException if the line is malformed or the input fails
     */
    private byte @Nullable [] readHeaderLine(final boolean cleanEofAllowed) throws IOException {
        byte[] line = new byte[Math.min(128, this.limits.maxHeaderLineBytes())];
        int size = 0;
        while (true) {
            final int next = this.readByte();
            if (next < 0) {
                if (cleanEofAllowed && size == 0) {
                    return null;
                }
                throw malformed("end of stream inside the message header");
            }
            if (next == '\n') {
                return Arrays.copyOf(line, size);
            }
            if (next == '\r') {
                final int after = this.readByte();
                if (after < 0) {
                    throw malformed("end of stream inside the message header");
                }
                if (after == '\n') {
                    return Arrays.copyOf(line, size);
                }
                throw malformed("header line contains byte 0x0D");
            }
            if (next != '\t' && (next < 0x20 || next > 0x7e)) {
                throw malformed("header line contains byte 0x" + String.format(Locale.ROOT, "%02X", next));
            }
            if (size == this.limits.maxHeaderLineBytes()) {
                throw malformed("header line longer than " + this.limits.maxHeaderLineBytes() + " bytes");
            }
            if (size == line.length) {
                final int grown = Math.min(this.limits.maxHeaderLineBytes(), Math.max(size + 1, size * 2));
                line = Arrays.copyOf(line, grown);
            }
            line[size] = (byte) next;
            size++;
        }
    }

    /**
     * Parses one bounded decimal content length.
     *
     * @param value the trimmed ASCII header value
     * @return the non-negative signed-int length
     * @throws FramingException if the value is not one to ten digits or exceeds the signed-int range
     */
    private static int parseContentLength(@NotNull final String value) throws FramingException {
        if (value.isEmpty() || value.length() > 10) {
            throw invalidContentLength(value);
        }
        long parsed = 0L;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character < '0' || character > '9') {
                throw invalidContentLength(value);
            }
            parsed = parsed * 10L + character - '0';
        }
        if (parsed > Integer.MAX_VALUE) {
            throw invalidContentLength(value);
        }
        return (int) parsed;
    }

    /**
     * Finds the first unsupported charset parameter of a content type.
     *
     * @param value the trimmed content-type value
     * @return the unsupported value, including an empty string, or {@code null} when no charset is rejected
     */
    @Nullable
    private static String unsupportedCharset(@NotNull final String value) {
        int start = value.indexOf(';');
        while (start >= 0) {
            final int next = value.indexOf(';', start + 1);
            final String parameter = trimAscii(value.substring(start + 1, next < 0 ? value.length() : next));
            final int equals = parameter.indexOf('=');
            final String name = trimAscii(equals < 0 ? parameter : parameter.substring(0, equals));
            if (name.equalsIgnoreCase("charset")) {
                String charset = equals < 0 ? "" : trimAscii(parameter.substring(equals + 1));
                if (charset.length() >= 2 && charset.charAt(0) == '"'
                        && charset.charAt(charset.length() - 1) == '"') {
                    charset = charset.substring(1, charset.length() - 1);
                }
                if (!charset.equalsIgnoreCase("utf-8") && !charset.equalsIgnoreCase("utf8")) {
                    return charset;
                }
            }
            start = next;
        }
        return null;
    }

    /**
     * Reads exactly one declared body with geometric allocation growth.
     *
     * @param length the validated body length
     * @return a fresh exact-size payload
     * @throws IOException if input ends early or the stream fails
     */
    private byte @NotNull [] readBody(final int length) throws IOException {
        if (length == 0) {
            return new byte[0];
        }
        byte[] body = new byte[Math.min(length, INITIAL_BODY_BYTES)];
        int read = 0;
        while (read < length) {
            if (read == body.length) {
                final int grown = (int) Math.min((long) length, Math.max((long) read + 1L, (long) read * 2L));
                body = Arrays.copyOf(body, grown);
            }
            if (this.position < this.limit) {
                final int copied = Math.min(body.length - read, this.limit - this.position);
                System.arraycopy(this.buffer, this.position, body, read, copied);
                this.position += copied;
                read += copied;
                continue;
            }
            final int amount = this.in.read(body, read, body.length - read);
            if (amount < 0) {
                this.ended = true;
                throw truncatedBody(read, length);
            }
            if (amount == 0) {
                final int single = this.in.read();
                if (single < 0) {
                    this.ended = true;
                    throw truncatedBody(read, length);
                }
                body[read] = (byte) single;
                read++;
            } else {
                read += amount;
            }
        }
        return body;
    }

    /**
     * Consumes exactly one rejected body without trusting the stream's {@code skip} implementation.
     *
     * @param length the declared body bytes
     * @throws IOException if input ends early or the stream fails
     */
    private void skipBody(final int length) throws IOException {
        int read = 0;
        while (read < length) {
            if (this.position < this.limit) {
                final int skipped = Math.min(length - read, this.limit - this.position);
                this.position += skipped;
                read += skipped;
                continue;
            }
            final int amount = this.in.read(this.buffer, 0, Math.min(this.buffer.length, length - read));
            if (amount < 0) {
                this.ended = true;
                throw truncatedBody(read, length);
            }
            if (amount == 0) {
                final int single = this.in.read();
                if (single < 0) {
                    this.ended = true;
                    throw truncatedBody(read, length);
                }
                read++;
            } else {
                read += amount;
            }
        }
    }

    /**
     * Reads one newline-delimited non-empty payload, consuming oversized lines before rejecting them.
     *
     * @return the next payload or {@code null} at end of stream
     * @throws IOException if input fails
     */
    private byte @Nullable [] nextNewlineDelimited() throws IOException {
        while (true) {
            final int maximum = this.limits.maxMessageBytes();
            byte[] line = new byte[Math.min(INITIAL_LINE_BYTES, maximum)];
            int stored = 0;
            long count = 0L;
            int last = -1;
            while (true) {
                final int next = this.readByte();
                if (next == '\n' || next < 0) {
                    final long effective = count - (last == '\r' ? 1L : 0L);
                    if (next < 0) {
                        this.ended = true;
                    }
                    if (effective > maximum) {
                        throw tooLarge(effective, maximum);
                    }
                    if (effective == 0L) {
                        if (next < 0) {
                            return null;
                        }
                        break;
                    }
                    final int size = (int) effective;
                    return Arrays.copyOf(line, size);
                }
                if (count != Long.MAX_VALUE) {
                    count++;
                }
                last = next;
                if (count <= maximum) {
                    if (stored == line.length) {
                        final int grown = (int) Math.min(
                                (long) maximum,
                                Math.max((long) stored + 1L, (long) stored * 2L));
                        line = Arrays.copyOf(line, grown);
                    }
                    line[stored] = (byte) next;
                    stored++;
                }
            }
        }
    }

    /**
     * Returns one buffered unsigned byte or refills from the raw stream.
     *
     * @return an unsigned byte from 0 through 255, or {@code -1} at end of stream
     * @throws IOException if the stream fails
     */
    private int readByte() throws IOException {
        if (this.position == this.limit) {
            int amount = this.in.read(this.buffer, 0, this.buffer.length);
            if (amount == 0) {
                final int single = this.in.read();
                if (single < 0) {
                    this.ended = true;
                    return -1;
                }
                this.buffer[0] = (byte) single;
                amount = 1;
            }
            if (amount < 0) {
                this.ended = true;
                return -1;
            }
            this.position = 0;
            this.limit = amount;
        }
        final int value = Byte.toUnsignedInt(this.buffer[this.position]);
        this.position++;
        return value;
    }

    /**
     * Trims only ASCII spaces and tabs from both ends.
     *
     * @param value the ASCII text
     * @return a possibly shared trimmed substring
     */
    @NotNull
    private static String trimAscii(@NotNull final String value) {
        int start = 0;
        int end = value.length();
        while (start < end && (value.charAt(start) == ' ' || value.charAt(start) == '\t')) {
            start++;
        }
        while (end > start && (value.charAt(end - 1) == ' ' || value.charAt(end - 1) == '\t')) {
            end--;
        }
        return value.substring(start, end);
    }

    /**
     * Creates a stackless malformed-frame failure from one literal reason.
     *
     * @param reason the exact framing failure detail
     * @return the new fatal exception
     */
    @NotNull
    private static FramingException malformed(@NotNull final String reason) {
        return new FramingException(
                RpcCodes.MALFORMED_FRAME,
                RpcCodes.MALFORMED_FRAME.template().bind(Arg.text("reason", reason)).toPlainString());
    }

    /**
     * Creates a malformed-frame failure for an invalid length value.
     *
     * @param value the invalid trimmed ASCII value
     * @return the new fatal exception
     */
    @NotNull
    private static FramingException invalidContentLength(@NotNull final String value) {
        return malformed("invalid Content-Length value " + new JsonString(value));
    }

    /**
     * Creates a recoverable message-size rejection.
     *
     * @param size the declared or counted payload bytes
     * @param limit the configured maximum
     * @return the new rejection
     */
    @NotNull
    private static RejectedFrameException tooLarge(final long size, final int limit) {
        return new RejectedFrameException(
                RpcCodes.MESSAGE_TOO_LARGE,
                RpcCodes.MESSAGE_TOO_LARGE.template()
                        .bind(Arg.number("size", size), Arg.number("limit", limit))
                        .toPlainString(),
                size);
    }

    /**
     * Creates the stable truncated-body framing failure.
     *
     * @param read the received body bytes
     * @param length the declared body bytes
     * @return the new fatal exception
     */
    @NotNull
    private static FramingException truncatedBody(final int read, final int length) {
        return malformed("end of stream after " + read + " of " + length + " body bytes");
    }
}
