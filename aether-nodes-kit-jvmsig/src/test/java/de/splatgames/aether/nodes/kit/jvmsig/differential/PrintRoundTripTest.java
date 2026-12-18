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

package de.splatgames.aether.nodes.kit.jvmsig.differential;

import de.splatgames.aether.nodes.kit.jvmsig.CompiledClass;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledMethod;
import de.splatgames.aether.nodes.kit.jvmsig.CompiledType;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrintOptions;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrinter;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.tools.ToolProvider;
import java.lang.constant.ClassDesc;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Proves model, raw-signature, and descriptor compile-print-compile round trips against javac-backed class worlds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("jdk-compiler")
class PrintRoundTripTest {

    @Test
    @DisplayName("generated model, raw-signature, and descriptor forms round trip")
    void generatedCorpusRoundTrips() {
        Assumptions.assumeTrue(ToolProvider.getSystemJavaCompiler() != null,
                "the round-trip harness needs a full JDK with javac");
        final long seed = CaseGenerator.seed();
        final InMemoryJavac.GeneratedCorpus corpus = InMemoryJavac.generatedCorpus();
        final List<CaseGenerator.Case> cases = corpus.cases();
        final SignatureCompiler compiler = compiler(
                corpus.bytes(), Imports.builder().currentPackage("gen").build());
        final SignaturePrintOptions options = SignaturePrintOptions.defaults().withImports(compiler.imports());

        for (int index = 0; index < cases.size(); index++) {
            final CaseGenerator.Case generated = cases.get(index);
            final CaseGenerator.TextForm form = generated.textForm();
            try {
                roundTrip(compiler, form.entry(), form.signature(),
                        form.declaringInternalName(), form.levels(), options);
            } catch (final AssertionError failure) {
                throw new AssertionError("seed=" + seed + ", case=" + index
                        + "\noriginal: " + form.signature(), failure);
            }
        }
    }

    @Test
    @DisplayName("fixed nested and enclosing-scope forms round trip")
    void fixedCorpusRoundTrips() {
        Assumptions.assumeTrue(ToolProvider.getSystemJavaCompiler() != null,
                "the round-trip harness needs a full JDK with javac");
        final InMemoryJavac.FixedCompilation compilation = InMemoryJavac.fixedCompilation();
        final Imports imports = Imports.builder().currentPackage("fixed")
                .onDemand("java.util").onDemand("java.io").build();
        final SignatureCompiler compiler = compiler(compilation.bytes(), imports);
        final SignaturePrintOptions options = SignaturePrintOptions.defaults().withImports(imports);

        for (final FixedCorpus.Case fixed : FixedCorpus.cases()) {
            try {
                roundTrip(compiler, entry(fixed.entry()), fixed.signature(),
                        fixed.binaryName().replace('.', '/'), fixed.levels(), options);
            } catch (final AssertionError failure) {
                throw new AssertionError("fixed signature: " + fixed.signature(), failure);
            }
        }
    }

    /**
     * Compiles, prints, and recompiles one text form, then checks its other printable encodings.
     *
     * @param compiler configured compiler
     * @param entry compiler entry
     * @param original original source text
     * @param declaringInternalName declaring class internal name
     * @param levels declaring-to-enclosing formal levels
     * @param options matching printer options
     */
    private static void roundTrip(@NotNull final SignatureCompiler compiler,
            @NotNull final CaseGenerator.TextEntry entry,
            @NotNull final String original,
            @NotNull final String declaringInternalName,
            @NotNull final List<String> levels,
            @NotNull final SignaturePrintOptions options) {
        final SignatureContext context = context(declaringInternalName, levels);
        final SignatureResult<?> first = compile(compiler, entry, original, context);
        assertThat(first.diagnostics()).isEmpty();
        final Object firstValue = first.valueOrThrow();
        final String printed = print(firstValue, entry, options);
        final SignatureResult<?> second = compile(compiler, entry, printed, context);

        assertAll(
                () -> assertThat(second.diagnostics()).as("printed text: %s", printed).isEmpty(),
                () -> assertThat(model(second.valueOrThrow())).as("printed text: %s", printed)
                        .isEqualTo(model(firstValue)));

        if (entry == CaseGenerator.TextEntry.METHOD) {
            final CompiledMethod method = (CompiledMethod) firstValue;
            rawMethodRoundTrip(compiler, method, context, options);
            descriptorRoundTrip(compiler, method);
        } else if (entry == CaseGenerator.TextEntry.FIELD) {
            descriptorRoundTrip(compiler, (CompiledType) firstValue);
        } else if (entry == CaseGenerator.TextEntry.CLASS_HEADER) {
            final CompiledClass header = (CompiledClass) firstValue;
            assertThat(header.classSignature().signatureString()).isEqualTo(header.genericSignature());
        }
    }

    /**
     * Prints one value through its matching model facade.
     *
     * @param value compiled value
     * @param entry compiler entry
     * @param options rendering options
     * @return printable declaration text
     */
    @NotNull
    private static String print(@NotNull final Object value,
            @NotNull final CaseGenerator.TextEntry entry,
            @NotNull final SignaturePrintOptions options) {
        return switch (entry) {
            case METHOD, CONSTRUCTOR -> SignaturePrinter.method(((CompiledMethod) value).model(), options);
            case FIELD -> SignaturePrinter.type(((CompiledType) value).type(), options)
                    + " " + ((CompiledType) value).name();
            case CLASS_HEADER -> SignaturePrinter.classHeader(((CompiledClass) value).model(), options);
        };
    }

