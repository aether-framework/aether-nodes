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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.MethodSignature;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes raw-signature reading and compile-print-compile model preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturePrinterFuzzTest {

    /**
     * Shared default printer options.
     */
    @NotNull
    private static final SignaturePrintOptions DEFAULTS = SignaturePrintOptions.defaults();

    /**
     * Deterministic compiler for compile-print-compile fuzzing.
     */
    @NotNull
    private static final SignatureCompiler COMPILER = SignatureCompiler.builder()
            .oracle(ClassOracle.of(List.of(
                    ClassInfo.present("java/lang/Object", ClassKind.CLASS).build(),
                    ClassInfo.present("java/lang/String", ClassKind.CLASS).build(),
                    ClassInfo.present("java/lang/Number", ClassKind.CLASS).build(),
                    ClassInfo.present("java/lang/Runnable", ClassKind.INTERFACE).build(),
                    ClassInfo.present("java/util/List", ClassKind.INTERFACE)
                            .typeParameterCount(1).build(),
                    ClassInfo.present("java/util/Map", ClassKind.INTERFACE)
                            .typeParameterCount(2).build(),
                    ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
                            .typeParameterCount(2).build())))
            .imports(Imports.builder().onDemand("java.util").build())
            .build();

    @FuzzTest
    void methodSignatureNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String signature = data.consumeRemainingAsString();
        final SignatureResult<String> first = SignaturePrinter.methodSignature(signature, null, DEFAULTS);
        final SignatureResult<String> second = SignaturePrinter.methodSignature(signature, null, DEFAULTS);

        assertThat(second.value()).isEqualTo(first.value());
        assertThat(second.diagnostics()).isEqualTo(first.diagnostics());
        assertThat(first.value() == null).isEqualTo(!first.diagnostics().isEmpty());
        if (first.value() == null) {
            assertThat(first.diagnostics().codeIds()).containsExactly("AN1096");
            assertThat(first.sourceMap()).isNotNull();
        } else {
            assertThat(first.sourceMap()).isNull();
        }
        for (final Diagnostic diagnostic : first.diagnostics()) {
            assertThat(diagnostic.anchorSpan()).isNotNull().satisfies(span -> {
                assertThat(span.start()).isBetween(0, signature.length());
                assertThat(span.end()).isBetween(span.start(), signature.length());
            });
        }
    }

    @FuzzTest
    void methodSignatureMatchesJdk(@NotNull final FuzzedDataProvider data) {
        final String signature = data.consumeString(1_500);
        final SignatureResult<String> kit = SignaturePrinter.methodSignature(signature, null, DEFAULTS);
        boolean jdkAccepted = true;
        try {
            MethodSignature.parseFrom(signature);
        } catch (final IllegalArgumentException _) {
            jdkAccepted = false;
        }

        if (!jdkAccepted) {
            assertThat(kit.value()).isNull();
        } else if (kit.value() == null) {
            final String reason = kit.diagnostics().get(0).labels().getFirst().message().toPlainString();
            assertThat(reason).isIn(
                    "`V` is only allowed as the return type",
                    "array type has more than 255 dimensions");
        }
    }

    @FuzzTest
    void compiledRoundTrip(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SignatureResult<CompiledMethod> first = COMPILER.method(text);
        if (first.value() == null) {
            return;
        }
        final CompiledMethod compiled = first.valueOrThrow();
        final SignaturePrintOptions options = DEFAULTS
                .withImports(COMPILER.imports())
                .withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR);
        final String printed = SignaturePrinter.method(compiled.model(), options);
        final SignatureResult<CompiledMethod> second = COMPILER.method(printed);

        assertThat(second.value()).isNotNull();
        assertThat(second.valueOrThrow().model()).isEqualTo(compiled.model());
        assertThat(second.valueOrThrow().descriptor()).isEqualTo(compiled.descriptor());
        assertThat(second.valueOrThrow().signatureAttribute()).isEqualTo(compiled.signatureAttribute());
    }
}
