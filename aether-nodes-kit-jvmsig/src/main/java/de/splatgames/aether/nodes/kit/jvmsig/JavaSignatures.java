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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrintOptions;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrinter;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

/**
 * Provides the shortest path from Java-like type text to JVM descriptors.
 *
 * <p>Throwing compilation operations use {@link SignatureCompiler#defaults()}, ignore warnings, and convert diagnostic
 * errors to {@link InvalidSignatureException}. Try operations expose the complete result. Reverse operations render
 * constant descriptors as Java-like text without class lookup. The default compiler knows JDK platform classes but
 * never loads application classes.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=javaSignaturesMethodType :
 * final MethodTypeDesc onPacket = JavaSignatures.methodType(
 *         "void onPacket(String channel, byte[] payload)");
 * // onPacket.descriptorString() -> (Ljava/lang/String;[B)V
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>The static facade is stateless and thread-safe. Calls delegate to an immutable shared compiler whose mutable state
 * is confined to each call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler
 * @see SignaturePrinter
 */
public final class JavaSignatures {

    /**
     * Prevents instantiation of the static facade.
     */
    private JavaSignatures() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles a method declaration to a constant method-type descriptor.
     *
     * @param signature complete Java-like method signature
     * @return the validated method-type descriptor
     * @throws NullPointerException if {@code signature} is {@code null}
     * @throws InvalidSignatureException if compilation reports an error
     */
    @NotNull
    public static MethodTypeDesc methodType(@NotNull final String signature) {
        return method(signature).methodTypeDesc();
    }

    /**
     * Compiles a method declaration to its erased JVM descriptor string.
     *
     * @param signature complete Java-like method signature
     * @return text such as {@code (Ljava/lang/String;)V}
     * @throws NullPointerException if {@code signature} is {@code null}
     * @throws InvalidSignatureException if compilation reports an error
     */
    @NotNull
    public static String methodDescriptor(@NotNull final String signature) {
        return method(signature).descriptor();
    }

    /**
     * Compiles a standalone non-void type to a constant descriptor.
     *
     * @param type Java-like type text
     * @return primitive, array, class, or interface descriptor
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws InvalidSignatureException if compilation reports an error, including {@code AN1060} for {@code void}
     */
    @NotNull
    public static ClassDesc classDesc(@NotNull final String type) {
        return tryType(type).valueOrThrow().classDesc();
    }

    /**
     * Compiles a standalone non-void type to its erased JVM field descriptor string.
     *
     * @param type Java-like type text
     * @return text such as {@code I}, {@code [B}, or {@code Ljava/lang/String;}
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws InvalidSignatureException if compilation reports an error
     */
    @NotNull
    public static String fieldDescriptor(@NotNull final String type) {
        return tryType(type).valueOrThrow().descriptor();
    }

    /**
     * Renders a method descriptor as Java-like text with no method or parameter names.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=javaSignaturesToJavaLike :
     * final String text = JavaSignatures.toJavaLike(MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[B)V"));
     * // text -> void (String, byte[])
     * }
     * <!-- @formatter:on -->
     *
     * @param descriptor constant method descriptor
     * @return text such as {@code void (String, int[])}
     * @throws NullPointerException if {@code descriptor} is {@code null}
     */
    @NotNull
    public static String toJavaLike(@NotNull final MethodTypeDesc descriptor) {
        return SignaturePrinter.method(
                Objects.requireNonNull(descriptor, "descriptor"), null, SignaturePrintOptions.defaults());
    }

    /**
     * Renders a type descriptor as Java-like text.
     *
     * <p>Direct java.lang classes are shortened. Nested separators become dots except before a digit and at dollar-sign
     * runs or name edges. For example, {@code Ljava/util/Map$Entry;} becomes {@code java.util.Map.Entry}, while
     * {@code LOuter$1Local;} remains {@code Outer$1Local}.
     *
     * @param type primitive, void, array, class, or interface descriptor
     * @return Java-like type text
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static String toJavaLike(@NotNull final ClassDesc type) {
        return SignaturePrinter.type(Objects.requireNonNull(type, "type"), SignaturePrintOptions.defaults());
    }

    /**
     * Compiles a method declaration and fails fast on diagnostic errors.
     *
     * @param signature complete Java-like method signature
     * @return immutable compiled method
     * @throws NullPointerException if {@code signature} is {@code null}
     * @throws InvalidSignatureException if compilation reports an error
     */
    @NotNull
    public static CompiledMethod method(@NotNull final String signature) {
        return tryMethod(signature).valueOrThrow();
    }

    /**
     * Compiles a method declaration while retaining diagnostics.
     *
     * @param signature complete Java-like method signature
     * @return result containing a value exactly when no errors were reported
     * @throws NullPointerException if {@code signature} is {@code null}
     */
    @NotNull
    public static SignatureResult<CompiledMethod> tryMethod(@NotNull final String signature) {
        return SignatureCompiler.defaults().method(Objects.requireNonNull(signature, "signature"));
    }

    /**
     * Compiles a standalone non-void type while retaining diagnostics.
     *
     * @param type Java-like type text
     * @return result containing a value exactly when no errors were reported
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    public static SignatureResult<CompiledType> tryType(@NotNull final String type) {
        return SignatureCompiler.defaults().type(Objects.requireNonNull(type, "type"));
    }
}
