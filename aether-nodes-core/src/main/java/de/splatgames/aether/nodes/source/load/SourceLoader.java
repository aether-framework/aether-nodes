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

package de.splatgames.aether.nodes.source.load;

import de.splatgames.aether.nodes.source.text.SourceText;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Loads bounded byte input into immutable source text under explicit decoding policies.
 *
 * <p>{@link #strict()} selects UTF-8, strips a matching byte-order mark, reports the first decoding error, limits the
 * input to 67,108,864 bytes and does not produce replacement text after a failure. Persistent {@code with*} methods
 * return new policy values and never modify their receiver.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=loadSourceFile :
 * final LoadResult result = SourceLoader.strict().load(file);
 * final String summary = switch (result) {
 *     case LoadResult.Loaded loaded -> loaded.text().name() + ": " + loaded.text().length() + " characters";
 *     case LoadResult.Failed failed -> failed.problem().name() + ": " + failed.problem().detail();
 * };
 * return summary;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Malformed bytes, unmappable characters, contradictory byte-order marks, oversized input, decoded text that cannot
 * fit in a {@link String} and I/O errors are returned as {@link LoadResult.Failed}; they are never thrown. Null
 * arguments and an invalid byte limit are API misuse and are rejected immediately. Loading from a path closes the
 * stream it opens. {@link #read(String, InputStream)} neither
 * closes, marks nor resets the caller's stream. {@link #decode(String, byte[])} neither changes nor retains its byte
 * array.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Each operation creates its own stateful decoder and buffers, so one loader
 * may be shared by any number of threads.
 *
 * <h2>Performance</h2>
 * Loading performs work linear in the input byte count. {@link #maxBytes()} bounds the bytes read and therefore the
 * work of one call; source loading has no cancellation dependency. Decoding retains only the resulting string, not the
 * input array.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LoadResult
 * @see BomPolicy
 * @see MalformedInputPolicy
 */
public final class SourceLoader {

    /**
     * Default maximum input size of 64 mebibytes.
     */
    private static final long DEFAULT_MAX_BYTES = 67_108_864L;

    /**
     * Largest byte or character array length used by JDK bulk-reading code.
     */
    private static final int MAX_ARRAY_LENGTH = Integer.MAX_VALUE - 8;

    /**
     * Upper bound accepted by {@link #withMaxBytes(long)}.
     */
    private static final long MAX_BYTES = MAX_ARRAY_LENGTH;

    /**
     * Upper-case digits for locale-independent byte rendering.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Exact little-endian UTF-32 charset guaranteed by the Java base module.
     */
    @NotNull
    private static final Charset UTF_32_LE = Charset.forName("UTF-32LE");

    /**
     * Exact big-endian UTF-32 charset guaranteed by the Java base module.
     */
    @NotNull
    private static final Charset UTF_32_BE = Charset.forName("UTF-32BE");

    /**
     * Shared loader carrying all strict defaults.
     */
    @NotNull
    private static final SourceLoader STRICT = new SourceLoader(
            StandardCharsets.UTF_8,
            BomPolicy.STRIP_MATCHING,
            MalformedInputPolicy.REPORT,
            DEFAULT_MAX_BYTES,
            false);

    /**
     * Charset used when no byte-order mark selects or refines an encoding.
     */
    @NotNull
    private final Charset charset;

    /**
     * Policy for a leading byte-order mark.
     */
    @NotNull
    private final BomPolicy bomPolicy;

    /**
     * Policy for malformed and unmappable byte sequences.
     */
    @NotNull
    private final MalformedInputPolicy malformedInput;

    /**
     * Maximum number of input bytes accepted by one operation.
     */
    private final long maxBytes;

    /**
     * Whether strict decoding also produces replacement-decoded text after a character-coding failure.
     */
    private final boolean replacementOnFailure;

    /**
     * Stores an already validated immutable policy.
     *
     * @param charset the configured charset
     * @param bomPolicy the leading-mark policy
     * @param malformedInput the decoding-error policy
     * @param maxBytes the byte limit
     * @param replacementOnFailure whether strict failures carry replacement text
     */
    private SourceLoader(@NotNull final Charset charset, @NotNull final BomPolicy bomPolicy,
                         @NotNull final MalformedInputPolicy malformedInput, final long maxBytes,
                         final boolean replacementOnFailure) {
        this.charset = charset;
        this.bomPolicy = bomPolicy;
        this.malformedInput = malformedInput;
        this.maxBytes = maxBytes;
        this.replacementOnFailure = replacementOnFailure;
    }

    /**
     * Returns a loader with the strict defaults.
     *
     * <p>The defaults are UTF-8, {@link BomPolicy#STRIP_MATCHING}, {@link MalformedInputPolicy#REPORT}, a
     * 67,108,864-byte limit and no replacement text on failure. The returned immutable value may be shared.
     *
     * @return the shared strict loader
     */
    @NotNull
    @Contract(pure = true)
    public static SourceLoader strict() {
        return STRICT;
    }

    /**
     * Returns a loader using a different configured charset.
     *
     * <p>The configured charset is used when the mark policy does not select an exact charset. The new loader retains
     * every other setting, and a new instance is returned even when the charset is equal to the current value.
     *
     * @param charset the charset to configure
     * @return a new loader with the supplied charset
     * @throws NullPointerException if {@code charset} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceLoader withCharset(@NotNull final Charset charset) {
        Objects.requireNonNull(charset, "charset");
        return new SourceLoader(charset, this.bomPolicy, this.malformedInput, this.maxBytes,
                this.replacementOnFailure);
    }

    /**
     * Returns a loader using a different leading byte-order-mark policy.
     *
     * <p>The new loader retains every other setting, and a new instance is returned even when the policy is unchanged.
     *
     * @param policy the byte-order-mark policy to configure
     * @return a new loader with the supplied policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceLoader withBomPolicy(@NotNull final BomPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new SourceLoader(this.charset, policy, this.malformedInput, this.maxBytes,
                this.replacementOnFailure);
    }

    /**
     * Returns a loader using a different malformed-input policy.
     *
     * <p>The new loader retains every other setting, and a new instance is returned even when the policy is unchanged.
     *
     * @param policy the malformed-input policy to configure
     * @return a new loader with the supplied policy
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceLoader withMalformedInput(@NotNull final MalformedInputPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new SourceLoader(this.charset, this.bomPolicy, policy, this.maxBytes,
                this.replacementOnFailure);
    }

    /**
     * Returns a loader accepting at most a supplied number of bytes.
     *
     * <p>A zero limit accepts only empty input. The largest accepted limit, 2,147,483,639, is the reliable soft maximum
     * array length used by JDK bulk-reading code. The new loader retains every other setting, and a new instance is
     * returned even when the limit is unchanged.
     *
     * @param maxBytes the inclusive byte limit in {@code [0, 2147483639]}
     * @return a new loader with the supplied limit
     * @throws IllegalArgumentException if {@code maxBytes} is outside {@code [0, 2147483639]}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceLoader withMaxBytes(@Range(from = 0, to = 2_147_483_639L) final long maxBytes) {
        if (maxBytes < 0 || maxBytes > MAX_BYTES) {
            throw new IllegalArgumentException("maxBytes must be in [0, 2147483639]: " + maxBytes);
        }
        return new SourceLoader(this.charset, this.bomPolicy, this.malformedInput, maxBytes,
                this.replacementOnFailure);
    }

    /**
     * Returns a loader that optionally supplies replacement-decoded text with strict decoding failures.
     *
     * <p>Replacement text applies only to malformed input and unmappable characters. I/O, size and unexpected-mark
     * failures never carry replacement text. The new loader retains every other setting, and a new instance is returned
     * even when the flag is unchanged.
     *
     * @param replacementOnFailure whether strict character-coding failures carry replacement text
     * @return a new loader with the supplied setting
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceLoader withReplacementOnFailure(final boolean replacementOnFailure) {
        return new SourceLoader(this.charset, this.bomPolicy, this.malformedInput, this.maxBytes,
                replacementOnFailure);
    }

    /**
     * Returns the configured fallback charset.
     *
     * @return the charset used when a byte-order mark does not select or refine an encoding
     */
    @NotNull
    @Contract(pure = true)
    public Charset charset() {
        return this.charset;
    }

    /**
     * Returns the configured leading byte-order-mark policy.
     *
     * @return the mark policy
     */
    @NotNull
    @Contract(pure = true)
    public BomPolicy bomPolicy() {
        return this.bomPolicy;
    }

    /**
     * Returns the configured malformed-input policy.
     *
     * @return the decoding-error policy
     */
    @NotNull
    @Contract(pure = true)
    public MalformedInputPolicy malformedInput() {
        return this.malformedInput;
    }

    /**
     * Returns the inclusive input byte limit.
     *
     * @return the maximum accepted byte count in {@code [0, 2147483639]}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2_147_483_639L) long maxBytes() {
        return this.maxBytes;
    }

    /**
     * Reports whether strict character-coding failures carry replacement-decoded text.
     *
     * @return {@code true} when replacement text is requested after a decoding failure
     */
    @Contract(pure = true)
    public boolean replacementOnFailure() {
        return this.replacementOnFailure;
    }

    /**
     * Loads a path using its string form as the source display name.
     *
     * <p>The opened stream is always closed. An exception while opening, reading or closing is returned as an I/O
     * problem. The file size is not trusted in advance; the byte limit is enforced while reading.
     *
     * @param path the path to open
     * @return decoded text or a loading problem
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public LoadResult load(@NotNull final Path path) {
        Objects.requireNonNull(path, "path");
        return this.load(path, path.toString());
    }

    /**
     * Loads a path using an explicit source display name.
     *
     * <p>The opened stream is always closed. An exception while opening, reading or closing is returned as an I/O
     * problem. The name is retained verbatim in either the decoded text or the loading problem.
     *
     * @param path the path to open
     * @param name the display name to retain
     * @return decoded text or a loading problem
     * @throws NullPointerException if {@code path} or {@code name} is {@code null}
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public LoadResult load(@NotNull final Path path, @NotNull final String name) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(name, "name");
        try (InputStream input = Files.newInputStream(path)) {
            return readBounded(this, name, input);
        } catch (final IOException exception) {
            return ioFailure(name, exception);
        }
    }

    /**
     * Reads and decodes a caller-owned input stream.
     *
     * <p>Reading stops at end of input or as soon as the byte limit is known to be exceeded. The stream is never
     * closed, marked or reset. An exception while reading is returned as an I/O problem.
     *
     * @param name the display name to retain
     * @param in the stream to read without closing
     * @return decoded text or a loading problem
     * @throws NullPointerException if {@code name} or {@code in} is {@code null}
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public LoadResult read(@NotNull final String name, @NotNull final InputStream in) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(in, "in");
        try {
            return readBounded(this, name, in);
        } catch (final IOException exception) {
            return ioFailure(name, exception);
        }
    }

    /**
     * Decodes an in-memory byte array without modifying or retaining it.
     *
     * <p>The operation is deterministic for an unchanged array, display name and loader policy. Input beyond the byte
     * limit returns a size problem before byte-order-mark inspection or decoding.
     *
     * @param name the display name to retain
     * @param bytes the complete encoded input
     * @return decoded text or a loading problem
     * @throws NullPointerException if {@code name} or {@code bytes} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(pure = true)
    public LoadResult decode(@NotNull final String name, @NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length > this.maxBytes) {
            return tooLarge(name, this.maxBytes);
        }
        return decodeBounded(this, name, bytes);
    }

    /**
     * Compares every policy setting structurally.
     *
     * @param other the value to compare
     * @return {@code true} when {@code other} has the same five settings
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final SourceLoader that
                && this.maxBytes == that.maxBytes
                && this.replacementOnFailure == that.replacementOnFailure
                && this.charset.equals(that.charset)
                && this.bomPolicy == that.bomPolicy
                && this.malformedInput == that.malformedInput;
    }

    /**
     * Returns the structural hash of all five policy settings.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.charset.hashCode();
        result = 31 * result + this.bomPolicy.hashCode();
        result = 31 * result + this.malformedInput.hashCode();
        result = 31 * result + Long.hashCode(this.maxBytes);
        result = 31 * result + Boolean.hashCode(this.replacementOnFailure);
        return result;
    }

    /**
     * Returns a bounded, locale-independent summary of all policy settings.
     *
     * @return the policy in the form
     *         {@code SourceLoader[charset=UTF-8, bom=STRIP_MATCHING, malformed=REPORT, maxBytes=67108864,
     *         replacementOnFailure=false]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "SourceLoader[charset=" + this.charset.name()
                + ", bom=" + this.bomPolicy
                + ", malformed=" + this.malformedInput
                + ", maxBytes=" + this.maxBytes
                + ", replacementOnFailure=" + this.replacementOnFailure + "]";
    }

    /**
     * Reads at most one byte beyond the configured limit before decoding.
     *
     * @param loader the immutable policy governing this operation
     * @param name the display name to retain
     * @param input the open stream
     * @return decoded text or a loading problem
     * @throws IOException if the stream fails while reading
     */
    @NotNull
    private static LoadResult readBounded(@NotNull final SourceLoader loader, @NotNull final String name,
                                          @NotNull final InputStream input) throws IOException {
        final int cap = (int) Math.min(loader.maxBytes + 1L, MAX_ARRAY_LENGTH);
        final byte[] bytes = input.readNBytes(cap);
        if (bytes.length > loader.maxBytes) {
            return tooLarge(name, loader.maxBytes);
        }
        if (hasExtraByteAfterClampedRead(bytes.length, cap, loader.maxBytes, input)) {
            return tooLarge(name, loader.maxBytes);
        }
        return decodeBounded(loader, name, bytes);
    }

    /**
     * Reports whether one byte remains after a clamped bulk read reaches the maximum supported limit.
     *
     * <p>The normal one-byte-past-the-limit read has already proved an oversized input when its returned array is
     * longer than the limit. At the largest supported limit, the bulk-read capacity is clamped to that limit instead,
     * so an exact-capacity result requires one scalar read to distinguish an exact input from an oversized one.
     *
     * @param byteCount the number of bytes returned by the bulk read
     * @param capacity the requested bulk-read capacity
     * @param maxBytes the configured inclusive byte limit
     * @param input the stream to inspect when the bulk read was clamped
     * @return {@code true} when one more byte proves that the input exceeds the limit
     * @throws IOException if the scalar stream read fails
     */
    static boolean hasExtraByteAfterClampedRead(final int byteCount, final int capacity, final long maxBytes,
                                                @NotNull final InputStream input) throws IOException {
        return byteCount == capacity && capacity <= maxBytes && input.read() != -1;
    }

    /**
     * Applies byte-order-mark policy and decodes bytes already known to fit the input limit.
     *
     * @param loader the immutable policy governing this operation
     * @param name the display name to retain
     * @param bytes the bounded input
     * @return decoded text or a loading problem
     */
    @NotNull
    private static LoadResult decodeBounded(@NotNull final SourceLoader loader, @NotNull final String name,
                                            @NotNull final byte @NotNull [] bytes) {
        if (loader.bomPolicy == BomPolicy.KEEP) {
            return decodeContent(name, bytes, 0, loader.charset, loader.malformedInput,
                    loader.replacementOnFailure);
        }

        if (loader.bomPolicy == BomPolicy.DETECT) {
            final int detected = detectedBomLength(bytes);
            final Charset effective = detected == 0 ? loader.charset : charsetForBom(bytes, detected);
            return decodeContent(name, bytes, detected, effective, loader.malformedInput,
                    loader.replacementOnFailure);
        }

        final int matching = matchingBomLength(bytes, loader.charset);
        if (matching != 0) {
            return decodeContent(name, bytes, matching, charsetForBom(bytes, matching), loader.malformedInput,
                    loader.replacementOnFailure);
        }
        final int detected = detectedBomLength(bytes);
        if (detected != 0) {
            final Charset marked = charsetForBom(bytes, detected);
            final String detail = marked.name() + " byte order mark, but decoding as " + loader.charset.name();
            final LoadProblem problem = new LoadProblem(
                    name, LoadProblem.Kind.UNEXPECTED_BYTE_ORDER_MARK, 0, detail);
            return new LoadResult.Failed(problem, null);
        }
        return decodeContent(name, bytes, 0, loader.charset, loader.malformedInput,
                loader.replacementOnFailure);
    }

    /**
     * Drives one decoder in reporting mode and resolves errors according to the supplied policy.
     *
     * @param name the display name to retain
     * @param bytes the complete bounded input
     * @param skip the byte-order-mark prefix length
     * @param effective the exact charset used for decoding
     * @param policy the error policy for this pass
     * @param offerReplacement whether a reporting failure starts one replacement pass
     * @return decoded text or a loading problem
     */
    @NotNull
    private static LoadResult decodeContent(@NotNull final String name,
                                            @NotNull final byte @NotNull [] bytes,
                                            final int skip, @NotNull final Charset effective,
                                            @NotNull final MalformedInputPolicy policy,
                                            final boolean offerReplacement) {
        final CharsetDecoder decoder = effective.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        final ByteBuffer input = ByteBuffer.wrap(bytes, skip, bytes.length - skip);
        CharBuffer output = CharBuffer.allocate(initialCapacity(bytes.length - skip, decoder));
        boolean flushing = false;
        boolean replaced = false;
        while (true) {
            final CoderResult coder = flushing ? decoder.flush(output) : decoder.decode(input, output, true);
            if (coder.isUnderflow()) {
                if (flushing) {
                    break;
                }
                flushing = true;
                continue;
            }
            if (coder.isOverflow()) {
                final CharBuffer grown = grow(output);
                if (grown == null) {
                    return outputTooLarge(name, input.position());
                }
                output = grown;
                continue;
            }

            final LoadProblem.Kind kind = coder.isMalformed()
                    ? LoadProblem.Kind.MALFORMED_INPUT
                    : LoadProblem.Kind.UNMAPPABLE_CHARACTER;
            final int errorOffset = input.position();
            if (policy == MalformedInputPolicy.REPORT) {
                final String detail = flushing
                        ? flushingErrorDetail(kind)
                        : offendingBytes(bytes, errorOffset, coder.length());
                final LoadProblem problem = new LoadProblem(name, kind, errorOffset, detail);
                if (!offerReplacement) {
                    return new LoadResult.Failed(problem, null);
                }
                final LoadResult replacementResult = decodeContent(
                        name, bytes, skip, effective, MalformedInputPolicy.REPLACE, false);
                if (replacementResult instanceof final LoadResult.Loaded loaded) {
                    return new LoadResult.Failed(problem, loaded.text());
                }
                return replacementResult;
            }

            final String replacement = decoder.replacement();
            while (output.remaining() < replacement.length()) {
                final CharBuffer grown = grow(output);
                if (grown == null) {
                    return outputTooLarge(name, input.position());
                }
                output = grown;
            }
            output.put(replacement);
            replaced = true;
            if (flushing) {
                break;
            }
            final int advance = Math.min(coder.length(), input.remaining());
            input.position(input.position() + advance);
        }

        final String text = new String(output.array(), 0, output.position());
        return new LoadResult.Loaded(SourceText.of(name, text, skip), effective, replaced);
    }

    /**
     * Computes a conservative initial output capacity and leaves room for small decoder underestimates.
     *
     * @param byteCount the bytes passed to the decoder
     * @param decoder the fresh decoder
     * @return an initial capacity in {@code [16, 2147483639]}
     */
    private static int initialCapacity(final int byteCount, @NotNull final CharsetDecoder decoder) {
        final double estimate = Math.ceil(byteCount * (double) decoder.averageCharsPerByte()) + 16.0;
        if (estimate >= MAX_ARRAY_LENGTH) {
            return MAX_ARRAY_LENGTH;
        }
        return Math.max(16, (int) estimate);
    }

    /**
     * Grows a character buffer geometrically while preserving its written prefix.
     *
     * @param current the output buffer to grow
     * @return the larger buffer, or {@code null} when no larger supported buffer exists
     */
    @Nullable
    private static CharBuffer grow(@NotNull final CharBuffer current) {
        if (current.capacity() == MAX_ARRAY_LENGTH) {
            return null;
        }
        final long doubled = 2L * current.capacity() + 16L;
        final int capacity = (int) Math.min(doubled, MAX_ARRAY_LENGTH);
        final CharBuffer grown = CharBuffer.allocate(capacity);
        current.flip();
        grown.put(current);
        return grown;
    }

    /**
     * Returns the length of a standard mark belonging to a configured charset.
     *
     * <p>Configured matching precedes generic detection so a little-endian UTF-16 file beginning with U+0000 is not
     * mistaken for UTF-32.
     *
     * @param bytes the complete input
     * @param configured the configured charset
     * @return {@code 0}, {@code 2}, {@code 3} or {@code 4}
     */
    private static int matchingBomLength(@NotNull final byte @NotNull [] bytes, @NotNull final Charset configured) {
        final String name = configured.name();
        return switch (name) {
            case "UTF-8" -> startsWith(bytes, 0xEF, 0xBB, 0xBF) ? 3 : 0;
            case "UTF-16" -> {
                if (startsWith(bytes, 0xFE, 0xFF) || startsWith(bytes, 0xFF, 0xFE)) {
                    yield 2;
                }
                yield 0;
            }
            case "UTF-16BE" -> startsWith(bytes, 0xFE, 0xFF) ? 2 : 0;
            case "UTF-16LE" -> startsWith(bytes, 0xFF, 0xFE) ? 2 : 0;
            case "UTF-32" -> {
                if (startsWith(bytes, 0x00, 0x00, 0xFE, 0xFF)
                        || startsWith(bytes, 0xFF, 0xFE, 0x00, 0x00)) {
                    yield 4;
                }
                yield 0;
            }
            case "UTF-32BE" -> startsWith(bytes, 0x00, 0x00, 0xFE, 0xFF) ? 4 : 0;
            case "UTF-32LE" -> startsWith(bytes, 0xFF, 0xFE, 0x00, 0x00) ? 4 : 0;
            default -> 0;
        };
    }

    /**
     * Detects the longest standard Unicode byte-order mark at the beginning of input.
     *
     * @param bytes the complete input
     * @return {@code 0}, {@code 2}, {@code 3} or {@code 4}
     */
    private static int detectedBomLength(@NotNull final byte @NotNull [] bytes) {
        if (startsWith(bytes, 0x00, 0x00, 0xFE, 0xFF)
                || startsWith(bytes, 0xFF, 0xFE, 0x00, 0x00)) {
            return 4;
        }
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return 3;
        }
        if (startsWith(bytes, 0xFE, 0xFF) || startsWith(bytes, 0xFF, 0xFE)) {
            return 2;
        }
        return 0;
    }

    /**
     * Selects the exact standard charset represented by a detected mark.
     *
     * @param bytes the input beginning with the mark
     * @param length the detected mark length
     * @return the exact UTF charset represented by the mark
     * @throws IllegalArgumentException if {@code length} does not identify a supported mark in {@code bytes}
     */
    @NotNull
    private static Charset charsetForBom(@NotNull final byte @NotNull [] bytes, final int length) {
        if (length == 4 && startsWith(bytes, 0x00, 0x00, 0xFE, 0xFF)) {
            return UTF_32_BE;
        }
        if (length == 4 && startsWith(bytes, 0xFF, 0xFE, 0x00, 0x00)) {
            return UTF_32_LE;
        }
        if (length == 3 && startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return StandardCharsets.UTF_8;
        }
        if (length == 2 && startsWith(bytes, 0xFE, 0xFF)) {
            return StandardCharsets.UTF_16BE;
        }
        if (length == 2 && startsWith(bytes, 0xFF, 0xFE)) {
            return StandardCharsets.UTF_16LE;
        }
        throw new IllegalArgumentException("unsupported byte-order mark length: " + length);
    }

    /**
     * Tests whether input begins with unsigned byte values.
     *
     * @param bytes the complete input
     * @param expected the expected unsigned byte values
     * @return {@code true} when every expected byte is present at the same leading index
     */
    @Contract(pure = true)
    private static boolean startsWith(@NotNull final byte @NotNull [] bytes, final int @NotNull ... expected) {
        if (bytes.length < expected.length) {
            return false;
        }
        for (int index = 0; index < expected.length; index++) {
            if ((bytes[index] & 0xFF) != expected[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Describes a decoding error reported after the decoder consumed every input byte.
     *
     * @param kind the decoder error category
     * @return a stable end-of-input detail for the error category
     */
    @NotNull
    private static String flushingErrorDetail(@NotNull final LoadProblem.Kind kind) {
        return kind == LoadProblem.Kind.MALFORMED_INPUT
                ? "decoder reported malformed input after end of input"
                : "decoder reported unmappable character after end of input";
    }

    /**
     * Renders a bounded offending byte range as upper-case hexadecimal pairs.
     *
     * @param bytes the complete input
     * @param offset the first offending byte
     * @param reportedLength the decoder-reported sequence length
     * @return up to sixteen byte pairs followed by {@code " ..."} when more bytes were reported
     */
    @NotNull
    private static String offendingBytes(@NotNull final byte @NotNull [] bytes, final int offset,
                                         final int reportedLength) {
        final int available = Math.min(reportedLength, Math.max(0, bytes.length - offset));
        final int displayed = Math.min(16, available);
        final StringBuilder detail = new StringBuilder(displayed * 3 + (available > displayed ? 4 : 0));
        for (int index = 0; index < displayed; index++) {
            if (index != 0) {
                detail.append(' ');
            }
            final int value = bytes[offset + index] & 0xFF;
            detail.append(HEX[value >>> 4]);
            detail.append(HEX[value & 0x0F]);
        }
        if (available > displayed) {
            detail.append(" ...");
        }
        return detail.toString();
    }

    /**
     * Creates a size-limit failure at the configured limit.
     *
     * @param name the source display name
     * @param maxBytes the configured byte limit
     * @return a failed result without replacement text
     */
    @NotNull
    private static LoadResult.Failed tooLarge(@NotNull final String name, final long maxBytes) {
        final LoadProblem problem = new LoadProblem(
                name, LoadProblem.Kind.TOO_LARGE, maxBytes, "more than " + maxBytes + " bytes");
        return new LoadResult.Failed(problem, null);
    }

    /**
     * Creates a decoded-text capacity failure at the byte position that needs more output space.
     *
     * @param name the source display name
     * @param byteOffset the byte offset at which output capacity was exhausted
     * @return a failed result without replacement text
     */
    @NotNull
    static LoadResult.Failed outputTooLarge(@NotNull final String name, final long byteOffset) {
        final LoadProblem problem = new LoadProblem(
                name, LoadProblem.Kind.TOO_LARGE, byteOffset, "decoded text exceeds maximum supported length");
        return new LoadResult.Failed(problem, null);
    }

    /**
     * Converts an I/O exception into the stable loading-result shape.
     *
     * @param name the source display name
     * @param exception the opening, reading or closing failure
     * @return a failed result without replacement text
     */
    @NotNull
    private static LoadResult.Failed ioFailure(@NotNull final String name, @NotNull final IOException exception) {
        final String detail;
        if (exception instanceof NoSuchFileException) {
            detail = "no such file";
        } else if (exception instanceof AccessDeniedException) {
            detail = "access denied";
        } else if (exception.getMessage() == null) {
            detail = exception.getClass().getSimpleName();
        } else {
            detail = exception.getClass().getSimpleName() + ": " + exception.getMessage();
        }
        final LoadProblem problem = new LoadProblem(name, LoadProblem.Kind.IO, -1, detail);
        return new LoadResult.Failed(problem, null);
    }
}