    /**
     * Compiles one source text with its matching entry.
     *
     * @param compiler configured compiler
     * @param entry compiler entry
     * @param text source text
     * @param context declaration context
     * @return compilation result
     */
    @NotNull
    private static SignatureResult<?> compile(@NotNull final SignatureCompiler compiler,
            @NotNull final CaseGenerator.TextEntry entry,
            @NotNull final String text,
            @NotNull final SignatureContext context) {
        final SignatureInput input = SignatureInput.of(text);
        return switch (entry) {
            case METHOD -> compiler.method(input, context);
            case CONSTRUCTOR -> compiler.constructor(input, context);
            case FIELD -> compiler.field(input, context);
            case CLASS_HEADER -> compiler.classHeader(input, context);
        };
    }

    /**
     * Extracts the model used for structural equality.
     *
     * @param value compiled value
     * @return method, type, or header model
     */
    @NotNull
    private static Object model(@NotNull final Object value) {
        return switch (value) {
            case final CompiledMethod method -> method.model();
            case final CompiledType type -> type.type();
            case final CompiledClass header -> header.model();
            default -> throw new IllegalStateException("unsupported compiled value: " + value.getClass());
        };
    }

    /**
     * Round-trips one generic method signature string through raw rendering and text compilation.
     *
     * @param compiler configured compiler
     * @param method compiled method
     * @param context declaration context
     * @param options rendering options
     */
    private static void rawMethodRoundTrip(@NotNull final SignatureCompiler compiler,
            @NotNull final CompiledMethod method,
            @NotNull final SignatureContext context,
            @NotNull final SignaturePrintOptions options) {
        final SignatureResult<String> printed = SignaturePrinter.methodSignature(
                method.genericSignature(), method.name(), options.withVarargs(method.isVarargs()));
        assertThat(printed.diagnostics()).isEmpty();
        final CompiledMethod second = compiler.method(
                SignatureInput.of(printed.valueOrThrow()), context).valueOrThrow();
        assertAll(
                () -> assertThat(second.descriptor()).isEqualTo(method.descriptor()),
                () -> assertThat(second.genericSignature()).isEqualTo(method.genericSignature()));
    }

    /**
     * Round-trips one method descriptor through the Java-like facade.
     *
     * @param compiler configured compiler
     * @param method compiled method
     */
    private static void descriptorRoundTrip(@NotNull final SignatureCompiler compiler,
            @NotNull final CompiledMethod method) {
        final String text = JavaSignatures.toJavaLike(MethodTypeDesc.ofDescriptor(method.descriptor()));
        assertThat(compiler.method(text).valueOrThrow().descriptor()).isEqualTo(method.descriptor());
    }

    /**
     * Round-trips one field descriptor through the Java-like facade.
     *
     * @param compiler configured compiler
     * @param type compiled type
     */
    private static void descriptorRoundTrip(@NotNull final SignatureCompiler compiler,
            @NotNull final CompiledType type) {
        final String text = JavaSignatures.toJavaLike(ClassDesc.ofDescriptor(type.descriptor()));
        assertThat(compiler.type(text).valueOrThrow().descriptor()).isEqualTo(type.descriptor());
    }

    /**
     * Builds one declaration context.
     *
     * @param internalName declaring class internal name
     * @param levels declaring-to-enclosing type-parameter text
     * @return immutable context
     */
    @NotNull
    private static SignatureContext context(@NotNull final String internalName,
            @NotNull final List<String> levels) {
        final SignatureContext.Builder builder = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("L" + internalName + ";"));
        if (!levels.isEmpty()) {
            builder.classTypeParameters(levels.toArray(String[]::new));
        }
        return builder.build();
    }

    /**
     * Builds a compiler over one javac byte map.
     *
     * @param bytes class bytes by binary name
     * @param imports compiler imports
     * @return configured compiler
     */
    @NotNull
    private static SignatureCompiler compiler(@NotNull final Map<String, byte[]> bytes,
            @NotNull final Imports imports) {
        final ClassOracle oracle = ClassOracle.fromClassBytes(
                internalName -> bytes.get(internalName.replace('/', '.'))).orElse(ClassOracle.platform());
        return SignatureCompiler.builder()
                .imports(imports)
                .oracle(oracle)
                .unknownClasses(UnknownClassPolicy.ERROR)
                .build();
    }

    /**
     * Maps a fixed-corpus entry to the generated-corpus entry vocabulary.
     *
     * @param entry fixed entry
     * @return matching text entry
     */
    @NotNull
    private static CaseGenerator.TextEntry entry(@NotNull final FixedCorpus.Entry entry) {
        return switch (entry) {
            case METHOD -> CaseGenerator.TextEntry.METHOD;
            case CONSTRUCTOR -> CaseGenerator.TextEntry.CONSTRUCTOR;
            case FIELD -> CaseGenerator.TextEntry.FIELD;
            case CLASS_HEADER -> CaseGenerator.TextEntry.CLASS_HEADER;
        };
    }
}
