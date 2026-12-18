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
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.tools.ToolProvider;
import java.lang.classfile.AttributedElement;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.FieldModel;
import java.lang.classfile.MethodSignature;
import java.lang.classfile.Signature;
import java.lang.classfile.attribute.ExceptionsAttribute;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.reflect.AccessFlag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially checks source-text compilation against javac output and independently built models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("jdk-compiler")
class TextDifferentialTest {

    /**
     * Number of deterministic declarations checked on every regression run.
     */
    private static final int DECLARATION_COUNT = 2_000;

    @Test
    @DisplayName("text compilation matches javac for 2,000 generated declarations (needs the JDK compiler)")
    void textCompilationMatchesJavac() {
        Assumptions.assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "the differential harness needs a full JDK with javac");
        final long seed = CaseGenerator.seed();
        final InMemoryJavac.GeneratedCorpus corpus = InMemoryJavac.generatedCorpus();
        final SignatureCompiler compiler = generatedCompiler(corpus);

        for (int index = 0; index < corpus.cases().size(); index++) {
            final CaseGenerator.Case generated = corpus.cases().get(index);
            if (generated.textForm() == null) {
                continue;
            }
            try {
                compare(generated, corpus.classes(), compiler);
            } catch (final AssertionError failure) {
                throw new AssertionError("seed=" + seed + ", case=" + index + "\nsignature: "
                        + generated.textForm().signature() + "\nexpected model: " + generated.model(), failure);
            }
        }
    }

    @Test
    @DisplayName("one compiler shares identical 2,000-case differential results across sixteen workers")
    void supportsConcurrentDifferentialCorpusCompilation() throws Exception {
        Assumptions.assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "the differential harness needs a full JDK with javac");
        final InMemoryJavac.GeneratedCorpus corpus = InMemoryJavac.generatedCorpus();
        final SignatureCompiler compiler = generatedCompiler(corpus);
        final List<CaseGenerator.TextForm> forms = corpus.cases().stream()
                .map(CaseGenerator.Case::textForm)
                .filter(java.util.Objects::nonNull)
                .toList();
        final List<SignatureResult<?>> expected = new ArrayList<>(forms.size());
        for (final CaseGenerator.TextForm form : forms) {
            expected.add(compileText(compiler, form));
        }

        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            final List<Future<SignatureResult<?>>> futures = new ArrayList<>();
            for (int task = 0; task < DECLARATION_COUNT; task++) {
                final CaseGenerator.TextForm form = forms.get(task % forms.size());
                futures.add(executor.submit(() -> compileText(compiler, form)));
            }
            for (int task = 0; task < futures.size(); task++) {
                final SignatureResult<?> actual = futures.get(task).get();
                final SignatureResult<?> serial = expected.get(task % expected.size());
                assertAll(
                        () -> assertThat(actual.value()).isEqualTo(serial.value()),
                        () -> assertThat(actual.diagnostics()).isEqualTo(serial.diagnostics()));
            }
        }
    }

    @Test
    @DisplayName("fixed erasure and enclosing-scope corpus matches javac (needs the JDK compiler)")
    void fixedCorpusMatchesJavac() {
        Assumptions.assumeTrue(
                ToolProvider.getSystemJavaCompiler() != null,
                "the differential harness needs a full JDK with javac");
        final InMemoryJavac.FixedCompilation compilation = InMemoryJavac.fixedCompilation();
        final ClassOracle oracle = ClassOracle.fromClassBytes(
                internalName -> compilation.bytes().get(internalName.replace('/', '.')))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().currentPackage("fixed")
                        .onDemand("java.util").onDemand("java.io").build())
                .oracle(oracle)
                .unknownClasses(UnknownClassPolicy.ERROR)
                .build();

        for (final FixedCorpus.Case fixed : FixedCorpus.cases()) {
            try {
                compareFixed(fixed, compilation.classes(), compiler);
            } catch (final AssertionError failure) {
                throw new AssertionError("fixed signature: " + fixed.signature(), failure);
            }
        }
    }

    /**
     * Creates an independent compiler over the shared generated-class bytes.
     *
     * @param corpus generated declarations and javac outputs
     * @return fresh compiler for one test
     */
    @NotNull
    private static SignatureCompiler generatedCompiler(@NotNull final InMemoryJavac.GeneratedCorpus corpus) {
        final ClassOracle oracle = ClassOracle.fromClassBytes(
                internalName -> corpus.bytes().get(internalName.replace('/', '.')))
                .orElse(ClassOracle.platform());
        return SignatureCompiler.builder()
                .imports(Imports.builder().currentPackage("gen").build())
                .oracle(oracle)
                .unknownClasses(UnknownClassPolicy.ERROR)
                .build();
    }

    /**
     * Compiles one generated text form with its declaring-class context.
     *
     * @param compiler configured text compiler
     * @param form source text and contextual type-parameter levels
     * @return compiled method, field, or class-header result
     */
    @NotNull
    private static SignatureResult<?> compileText(@NotNull final SignatureCompiler compiler,
            @NotNull final CaseGenerator.TextForm form) {
        final SignatureContext.Builder contextBuilder = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("L" + form.declaringInternalName() + ";"));
        if (!form.levels().isEmpty()) {
            contextBuilder.classTypeParameters(form.levels().toArray(String[]::new));
        }
        final SignatureContext context = contextBuilder.build();
        return switch (form.entry()) {
            case METHOD -> compiler.method(SignatureInput.of(form.signature()), context);
            case CONSTRUCTOR -> compiler.constructor(SignatureInput.of(form.signature()), context);
            case FIELD -> compiler.field(SignatureInput.of(form.signature()), context);
            case CLASS_HEADER -> compiler.classHeader(SignatureInput.of(form.signature()), context);
        };
    }

    /**
     * Compiles one fixed source fragment and compares it with javac output.
     *
     * @param fixed fixed declaration
     * @param classes javac output classes
     * @param compiler configured text compiler
     */
    private static void compareFixed(@NotNull final FixedCorpus.Case fixed,
            @NotNull final Map<String, ClassModel> classes,
            @NotNull final SignatureCompiler compiler) {
        final String internalName = fixed.binaryName().replace('.', '/');
        final SignatureContext.Builder contextBuilder = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("L" + internalName + ";"));
        if (!fixed.levels().isEmpty()) {
            contextBuilder.classTypeParameters(fixed.levels().toArray(String[]::new));
        }
        final SignatureContext context = contextBuilder.build();
        final ClassModel owner = classes.get(fixed.binaryName());
        assertThat(owner).isNotNull();
        switch (fixed.entry()) {
            case METHOD -> compareFixedMethod(
                    compiler.method(SignatureInput.of(fixed.signature()), context), owner, fixed.memberName());
            case CONSTRUCTOR -> compareFixedMethod(
                    compiler.constructor(SignatureInput.of(fixed.signature()), context), owner, fixed.memberName());
            case FIELD -> compareFixedField(
                    compiler.field(SignatureInput.of(fixed.signature()), context), owner, fixed.memberName());
            case CLASS_HEADER -> compareFixedClass(
                    compiler.classHeader(SignatureInput.of(fixed.signature()), context), owner);
        }
    }

    /**
     * Compares one fixed compiled method with javac.
     *
     * @param result compiler result
     * @param owner javac owner class
     * @param memberName JVM method name
     */
    private static void compareFixedMethod(@NotNull final SignatureResult<CompiledMethod> result,
            @NotNull final ClassModel owner,
            @NotNull final String memberName) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledMethod compiled = result.valueOrThrow();
        final java.lang.classfile.MethodModel javac = requireMethod(owner, memberName);
        final List<String> javacExceptions = javac.findAttribute(Attributes.exceptions())
                .map(ExceptionsAttribute::exceptions)
                .orElse(List.of())
                .stream()
                .map(entry -> entry.asInternalName())
                .toList();
        final List<String> compiledExceptions = new ArrayList<>();
        for (final ClassDesc exception : compiled.exceptionTypes()) {
            final String descriptor = exception.descriptorString();
            compiledExceptions.add(descriptor.substring(1, descriptor.length() - 1));
        }
        assertAll(
                () -> assertThat(compiled.descriptor()).isEqualTo(javac.methodType().stringValue()),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(javac)),
                () -> assertThat(compiled.isVarargs()).isEqualTo(javac.flags().has(AccessFlag.VARARGS)),
                () -> assertThat(compiledExceptions).containsExactlyElementsOf(javacExceptions));
    }

    /**
     * Compares one fixed compiled field with javac.
     *
     * @param result compiler result
     * @param owner javac owner class
     * @param memberName field name
     */
    private static void compareFixedField(@NotNull final SignatureResult<CompiledType> result,
            @NotNull final ClassModel owner,
            @NotNull final String memberName) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledType compiled = result.valueOrThrow();
        final FieldModel javac = requireField(owner, memberName);
        assertAll(
                () -> assertThat(compiled.descriptor()).isEqualTo(javac.fieldType().stringValue()),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(javac)));
    }

    /**
     * Compares one fixed compiled class header with javac.
     *
     * @param result compiler result
     * @param owner javac class model
     */
    private static void compareFixedClass(@NotNull final SignatureResult<CompiledClass> result,
            @NotNull final ClassModel owner) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledClass compiled = result.valueOrThrow();
        assertAll(
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(owner)),
                () -> assertThat(internalName(compiled.superclass()))
                        .isEqualTo(owner.superclass().orElseThrow().asInternalName()),
                () -> assertThat(compiled.interfaces()).extracting(TextDifferentialTest::internalName)
                        .containsExactlyElementsOf(owner.interfaces().stream()
                                .map(entry -> entry.asInternalName()).toList()),
                () -> assertThat(compiled.classSignature().signatureString())
                        .isEqualTo(compiled.genericSignature()));
    }

    /**
     * Compiles one source fragment and compares every observable encoding.
     *
     * @param generated generated source and independently assembled model
     * @param classes javac output classes
     * @param compiler configured text compiler
     */
    private static void compare(@NotNull final CaseGenerator.Case generated,
            @NotNull final Map<String, ClassModel> classes,
            @NotNull final SignatureCompiler compiler) {
        final CaseGenerator.TextForm text = generated.textForm();
        assertThat(text).isNotNull();
        final SignatureContext.Builder contextBuilder = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("L" + text.declaringInternalName() + ";"));
        if (!text.levels().isEmpty()) {
            contextBuilder.classTypeParameters(text.levels().toArray(String[]::new));
        }
        final SignatureContext context = contextBuilder.build();
        final ClassModel owner = classes.get(generated.binaryName());
        assertThat(owner).as("generated class %s", generated.binaryName()).isNotNull();

        switch (text.entry()) {
            case METHOD -> compareMethod(
                    compiler.method(SignatureInput.of(text.signature()), context), generated, owner);
            case CONSTRUCTOR -> compareMethod(
                    compiler.constructor(SignatureInput.of(text.signature()), context), generated, owner);
            case FIELD -> compareField(
                    compiler.field(SignatureInput.of(text.signature()), context), generated, owner);
            case CLASS_HEADER -> compareClass(
                    compiler.classHeader(SignatureInput.of(text.signature()), context), generated, owner);
        }
    }

    /**
     * Compares a compiled method with the model oracle and javac attributes.
     *
     * @param result text compiler result
     * @param generated generated case
     * @param owner javac owner class
     */
    private static void compareMethod(@NotNull final SignatureResult<CompiledMethod> result,
            @NotNull final CaseGenerator.Case generated,
            @NotNull final ClassModel owner) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledMethod compiled = result.valueOrThrow();
        final java.lang.classfile.MethodModel javac = requireMethod(owner, generated.memberName());
        final List<String> javacExceptions = javac.findAttribute(Attributes.exceptions())
                .map(ExceptionsAttribute::exceptions)
                .orElse(List.of())
                .stream()
                .map(entry -> entry.asInternalName())
                .toList();
        final List<String> compiledExceptions = new ArrayList<>();
        for (final ClassDesc exception : compiled.exceptionTypes()) {
            final String descriptor = exception.descriptorString();
            compiledExceptions.add(descriptor.substring(1, descriptor.length() - 1));
        }

        assertAll(
                () -> assertThat(compiled.model()).isEqualTo(generated.model()),
                () -> assertThat(compiled.descriptor()).isEqualTo(javac.methodType().stringValue()),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(javac)),
                () -> assertThat(compiled.isVarargs()).isEqualTo(javac.flags().has(AccessFlag.VARARGS)),
                () -> assertThat(compiledExceptions).containsExactlyElementsOf(javacExceptions),
                () -> assertThat(compiled.methodTypeDesc().descriptorString()).isEqualTo(compiled.descriptor()),
                () -> assertThat(MethodSignature.parseFrom(compiled.genericSignature()).signatureString())
                        .isEqualTo(compiled.genericSignature()));
    }

    /**
     * Compares a compiled field with the model oracle and javac attributes.
     *
     * @param result text compiler result
     * @param generated generated case
     * @param owner javac owner class
     */
    private static void compareField(@NotNull final SignatureResult<CompiledType> result,
            @NotNull final CaseGenerator.Case generated,
            @NotNull final ClassModel owner) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledType compiled = result.valueOrThrow();
        final FieldModel javac = requireField(owner, generated.memberName());

        assertAll(
                () -> assertThat(compiled.type()).isEqualTo(generated.model()),
                () -> assertThat(compiled.descriptor()).isEqualTo(javac.fieldType().stringValue()),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(javac)),
                () -> assertThat(compiled.classDesc().descriptorString()).isEqualTo(compiled.descriptor()),
                () -> assertThat(Signature.parseFrom(compiled.genericSignature()).signatureString())
                        .isEqualTo(compiled.genericSignature()));
    }

    /**
     * Compares a compiled class header with the independent model and javac class structure.
     *
     * @param result text compiler result
     * @param generated generated case
     * @param owner javac class model
     */
    private static void compareClass(@NotNull final SignatureResult<CompiledClass> result,
            @NotNull final CaseGenerator.Case generated,
            @NotNull final ClassModel owner) {
        assertThat(result.diagnostics()).isEmpty();
        final CompiledClass compiled = result.valueOrThrow();
        final String javacSuperclass = owner.superclass().orElseThrow().asInternalName();
        final List<String> javacInterfaces = owner.interfaces().stream()
                .map(entry -> entry.asInternalName())
                .toList();

        assertAll(
                () -> assertThat(compiled.model()).isEqualTo(generated.model()),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(signature(owner)),
                () -> assertThat(internalName(compiled.superclass())).isEqualTo(javacSuperclass),
                () -> assertThat(compiled.interfaces()).extracting(TextDifferentialTest::internalName)
                        .containsExactlyElementsOf(javacInterfaces),
                () -> assertThat(compiled.classSignature().signatureString())
                        .isEqualTo(compiled.genericSignature()),
                () -> {
                    if (compiled.signatureAttribute() != null) {
                        assertThat(ClassSignature.parseFrom(compiled.signatureAttribute()).signatureString())
                                .isEqualTo(compiled.signatureAttribute());
                    }
                });
    }

    /**
     * Extracts the internal name from a class descriptor.
     *
     * @param descriptor class descriptor
     * @return slash-separated internal name
     */
    @NotNull
    private static String internalName(@NotNull final ClassDesc descriptor) {
        final String text = descriptor.descriptorString();
        return text.substring(1, text.length() - 1);
    }

    /**
     * Finds a javac method or constructor by JVM name.
     *
     * @param owner owner class
     * @param name JVM member name
     * @return matching method
     * @throws AssertionError if the method is absent
     */
    @NotNull
    private static java.lang.classfile.MethodModel requireMethod(@NotNull final ClassModel owner,
            @NotNull final String name) {
        for (final java.lang.classfile.MethodModel candidate : owner.methods()) {
            if (candidate.methodName().equalsString(name)) {
                return candidate;
            }
        }
        throw new AssertionError("missing method " + name);
    }

    /**
     * Finds a javac field by name.
     *
     * @param owner owner class
     * @param name field name
     * @return matching field
     * @throws AssertionError if the field is absent
     */
    @NotNull
    private static FieldModel requireField(@NotNull final ClassModel owner, @NotNull final String name) {
        for (final FieldModel candidate : owner.fields()) {
            if (candidate.fieldName().equalsString(name)) {
                return candidate;
            }
        }
        throw new AssertionError("missing field " + name);
    }

    /**
     * Extracts a nullable Signature attribute payload.
     *
     * @param element attributed classfile element
     * @return raw signature text, or {@code null}
     */
    @Nullable
    private static String signature(@NotNull final AttributedElement element) {
        return element.findAttribute(Attributes.signature())
                .map(SignatureAttribute::signature)
                .map(entry -> entry.stringValue())
                .orElse(null);
    }
}
