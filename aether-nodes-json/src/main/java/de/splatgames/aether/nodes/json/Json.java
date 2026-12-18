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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Reads and writes complete JSON documents through the immutable value model.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readJson :
 * final JsonParseResult result = Json.read("{\"host\":\"example.org\",\"port\":8080}");
 * if (result.error() != null) {
 *     return "invalid configuration: " + result.error().message().toPlainString();
 * }
 * if (result.valueOrThrow() instanceof JsonObject config && config.find("port") instanceof JsonNumber port) {
 *     return "port " + port.intValueExact();
 * }
 * return "no port";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reading</h2>
 * {@link #read(String)} returns malformed content as a {@link JsonError}, never as a syntax exception. Explicit
 * overloads
 * apply finite {@link JsonLimits} and bounded cooperative {@link Cancellation}. UTF-8 reading is strict: malformed,
 * overlong, surrogate, and out-of-range byte sequences report {@code AN0929}; a decoded byte-order mark is ordinary
 * U+FEFF and reports {@code AN0920}. Offsets always count decoded UTF-16 units.
 *
 * <h2>Fail-fast parsing</h2>
 * {@link #parse(String)} is the embedding convenience that throws {@link JsonSyntaxException} for a diagnostic failure.
 * Cancellation remains {@link de.splatgames.aether.nodes.control.CancelledException} and is never wrapped.
 *
 * <h2>Writing and thread safety</h2>
 * Writing is deterministic and iterative, preserving object insertion order and exact number lexemes. Its cost is
 * linear
 * in output size and needs no cancellation overload because the caller already holds the model. The facade has no state
 * and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
public final class Json {

    /**
     * Number of input bytes decoded between cancellation polls.
     */
    private static final int UTF8_SLICE_SIZE = 1_048_576;

    /**
     * Prevents facade construction.
     */
    private Json() {
    }

    /**
     * Reads one complete JSON string using default limits and no cancellation.
     *
     * @param text complete JSON text
     * @return a success value or first syntax/limit error
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static JsonParseResult read(@NotNull final String text) {
        return read(text, JsonLimits.defaults(), Cancellation.NONE);
    }

    /**
     * Reads one complete JSON string with explicit limits and no cancellation.
     *
     * @param text complete JSON text
     * @param limits immutable resource and duplicate-name limits
     * @return a success value or first syntax/limit error
     * @throws NullPointerException if {@code text} or {@code limits} is {@code null}
     */
    @NotNull
    public static JsonParseResult read(@NotNull final String text, @NotNull final JsonLimits limits) {
        return read(text, limits, Cancellation.NONE);
    }

    /**
     * Reads one complete JSON string with explicit limits and cancellation.
     *
     * <p>Text longer than {@link JsonLimits#maxLength()} is rejected in constant time before scanning.
     *
     * @param text complete JSON text
     * @param limits immutable resource and duplicate-name limits
     * @param cancellation cooperative cancellation checked at bounded scan intervals
     * @return a success value or first syntax/limit error
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static JsonParseResult read(@NotNull final String text,
            @NotNull final JsonLimits limits,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        return TreeBuilder.build(JsonReader.of(text, limits, cancellation), text);
    }

    /**
     * Strictly decodes and reads one complete UTF-8 JSON payload with defaults.
     *
     * @param bytes complete UTF-8 payload
     * @return a success value or first decoding/syntax/limit error
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @NotNull
    public static JsonParseResult readUtf8(@NotNull final byte @NotNull [] bytes) {
        return readUtf8(bytes, JsonLimits.defaults(), Cancellation.NONE);
    }

    /**
     * Strictly decodes and reads one complete UTF-8 JSON payload with explicit limits.
     *
     * @param bytes complete UTF-8 payload
     * @param limits immutable decoded-text and grammar limits
     * @return a success value or first decoding/syntax/limit error
     * @throws NullPointerException if {@code bytes} or {@code limits} is {@code null}
     */
    @NotNull
    public static JsonParseResult readUtf8(@NotNull final byte @NotNull [] bytes,
            @NotNull final JsonLimits limits) {
        return readUtf8(bytes, limits, Cancellation.NONE);
    }

    /**
     * Strictly decodes and reads one complete UTF-8 JSON payload with cancellation.
     *
     * <p>Decoding polls before each 1 MiB input slice and allocates at most one decoded unit beyond the configured text
     * limit. A length failure is anchored at {@link JsonLimits#maxLength()} exactly; because offsets are UTF-16 units,
     * that index may be between the units of a surrogate pair. Malformed input reports the byte offset in its message
     * and the decoded-prefix UTF-16 offset in {@link JsonError#offset()}.
     *
     * @param bytes complete UTF-8 payload
     * @param limits immutable decoded-text and grammar limits
     * @param cancellation cooperative cancellation checked before each decode slice and during grammar scanning
     * @return a success value or first decoding/syntax/limit error
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static JsonParseResult readUtf8(@NotNull final byte @NotNull [] bytes,
            @NotNull final JsonLimits limits,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(cancellation, "cancellation");
        final int capacity = bytes.length <= limits.maxLength() ? bytes.length : limits.maxLength() + 1;
        final ByteBuffer input = ByteBuffer.wrap(bytes);
        final CharBuffer output = CharBuffer.allocate(capacity);
        final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        int sliceLimit = 0;
        while (sliceLimit < bytes.length) {
            cancellation.checkCancelled();
            sliceLimit = (int) Math.min((long) bytes.length, (long) sliceLimit + UTF8_SLICE_SIZE);
            input.limit(sliceLimit);
            final boolean endOfInput = sliceLimit == bytes.length;
            while (true) {
                final CoderResult result = decoder.decode(input, output, endOfInput);
                if (result.isError()) {
                    return malformedUtf8(input.position(), output);
                }
                if (result.isOverflow() || output.position() > limits.maxLength()) {
                    return lengthFailure(limits.maxLength(), decodedPrefix(output));
                }
                if (result.isUnderflow()) {
                    break;
                }
            }
        }
        if (bytes.length == 0) {
            cancellation.checkCancelled();
            final CoderResult empty = decoder.decode(input, output, true);
            if (empty.isError()) {
                return malformedUtf8(input.position(), output);
            }
        }
        final CoderResult flushed = decoder.flush(output);
        if (flushed.isError()) {
            return malformedUtf8(input.position(), output);
        }
        if (flushed.isOverflow() || output.position() > limits.maxLength()) {
            return lengthFailure(limits.maxLength(), decodedPrefix(output));
        }
        final String text = decodedPrefix(output);
        return read(text, limits, cancellation);
    }

    /**
     * Parses one complete JSON string or throws its diagnostic failure.
     *
     * @param text complete JSON text
     * @return the immutable parsed root value
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws JsonSyntaxException if the text is malformed or exceeds a default limit
     */
    @NotNull
    public static JsonValue parse(@NotNull final String text) {
        return read(text).valueOrThrow();
    }

    /**
     * Serializes one complete value as compact JSON.
     *
     * @param value the immutable value model
     * @return complete deterministic compact text
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String write(@NotNull final JsonValue value) {
        return JsonWriter.compact().value(Objects.requireNonNull(value, "value")).toJson();
    }

    /**
     * Serializes one complete value using two-space indentation and line feeds.
     *
     * @param value the immutable value model
     * @return complete deterministic pretty text without a trailing line feed
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String writePretty(@NotNull final JsonValue value) {
        return JsonWriter.pretty().value(Objects.requireNonNull(value, "value")).toJson();
    }

    /**
     * Serializes one complete value as compact strict UTF-8.
     *
     * @param value the immutable value model
     * @return a newly allocated exact UTF-8 byte sequence
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static byte @NotNull [] writeUtf8(@NotNull final JsonValue value) {
        return JsonWriter.compact().value(Objects.requireNonNull(value, "value")).toUtf8();
    }

    /**
     * Creates a malformed-UTF-8 failure from the decoded prefix.
     *
     * @param byteOffset zero-based byte offset of the rejected sequence
     * @param output decoded prefix buffer
     * @return the terminal failure result
     */
    @NotNull
    private static JsonParseResult malformedUtf8(final int byteOffset, @NotNull final CharBuffer output) {
        final String prefix = decodedPrefix(output);
        final Message message = JsonCodes.MALFORMED_UTF8.template().bind(
                Arg.number("byteOffset", byteOffset));
        return JsonParseResult.failure(
                new JsonError(JsonCodes.MALFORMED_UTF8, output.position(), message),
                prefix);
    }

    /**
     * Creates a decoded-text length failure at the exact configured bound.
     *
     * @param limit maximum decoded UTF-16 unit count
     * @param prefix decoded prefix retained for fail-fast source location
     * @return the terminal failure result
     */
    @NotNull
    private static JsonParseResult lengthFailure(final int limit, @NotNull final String prefix) {
        final Message message = JsonCodes.LENGTH_LIMIT.template().bind(
                Arg.text("part", "text"),
                Arg.number("limit", limit));
        return JsonParseResult.failure(new JsonError(JsonCodes.LENGTH_LIMIT, limit, message), prefix);
    }

    /**
     * Copies the written portion of a decode buffer without changing its position.
     *
     * @param output decoded-character buffer
     * @return the complete decoded prefix
     */
    @NotNull
    private static String decodedPrefix(@NotNull final CharBuffer output) {
        return new String(output.array(), 0, output.position());
    }
}
