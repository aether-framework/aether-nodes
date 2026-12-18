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

import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrintOptions;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrinter;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;

/**
 * Provides compiled snippets for Java-like descriptor, model, and raw-signature rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmsigPrinterSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private JvmsigPrinterSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders a method descriptor through the level-one facade.
     *
     * @return Java-like method text
     */
    @NotNull
    public static String javaSignaturesToJavaLike() {
        // @formatter:off
        // @start region="javaSignaturesToJavaLike"
        final String text = JavaSignatures.toJavaLike(MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[B)V"));
        // text -> void (String, byte[])
        // @end
        // @formatter:on
        return text;
    }

    /**
     * Prints a compiled generic method with matching imports.
     *
     * @return Java-like generic method declaration
     */
    @NotNull
    public static String signaturePrinterMethod() {
        // @formatter:off
        // @start region="signaturePrinterMethod"
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();
        final CompiledMethod sort = compiler.method(
                "<T extends Comparable<? super T>> void sort(List<T> list)")
                .valueOrThrow();
        final String text = SignaturePrinter.method(
                sort.model(), SignaturePrintOptions.defaults().withImports(compiler.imports()));
        // text -> <T extends Comparable<? super T>> void sort(List<T> list)
        // @end
        // @formatter:on
        return text;
    }

    /**
     * Preserves flat binary class names with dollar separators.
     *
     * @return binary-spelled nested class name
     */
    @NotNull
    public static String signaturePrintOptionsNested() {
        // @formatter:off
        // @start region="signaturePrintOptionsNested"
        final SignaturePrintOptions binary = SignaturePrintOptions.defaults()
                .withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR);
        final String text = SignaturePrinter.type(ClassDesc.of("java.util.Map$Entry"), binary);
        // text -> java.util.Map$Entry
        // @end
        // @formatter:on
        return text;
    }

    /**
     * Reads the stable diagnostic code for malformed raw signature text.
     *
     * @return first diagnostic code
     */
    @NotNull
    public static String signaturePrinterMalformed() {
        // @formatter:off
        // @start region="signaturePrinterMalformed"
        final SignatureResult<String> result = SignaturePrinter.methodSignature(
                "(TT;", null, SignaturePrintOptions.defaults());
        final String code = result.diagnostics().codeIds().getFirst();
        // code -> AN1096
        // @end
        // @formatter:on
        return code;
    }
}
