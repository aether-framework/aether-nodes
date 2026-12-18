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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes every text compiler entry with validity, range, determinism, and JDK round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureCompilerFuzzTest {

    /**
     * Deterministic resolver that exercises known and assumed class paths without class loading.
     */
    @NotNull
    private static final SignatureCompiler COMPILER = SignatureCompiler.builder()
            .oracle(ClassOracle.of(List.of(
                    ClassInfo.present("java/lang/String", ClassKind.CLASS).typeParameterCount(0).build(),
                    ClassInfo.present("java/lang/Object", ClassKind.CLASS).typeParameterCount(0).build(),
                    ClassInfo.present("java/lang/Number", ClassKind.CLASS).typeParameterCount(0).build(),
                    ClassInfo.present("java/util/List", ClassKind.INTERFACE).typeParameterCount(1).build(),
                    ClassInfo.present("java/util/Map", ClassKind.INTERFACE).typeParameterCount(2).build(),
                    ClassInfo.present("a/O", ClassKind.CLASS).typeParameterCount(1).build(),
                    ClassInfo.present("a/O$I", ClassKind.CLASS).nestKind(NestKind.INNER_MEMBER)
                            .outerInternalName("a/O").typeParameterCount(1).build())))
            .imports(Imports.builder().onDemand("java.util").build())
            .build();

    /**
     * Context that makes simple inner-member resolution exercise implicit outer qualification.
     */
    @NotNull
    private static final SignatureContext INNER_MEMBER_CONTEXT = SignatureContext.builder()
            .declaringClass(ClassDesc.ofDescriptor("La/O;"))
            .classTypeParameters("<A>")
            .build();

    /**
     * Enum-constructor context that exercises the two synthetic enum parameters.
     */
    @NotNull
    private static final SignatureContext ENUM_CONSTRUCTOR_CONTEXT = SignatureContext.builder()
            .declaringClass(ClassDesc.ofDescriptor("La/E;"))
            .constructorShape(ConstructorShape.ENUM)
            .build();

    /**
     * Inner-constructor context with an explicit outer descriptor.
     */
    @NotNull
    private static final SignatureContext CONSTRUCTOR_CONTEXT = SignatureContext.builder()
            .declaringClass(ClassDesc.ofDescriptor("La/B$C;"))
            .constructorShape(ConstructorShape.INNER)
            .outerClass(ClassDesc.ofDescriptor("La/B;"))
            .build();

    @FuzzTest
    void methodNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SignatureResult<CompiledMethod> first = COMPILER.method(text);
        final SignatureResult<CompiledMethod> second = COMPILER.method(text);
        checkCommon(first, second, text.length());
        final SignatureResult<CompiledMethod> contextual = COMPILER.method(
                SignatureInput.of(text), INNER_MEMBER_CONTEXT);
        checkCommon(contextual, contextual, text.length());
        if (first.value() != null) {
            final CompiledMethod value = first.valueOrThrow();
            assertThat(MethodTypeDesc.ofDescriptor(value.descriptor()).descriptorString())
                    .isEqualTo(value.descriptor());
            assertThat(MethodSignature.parseFrom(value.genericSignature()).signatureString())
                    .isEqualTo(value.genericSignature());
        }
    }

    @FuzzTest
    void typeNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SignatureResult<CompiledType> first = COMPILER.type(text);
        final SignatureResult<CompiledType> second = COMPILER.type(text);
        checkCommon(first, second, text.length());
        checkType(first);
    }

    @FuzzTest
    void constructorNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SignatureInput input = SignatureInput.of(text);
        final SignatureResult<CompiledMethod> first = COMPILER.constructor(input, CONSTRUCTOR_CONTEXT);
        final SignatureResult<CompiledMethod> second = COMPILER.constructor(input, CONSTRUCTOR_CONTEXT);
        checkCommon(first, second, text.length());
        final SignatureResult<CompiledMethod> enumeration = COMPILER.constructor(input, ENUM_CONSTRUCTOR_CONTEXT);
        checkCommon(enumeration, enumeration, text.length());
        if (first.value() != null) {
            final CompiledMethod value = first.valueOrThrow();
            assertThat(MethodTypeDesc.ofDescriptor(value.descriptor()).descriptorString())
                    .isEqualTo(value.descriptor());
            assertThat(MethodSignature.parseFrom(value.genericSignature()).signatureString())
                    .isEqualTo(value.genericSignature());
        }
    }

    @FuzzTest
    void fieldNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SignatureInput input = SignatureInput.of(text);
        final SignatureResult<CompiledType> first = COMPILER.field(input, SignatureContext.none());
        final SignatureResult<CompiledType> second = COMPILER.field(input, SignatureContext.none());
        checkCommon(first, second, text.length());
        checkType(first);
    }

    /**
     * Checks result invariants shared by every entry.
     *
     * @param first first compilation
     * @param second repeated compilation
     * @param length source length
     */
    private static void checkCommon(@NotNull final SignatureResult<?> first,
            @NotNull final SignatureResult<?> second,
            final int length) {
        assertThat(first.value() == null).isEqualTo(first.hasErrors());
        assertThat(second.value()).isEqualTo(first.value());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        for (final Diagnostic diagnostic : first.diagnostics()) {
            assertThat(diagnostic.anchorSpan()).isNotNull().satisfies(span -> {
                assertThat(span.start()).isBetween(0, length);
                assertThat(span.end()).isBetween(span.start(), length);
            });
        }
    }

    /**
     * Round-trips an accepted field or standalone type through JDK parsers.
     *
     * @param result compilation result
     */
    private static void checkType(@NotNull final SignatureResult<CompiledType> result) {
        if (result.value() == null) {
            return;
        }
        final CompiledType value = result.valueOrThrow();
        assertThat(ClassDesc.ofDescriptor(value.descriptor()).descriptorString()).isEqualTo(value.descriptor());
        assertThat(Signature.parseFrom(value.genericSignature()).signatureString())
                .isEqualTo(value.genericSignature());
    }
}
