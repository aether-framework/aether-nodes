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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import de.splatgames.aether.nodes.jvm.line.JvmSmap;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.attribute.SourceDebugExtensionAttribute;
import java.lang.constant.ClassDesc;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Holds one complete emitted class file and its source and method metadata.
 *
 * <h2>Contract</h2>
 * <p>Bytes are copied when the value is created and on every {@link #bytes()} call. Method metrics and warnings
 * preserve class-file method order and are unmodifiable. {@link #classFilePath()} derives the portable resource path
 * from the nominal descriptor; for example, {@code com.example.Answer} becomes
 * {@code com/example/Answer.class}.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. Equality compares all retained state structurally, and
 * the deterministic hash is cached at construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmEmitResult.Emitted
 */
public final class EmittedClass {

    /**
     * Maximum binary-name text retained by {@link #toString()}.
     */
    private static final int MAX_TO_STRING_NAME = 160;

    /**
     * Nominal name used as the class-file {@code this_class}.
     */
    @NotNull
    private final ClassDesc name;

    /**
     * Owned complete class-file bytes.
     */
    @NotNull
    private final byte[] bytes;

    /**
     * Immutable mapping from generated line numbers to guest spans.
     */
    @NotNull
    private final JvmLineMap lineMap;

    /**
     * Method-body metrics in class-file order.
     */
    @NotNull
    private final @Unmodifiable List<MethodMetrics> methods;

    /**
     * Non-fatal diagnostics in class-file method order.
     */
    @NotNull
    private final @Unmodifiable List<Diagnostic> warnings;

    /**
     * Cached deterministic structural hash.
     */
    private final int hashCode;

    /**
     * Creates an owned immutable emission value after all class-file checks have passed.
     *
     * @param name the emitted nominal class name
     * @param bytes the complete class-file bytes to copy
     * @param lineMap the immutable source mapping
     * @param methods method-body metrics in class-file order
     * @param warnings non-fatal diagnostics in class-file method order
     * @throws NullPointerException if an argument or list element is {@code null}
     */
    EmittedClass(@NotNull final ClassDesc name, @NotNull final byte[] bytes, @NotNull final JvmLineMap lineMap,
                 @NotNull final List<MethodMetrics> methods, @NotNull final List<Diagnostic> warnings) {
        this.name = Objects.requireNonNull(name, "name");
        this.bytes = Objects.requireNonNull(bytes, "bytes").clone();
        this.lineMap = Objects.requireNonNull(lineMap, "lineMap");
        this.methods = List.copyOf(Objects.requireNonNull(methods, "methods"));
        this.warnings = List.copyOf(Objects.requireNonNull(warnings, "warnings"));
        int hash = this.name.descriptorString().hashCode();
        hash = 31 * hash + Arrays.hashCode(this.bytes);
        hash = 31 * hash + this.lineMap.hashCode();
        this.hashCode = hash;
    }

    /**
     * Returns the nominal emitted class name.
     *
     * @return the immutable class-or-interface descriptor
     */
    @NotNull
    @Contract(pure = true)
    public ClassDesc name() {
        return this.name;
    }

    /**
     * Returns a defensive copy of the complete class file.
     *
     * @return a new byte array on every call
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public byte[] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns the encoded class-file size without copying bytes.
     *
     * @return the number of bytes in {@link #bytes()}
     */
    @Contract(pure = true)
    public int size() {
        return this.bytes.length;
    }

    /**
     * Returns the generated-line mapping retained with the class.
     *
     * @return the immutable map, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public JvmLineMap lineMap() {
        return this.lineMap;
    }

    /**
     * Returns method-body metrics in class-file order.
     *
     * @return an unmodifiable list omitting abstract and native methods
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<MethodMetrics> methods() {
        return this.methods;
    }

    /**
     * Returns non-fatal emission diagnostics in class-file method order.
     *
     * @return an unmodifiable list of size warnings
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Diagnostic> warnings() {
        return this.warnings;
    }

    /**
     * Returns a new emission whose class contains exactly one source-debug extension with the supplied text.
     *
     * <p>Any existing {@code SourceDebugExtension} is removed before the replacement is appended. Method code, stack
     * maps, every other class-file attribute and all retained emission metadata are preserved. Applying the operation
     * to equal bytes and text is deterministic. The payload uses modified UTF-8; no SMAP syntax validation is
     * performed.
     *
     * @param smap arbitrary source-debug extension text
     * @return a new immutable emission containing the replacement attribute
     * @throws NullPointerException if {@code smap} is {@code null}
     * @throws IllegalArgumentException if the class-file API rejects parsing or rewriting, including constant-pool
     *         overflow caused by the attribute name
     * @see JvmSmap#embed(EmittedClass, de.splatgames.aether.nodes.source.SourceMap,
     *         de.splatgames.aether.nodes.emit.sourcemap.SmapOptions)
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public EmittedClass withSourceDebugExtension(@NotNull final String smap) {
        Objects.requireNonNull(smap, "smap");
        try {
            final ClassFile classFile = ClassFile.of();
            final byte[] transformed = classFile.transformClass(
                    classFile.parse(this.bytes),
                    ClassTransform.dropping(element -> element instanceof SourceDebugExtensionAttribute)
                            .andThen(ClassTransform.endHandler(
                                    classBuilder -> classBuilder.with(JvmSmap.attribute(smap)))));
            return new EmittedClass(this.name, transformed, this.lineMap, this.methods, this.warnings);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException(
                    "could not embed source debug extension: " + ClassFileFailures.message(exception), exception);
        }
    }

    /**
     * Returns the portable relative path for storing the class file.
     *
     * @return the internal JVM name followed by {@code .class}
     */
    @NotNull
    @Contract(pure = true)
    public String classFilePath() {
        final String descriptor = this.name.descriptorString();
        return descriptor.substring(1, descriptor.length() - 1) + ".class";
    }

    /**
     * Compares nominal name spellings, bytes and all retained metadata structurally.
     *
     * @param other the candidate value
     * @return {@code true} when every retained value is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof EmittedClass that)) {
            return false;
        }
        return this.name.descriptorString().equals(that.name.descriptorString())
                && Arrays.equals(this.bytes, that.bytes)
                && this.lineMap.equals(that.lineMap)
                && this.methods.equals(that.methods)
                && this.warnings.equals(that.warnings);
    }

    /**
     * Returns the cached deterministic hash of the nominal name, bytes and line map.
     *
     * @return the cached structural hash code
     */
    @Override
    public int hashCode() {
        return this.hashCode;
    }

    /**
     * Returns a bounded class, size and metadata-count summary.
     *
     * @return a summary that never expands bytes, mappings or diagnostics
     */
    @NotNull
    @Override
    public String toString() {
        final String binaryName = ClassFileFailures.summarize(
                ClassFileFailures.binaryName(this.name), MAX_TO_STRING_NAME);
        return "EmittedClass[" + binaryName + ", " + this.bytes.length + " bytes, " + this.methods.size()
                + " methods, " + this.warnings.size() + " warnings]";
    }
}
