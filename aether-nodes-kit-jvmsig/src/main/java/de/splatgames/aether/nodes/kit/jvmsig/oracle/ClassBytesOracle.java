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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.attribute.InnerClassInfo;
import java.lang.classfile.attribute.SignatureAttribute;
import java.util.Objects;

/**
 * Describes classes directly from class-file bytes without loading them.
 *
 * <p>The complete parse and every lazy class-file accessor execute inside the malformed-input boundary because an
 * invalid constant-pool reference can fail after the initial parse. The boundary catches
 * {@link IllegalArgumentException} and the class-file API's {@link ClassCastException} for malformed
 * context-sensitive attributes; unrelated runtime failures surface. A malformed generic signature degrades only the
 * type-parameter count; the remaining class metadata stays present. The single {@code InnerClasses} scan is iterative
 * and linear in the supplied class file.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe when their byte source obeys its SPI contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOracle#fromClassBytes(ClassBytesSource)
 */
final class ClassBytesOracle implements ClassOracle {

    /**
     * The source queried once per lookup.
     */
    @NotNull
    private final ClassBytesSource source;

    /**
     * Creates a class-file oracle over an explicit source.
     *
     * @param source the class byte source
     */
    ClassBytesOracle(@NotNull final ClassBytesSource source) {
        this.source = source;
    }

    /**
     * Parses and describes one class file, converting malformed bytes to an unknown answer.
     *
     * @param internalName the validated class internal name
     * @return an absent answer for missing bytes, an unknown answer for unusable bytes, or parsed metadata
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if {@code internalName} is malformed
     * @throws RuntimeException if the source fails
     */
    @Override
    @NotNull
    public ClassInfo lookup(@NotNull final String internalName) {
        final String checkedName = JvmNames.requireInternalName(
                Objects.requireNonNull(internalName, "internalName"), "class internal name");
        final byte[] bytes = this.source.read(checkedName);
        if (bytes == null) {
            return ClassInfo.absent(checkedName);
        }

        try {
            final ClassModel model = ClassFile.of().parse(bytes);
            if (!model.thisClass().asInternalName().equals(checkedName)) {
                return ClassInfo.unknown(checkedName);
            }

            final int classMask = model.flags().flagsMask();
            final ClassKind kind = (classMask & ClassFile.ACC_INTERFACE) != 0
                    ? ClassKind.INTERFACE
                    : ClassKind.CLASS;
            final boolean enumType = (classMask & ClassFile.ACC_ENUM) != 0
                    && model.superclass()
                    .map(entry -> entry.asInternalName().equals("java/lang/Enum"))
                    .orElse(false);
            final ClassInfo.Builder builder = ClassInfo.present(checkedName, kind).enumType(enumType);
            addNesting(builder, model, checkedName);
            return builder.typeParameterCount(typeParameterCount(model)).build();
        } catch (final IllegalArgumentException | ClassCastException malformed) {
            return ClassInfo.unknown(checkedName);
        }
    }

    /**
     * Adds the first self-entry's nesting evidence to a present-value builder.
     *
     * @param builder the result builder
     * @param model the parsed class model
     * @param internalName the model's already verified internal name
     */
    private static void addNesting(@NotNull final ClassInfo.Builder builder,
            @NotNull final ClassModel model,
            @NotNull final String internalName) {
        final InnerClassInfo self = findSelfEntry(model, internalName);
        if (self == null) {
            builder.nestKind(NestKind.TOP_LEVEL);
            return;
        }
        if (self.innerName().isEmpty() || self.outerClass().isEmpty()) {
            builder.nestKind(NestKind.LOCAL_OR_ANONYMOUS);
            final String enclosingName = model.findAttribute(Attributes.enclosingMethod())
                    .map(attribute -> attribute.enclosingClass().asInternalName())
                    .orElseGet(() -> self.outerClass()
                            .map(entry -> entry.asInternalName())
                            .orElse(null));
            if (enclosingName != null) {
                builder.outerInternalName(enclosingName);
            }
            return;
        }

        final NestKind nestKind = (self.flagsMask() & ClassFile.ACC_STATIC) != 0
                ? NestKind.STATIC_MEMBER
                : NestKind.INNER_MEMBER;
        builder.nestKind(nestKind)
                .outerInternalName(self.outerClass().orElseThrow().asInternalName());
    }

    /**
     * Finds the first {@code InnerClasses} entry that describes the class itself.
     *
     * @param model the parsed class model
     * @param internalName the model's internal name
     * @return the first self entry, or {@code null} when none exists
     */
    @Nullable
    private static InnerClassInfo findSelfEntry(@NotNull final ClassModel model,
            @NotNull final String internalName) {
        final java.lang.classfile.attribute.InnerClassesAttribute attribute =
                model.findAttribute(Attributes.innerClasses()).orElse(null);
        if (attribute == null) {
            return null;
        }
        for (final InnerClassInfo candidate : attribute.classes()) {
            if (candidate.innerClass().asInternalName().equals(internalName)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Reads the generic declaration arity without discarding other metadata for a malformed signature.
     *
     * @param model the parsed class model
     * @return zero without a Signature attribute, the parsed arity, or {@code -1} for malformed signature text
     */
    private static int typeParameterCount(@NotNull final ClassModel model) {
        final SignatureAttribute signature = model.findAttribute(Attributes.signature()).orElse(null);
        if (signature == null) {
            return 0;
        }
        try {
            return ClassSignature.parseFrom(signature.signature().stringValue()).typeParameters().size();
        } catch (final IllegalArgumentException malformed) {
            return -1;
        }
    }

    /**
     * Returns a bounded rendering of the backing byte source.
     *
     * @return text such as {@code ClassOracle.fromClassBytes(classes)}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String toString() {
        return "ClassOracle.fromClassBytes(" + JvmNames.bounded(String.valueOf(this.source)) + ")";
    }
}
