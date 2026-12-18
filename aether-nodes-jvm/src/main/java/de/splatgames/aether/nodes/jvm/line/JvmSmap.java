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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.emit.sourcemap.SmapOptions;
import de.splatgames.aether.nodes.emit.sourcemap.SmapResult;
import de.splatgames.aether.nodes.emit.sourcemap.SmapWriter;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.attribute.SourceDebugExtensionAttribute;
import java.util.Objects;

/**
 * Writes and embeds JSR-45 source debug maps for an emitted class's retained JVM line map.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=embedSmap :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "value"));
 * final LineMapper lines = LineMapper.synthetic();
 * final EmittedClass emitted = JvmEmitter.defaults().emit(
 *         ClassDesc.of("example.Generated"), lines, classBuilder -> classBuilder.withMethodBody(
 *                 "run", MethodTypeDesc.of(ConstantDescs.CD_void),
 *                 ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
 *                     lines.mark(code, unit.span());
 *                     code.return_();
 *                 })).emittedOrThrow();
 * final EmittedClass debug = JvmSmap.embed(emitted, sources, SmapOptions.defaults());
 * return ClassFile.of().parse(debug.bytes()).findAttribute(Attributes.sourceDebugExtension()).isPresent();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <p>The SMAP output lines are the unsigned JVM line numbers retained by {@link JvmLineMap}. Source spans and omission
 * reporting are delegated to {@link SmapWriter}; the default stratum is {@code Guest}. The SMAP output-file header is
 * the completed class's non-empty {@code SourceFile} value with CR and LF replaced by spaces, which also becomes the
 * debugger's Java-stratum file name. A missing attribute and an attribute written with an empty value are both retained
 * as {@code null} by {@link JvmLineMap#sourceFileName()} and cannot produce a SMAP.
 *
 * <p>The JVM ignores {@code SourceDebugExtension} for execution and ordinary stack traces. Debuggers may apply its
 * default stratum. The attribute is meaningful from class-file major version 49 and is ignored on older versions. Its
 * payload uses modified UTF-8 and has no 65,535-byte class-file limit. Very old debugging JVMs affected by JDK-6294277
 * could crash on payloads above 64 KiB; current JVMs accept larger payloads.
 *
 * <h2>Thread safety</h2>
 * <p>Every operation is stateless and thread-safe. Inputs and the returned {@link EmittedClass} remain immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EmittedClass#withSourceDebugExtension(String)
 */
public final class JvmSmap {

    /**
     * Attribute header bytes excluded from the largest allocatable payload.
     */
    private static final int ATTRIBUTE_HEADER_BYTES = 8;

    /**
     * Prevents construction of the stateless SMAP bridge.
     */
    private JvmSmap() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes complete SMAP text and discards the count of unavailable source locations.
     *
     * @param emitted the complete class whose line map carries a non-empty source-file name
     * @param sources the source lineage owning every retained mapping span
     * @param options SMAP resolution, path and stratum options
     * @return complete SMAP text with LF line endings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the class's {@code SourceFile} attribute is absent or was written empty
     */
    @NotNull
    public static String smap(@NotNull final EmittedClass emitted, @NotNull final SourceMap sources,
                              @NotNull final SmapOptions options) {
        return smapWithReport(emitted, sources, options).smap();
    }

    /**
     * Writes complete SMAP text and reports mappings omitted because their source location is unavailable.
     *
     * @param emitted the complete class whose line map carries a non-empty source-file name
     * @param sources the source lineage owning every retained mapping span
     * @param options SMAP resolution, path and stratum options
     * @return complete SMAP text and the number of omitted line mappings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the class's {@code SourceFile} attribute is absent or was written empty
     */
    @NotNull
    public static SmapResult smapWithReport(@NotNull final EmittedClass emitted,
            @NotNull final SourceMap sources,
            @NotNull final SmapOptions options) {
        Objects.requireNonNull(emitted, "emitted");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(options, "options");
        final String sourceFileName = emitted.lineMap().sourceFileName();
        if (sourceFileName == null) {
            throw new IllegalArgumentException("class " + ClassFileFailures.binaryName(emitted.name())
                    + " has no usable SourceFile value; emit it with LineMapper.synthetic() or LineMapper.direct(...)");
        }
        final String outputFileName = sourceFileName.replace('\r', ' ').replace('\n', ' ');
        return SmapWriter.writeWithReport(outputFileName, emitted.lineMap().entries(), sources, options);
    }

    /**
     * Encodes arbitrary text as the exact modified-UTF-8 payload of a source-debug extension.
     *
     * <p>No SMAP syntax validation is performed; debuggers ignore a payload that they do not recognize. NUL is encoded
     * as {@code C0 80}, and each UTF-16 surrogate is encoded independently as a three-byte unit.
     *
     * @param smap arbitrary source-debug extension text
     * @return a new bound source-debug extension attribute
     * @throws NullPointerException if {@code smap} is {@code null}
     * @throws IllegalArgumentException if the encoded payload cannot fit in a Java byte array plus its attribute header
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public static SourceDebugExtensionAttribute attribute(@NotNull final String smap) {
        Objects.requireNonNull(smap, "smap");
        final int length = JavaLiterals.modifiedUtf8Length(smap);
        if (length > Integer.MAX_VALUE - ATTRIBUTE_HEADER_BYTES) {
            throw new IllegalArgumentException(
                    "source debug extension is too large to encode: " + length + " modified UTF-8 bytes");
        }
        return SourceDebugExtensionAttribute.of(modifiedUtf8Bytes(smap, length));
    }

    /**
     * Writes a SMAP and returns a new emitted class containing it as the sole source-debug extension.
     *
     * @param emitted the complete class whose line map carries a non-empty source-file name
     * @param sources the source lineage owning every retained mapping span
     * @param options SMAP resolution, path and stratum options
     * @return a new immutable emission with embedded SMAP bytes
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the class's {@code SourceFile} attribute is absent or empty, or rewriting
     *         is rejected
     */
    @NotNull
    @CheckReturnValue
    @Contract("_, _, _ -> new")
    public static EmittedClass embed(@NotNull final EmittedClass emitted, @NotNull final SourceMap sources,
                                     @NotNull final SmapOptions options) {
        Objects.requireNonNull(emitted, "emitted");
        return emitted.withSourceDebugExtension(smap(emitted, sources, options));
    }

    /**
     * Encodes modified UTF-8 using the same per-UTF-16-unit byte counts as
     * {@link JavaLiterals#modifiedUtf8Length(String)}.
     *
     * @param text non-null UTF-16 input
     * @param length exact encoded byte length
     * @return a new array filled with modified-UTF-8 bytes
     */
    @NotNull
    private static byte[] modifiedUtf8Bytes(@NotNull final String text, final int length) {
        final byte[] bytes = new byte[length];
        int offset = 0;
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            if (unit >= 0x0001 && unit <= 0x007f) {
                bytes[offset++] = (byte) unit;
            } else if (unit <= 0x07ff) {
                bytes[offset++] = (byte) (0xc0 | ((unit >> 6) & 0x1f));
                bytes[offset++] = (byte) (0x80 | (unit & 0x3f));
            } else {
                bytes[offset++] = (byte) (0xe0 | ((unit >> 12) & 0x0f));
                bytes[offset++] = (byte) (0x80 | ((unit >> 6) & 0x3f));
                bytes[offset++] = (byte) (0x80 | (unit & 0x3f));
            }
        }
        return bytes;
    }
}
