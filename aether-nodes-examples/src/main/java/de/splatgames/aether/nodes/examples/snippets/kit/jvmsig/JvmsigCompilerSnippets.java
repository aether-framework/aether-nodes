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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.CompiledClass;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledType;
import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.ClassFile;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

/**
 * Provides compiled snippets for the Java-like signature compiler and facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmsigCompilerSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private JvmsigCompilerSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Uses the level-one facade to create a method-type descriptor.
     *
     * @return the descriptor string shown in the snippet
     */
    @NotNull
    public static String javaSignaturesMethodType() {
        // @formatter:off
        // @start region="javaSignaturesMethodType"
        final MethodTypeDesc onPacket = JavaSignatures.methodType(
                "void onPacket(String channel, byte[] payload)");
        // onPacket.descriptorString() -> (Ljava/lang/String;[B)V
        // @end
        // @formatter:on
        return onPacket.descriptorString();
    }

    /**
     * Compiles a field signature embedded in a host source unit.
     *
     * @return the compiled field descriptor
     */
    @NotNull
    public static String signatureCompilerEmbedded() {
        // @formatter:off
        // @start region="signatureCompilerEmbedded"
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("Example.java", "@Sig(\"List<String> value\")"));
        final SignatureInput input = SignatureInput.of(map, unit, 6, 24);
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();
        final SignatureResult<CompiledType> result = compiler.field(input, SignatureContext.none());
        // result.valueOrThrow().descriptor() -> Ljava/util/List;
        // @end
        // @formatter:on
        return result.valueOrThrow().descriptor();
    }

    /**
     * Describes the synthetic outer parameter of an inner-class constructor.
     *
     * @return the compiled constructor descriptor
     */
    @NotNull
    public static String signatureContextInner() {
        // @formatter:off
        // @start region="signatureContextInner"
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lcom/example/E$Inner;"))
                .classTypeParameters("<V>", "<K>")
                .constructorShape(ConstructorShape.INNER)
                .outerClass(ClassDesc.ofDescriptor("Lcom/example/E;"))
                .build();
        final String descriptor = SignatureCompiler.defaults()
                .constructor(SignatureInput.of("Inner(int value)"), context)
                .valueOrThrow().descriptor();
        // descriptor -> (Lcom/example/E;I)V
        // @end
        // @formatter:on
        return descriptor;
    }

    /**
     * Reads a stable diagnostic code from a failed signature result.
     *
     * @return the first diagnostic code
     */
    @NotNull
    public static String signatureResultFailure() {
        // @formatter:off
        // @start region="signatureResultFailure"
        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().method("void send(Strng value)");
        if (result.hasErrors()) {
            final String code = result.diagnostics().codeIds().getFirst();
            // code -> AN1075
        }
        // @end
        // @formatter:on
        return result.diagnostics().codeIds().getFirst();
    }

    /**
     * Compiles a generic class header in its current package.
     *
     * @return the Signature attribute payload
     */
    @NotNull
    public static String signatureCompilerClassHeader() {
        // @formatter:off
        // @start region="signatureCompilerClassHeader"
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().currentPackage("com.example").build())
                .build();
        final CompiledClass box = compiler.classHeader(
                SignatureInput.of("class Box<T extends Comparable<T>> implements Comparable<Box<T>>"),
                SignatureContext.none()).valueOrThrow();
        // box.signatureAttribute()
        // -> <T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;Ljava/lang/Comparable<Lcom/example/Box<TT;>;>;
        // @end
        // @formatter:on
        return Objects.requireNonNull(box.signatureAttribute(), "generic class signature");
    }

    /**
     * Emits a class from compiled class-header views.
     *
     * @return the first parsed superinterface internal name
     */
    @NotNull
    public static String compiledClassClassFile() {
        // @formatter:off
        // @start region="compiledClassClassFile"
        final CompiledClass box = SignatureCompiler.defaults()
                .classHeader("class Box<T extends Comparable<T>> implements Comparable<Box<T>>")
                .valueOrThrow();
        final byte[] bytes = ClassFile.of().build(ClassDesc.of("Box"), builder -> builder
                .withSuperclass(box.superclass())
                .withInterfaceSymbols(box.interfaces())
                .with(SignatureAttribute.of(box.classSignature())));
        // ClassFile.of().parse(bytes).interfaces().getFirst().asInternalName() -> java/lang/Comparable
        // @end
        // @formatter:on
        return ClassFile.of().parse(bytes).interfaces().getFirst().asInternalName();
    }

    /**
     * Builds ordered explicit and on-demand imports.
     *
     * @return the first single-type import
     */
    @NotNull
    public static String importsBuilder() {
        // @formatter:off
        // @start region="importsBuilder"
        final Imports imports = Imports.builder()
                .single("java.time.Instant")
                .onDemand("java.util")
                .currentPackage("com.example.model")
                .build();
        // imports.singleTypeImports() -> [java.time.Instant]
        // @end
        // @formatter:on
        return imports.singleTypeImports().getFirst();
    }
}
