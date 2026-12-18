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

import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureInput;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies descriptor and resolved-model rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturePrinterTest {

    /**
     * Shared default rendering options.
     */
    private static final SignaturePrintOptions DEFAULTS = SignaturePrintOptions.defaults();

    @Test
    @DisplayName("method descriptors render primitive and array parameters")
    void rendersMethodDescriptors() {
        assertAll(
                () -> assertThat(SignaturePrinter.method(
                        MethodTypeDesc.ofDescriptor("([[Ljava/lang/String;J)V"), null, DEFAULTS))
                        .isEqualTo("void (String[][], long)"),
                () -> assertThat(SignaturePrinter.method(
                        MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[B)V"), null, DEFAULTS))
                        .isEqualTo("void (String, byte[])"),
                () -> assertThat(SignaturePrinter.method(
                        MethodTypeDesc.ofDescriptor("()V"), null, DEFAULTS)).isEqualTo("void ()"));
    }

    @Test
    @DisplayName("dot separators retain binary-name dollar edge cases")
    void appliesDotSeparatorRules() {
        assertAll(
                () -> assertType("Ljava/util/Map$Entry;", "java.util.Map.Entry"),
                () -> assertType("LOuter$1Local;", "Outer$1Local"),
                () -> assertType("Lp/Outer$1Local$Inner;", "p.Outer$1Local.Inner"),
                () -> assertType("Lp/$Proxy;", "p.$Proxy"),
                () -> assertType("Lp/A$;", "p.A$"),
                () -> assertType("Lp/A$$B;", "p.A$$B"),
                () -> assertType("Lp/A$$;", "p.A$$"),
                () -> assertType("Lp/A$B$C;", "p.A.B.C"),
                () -> assertType("Lp/A$9;", "p.A$9"));
    }

    @Test
    @DisplayName("dollar separators preserve flat binary class names")
    void preservesDollarSeparators() {
        final SignaturePrintOptions binary = DEFAULTS.withNestedSeparator(
                SignaturePrintOptions.NestedSeparator.DOLLAR);

        assertAll(
                () -> assertThat(SignaturePrinter.type(
                        ClassDesc.ofDescriptor("Ljava/util/Map$Entry;"), binary))
                        .isEqualTo("java.util.Map$Entry"),
                () -> assertThat(SignaturePrinter.type(
                        ClassDesc.ofDescriptor("Ljava/lang/Thread$State;"), binary))
                        .isEqualTo("Thread$State"));
    }

    @Test
    @DisplayName("java.lang shortening excludes subpackages and can be disabled")
    void shortensOnlyExactJavaLangPackage() {
        assertAll(
                () -> assertType("Ljava/lang/Thread$State;", "Thread.State"),
                () -> assertThat(SignaturePrinter.type(
                        ClassDesc.ofDescriptor("Ljava/lang/Thread$State;"),
                        DEFAULTS.withShortenJavaLang(false)))
                        .isEqualTo("java.lang.Thread.State"),
                () -> assertType("Ljava/lang/invoke/MethodHandle;", "java.lang.invoke.MethodHandle"));
    }

    @Test
    @DisplayName("primitive, void, array, and unnamed-package descriptors render directly")
    void rendersAllDescriptorKinds() {
        assertAll(
                () -> assertThat(SignaturePrinter.type(ClassDesc.ofDescriptor("[I"), DEFAULTS))
                        .isEqualTo("int[]"),
                () -> assertThat(SignaturePrinter.type(ConstantDescs.CD_int, DEFAULTS)).isEqualTo("int"),
                () -> assertThat(SignaturePrinter.type(ConstantDescs.CD_void, DEFAULTS)).isEqualTo("void"),
                () -> assertType("LFoo;", "Foo"));
    }

    @Test
    @DisplayName("descriptor methods honor names and variable arity")
    void rendersDescriptorNamesAndVarargs() {
        final MethodTypeDesc plain = MethodTypeDesc.ofDescriptor("(Ljava/lang/String;[I)V");
        assertAll(
                () -> assertThat(SignaturePrinter.method(plain, "foo", DEFAULTS))
                        .isEqualTo("void foo(String, int[])"),
                () -> assertThat(SignaturePrinter.method(plain, "foo", DEFAULTS.withVarargs(true)))
                        .isEqualTo("void foo(String, int...)"),
                () -> assertThat(SignaturePrinter.method(
                        MethodTypeDesc.ofDescriptor("([[I)V"), null, DEFAULTS.withVarargs(true)))
                        .isEqualTo("void (int[]...)"),
                () -> assertThat(SignaturePrinter.method(
                        MethodTypeDesc.ofDescriptor("(I)V"), null, DEFAULTS.withVarargs(true)))
                        .isEqualTo("void (int)"),
                () -> assertThat(SignaturePrinter.method(plain, "", DEFAULTS))
                        .isEqualTo("void (String, int[])"));
    }

    @Test
    @DisplayName("imports choose their first safe shortening route")
    void appliesImports() {
        final Imports onDemand = Imports.builder().onDemand("java.util").build();
        final Imports entry = Imports.builder().single("java.util.Map.Entry").build();
        final Imports map = Imports.builder().single("java.util.Map").build();
        final Imports binaryEntry = Imports.builder().single("java.util.Map$Entry").build();
        final Imports members = Imports.builder().onDemandMembers("java.util.Map").build();
        final Imports current = Imports.builder().currentPackage("java.util").build();

        assertAll(
                () -> assertImported("Ljava/util/List;", onDemand, "List"),
                () -> assertImported("Ljava/util/Map$Entry;", onDemand, "Map.Entry"),
                () -> assertImported("Ljava/util/Map$Entry;", entry, "Entry"),
                () -> assertImported("Ljava/util/Map$Entry;", map, "Map.Entry"),
                () -> assertThat(SignaturePrinter.type(
                        ClassDesc.ofDescriptor("Ljava/util/Map$Entry;"),
                        DEFAULTS.withImports(map).withNestedSeparator(
                                SignaturePrintOptions.NestedSeparator.DOLLAR)))
                        .isEqualTo("java.util.Map$Entry"),
                () -> assertImported("Ljava/util/Map$Entry;", binaryEntry, "Map$Entry"),
                () -> assertImported("Ljava/util/Map$Entry;", members, "Entry"),
                () -> assertImported("Ljava/util/Map$Entry;", current, "Map.Entry"));
    }

    @Test
    @DisplayName("ambiguity guards retain qualification")
    void protectsAmbiguousHeads() {
        final Imports demand = Imports.builder().onDemand("com.x").build();
        final Imports single = Imports.builder().single("com.x.String").build();
        final Imports mixed = Imports.builder().single("a.List").onDemand("b").build();

        assertAll(
                () -> assertImported("Lcom/x/String;", demand, "com.x.String"),
                () -> assertImported("Lcom/x/Foo;", demand, "Foo"),
                () -> assertImported("Ljava/lang/String;", single, "java.lang.String"),
                () -> assertImported("Lcom/x/String;", single, "String"),
                () -> assertImported("Lb/List;", mixed, "b.List"));
    }

    @Test
    @DisplayName("resolved models preserve formal shadows and declaration grammar")
    void rendersResolvedModels() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().currentPackage("com.example").onDemand("java.util").build())
                .build();
        final MethodModel method = compiler.method(
                "<String> void f(String s, java.lang.String t)").valueOrThrow().model();
        final ClassHeaderModel header = compiler.classHeader(
                "class Box<T extends Comparable<T>> implements Comparable<Box<T>>")
                .valueOrThrow().model();

        assertAll(
                () -> assertThat(SignaturePrinter.method(method, DEFAULTS.withVarargs(true)))
                        .isEqualTo("<String> void f(String s, java.lang.String t)"),
                () -> assertThat(SignaturePrinter.classHeader(
                        header, DEFAULTS.withImports(compiler.imports())))
                        .isEqualTo("class Box<T extends Comparable<T>> implements Comparable<Box<T>>"),
                () -> assertThat(SignaturePrinter.classHeader(header, DEFAULTS))
                        .isEqualTo("class Box<T extends Comparable<T>> implements "
                                + "Comparable<com.example.Box<T>>"),
                () -> assertThat(SignaturePrinter.type(PrimitiveType.INT, DEFAULTS)).isEqualTo("int"));
    }

    @Test
    @DisplayName("class-header type parameters do not hide a current-package self reference")
    void retainsQualifiedSelfNameWhenATypeParameterShadowsIt() {
        final Imports imports = Imports.builder().currentPackage("p").build();
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("p/Base", ClassKind.CLASS)
                        .nestKind(NestKind.TOP_LEVEL).typeParameterCount(1).build()))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder().imports(imports).oracle(oracle).build();
        final ClassHeaderModel original = compiler.classHeader("class Z<Z> extends Base<p.Z>")
                .valueOrThrow().model();
        final String printed = SignaturePrinter.classHeader(
                original, DEFAULTS.withImports(imports));
        final ClassHeaderModel reparsed = compiler.classHeader(printed).valueOrThrow().model();

        assertAll(
                () -> assertThat(printed).isEqualTo("class Z<Z> extends Base<p.Z>"),
                () -> assertThat(reparsed).isEqualTo(original));
    }

    @Test
    @DisplayName("formal names protect imports and all bound shapes are retained")
    void rendersFormalShadowsAndBounds() {
        final SignatureCompiler imported = SignatureCompiler.builder()
                .imports(Imports.builder().single("java.util.Map.Entry").build())
                .build();
        final MethodModel entry = imported.method(
                "<Entry> void g(java.util.Map.Entry value)").valueOrThrow().model();
        final MethodModel explicitObject = SignatureCompiler.defaults().method(
                "<T extends Object & Comparable<T>> void a()").valueOrThrow().model();
        final MethodModel interfaceFirst = SignatureCompiler.defaults().method(
                "<T extends Comparable<T> & java.io.Serializable> void b()").valueOrThrow().model();
        final MethodModel variableBound = SignatureCompiler.defaults().method(
                "<T extends U, U extends Number> void c()").valueOrThrow().model();

        assertAll(
                () -> assertThat(SignaturePrinter.method(
                        entry, DEFAULTS.withImports(imported.imports())))
                        .isEqualTo("<Entry> void g(java.util.Map.Entry value)"),
                () -> assertThat(SignaturePrinter.method(explicitObject, DEFAULTS))
                        .isEqualTo("<T extends Object & Comparable<T>> void a()"),
                () -> assertThat(SignaturePrinter.method(interfaceFirst, DEFAULTS))
                        .isEqualTo("<T extends Comparable<T> & java.io.Serializable> void b()"),
                () -> assertThat(SignaturePrinter.method(variableBound, DEFAULTS))
                        .isEqualTo("<T extends U, U extends Number> void c()"));
    }

    @Test
    @DisplayName("constructor models omit synthetic inner and enum parameters")
    void rendersConstructorsWithoutSyntheticParameters() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                ClassInfo.present("e/E", ClassKind.CLASS)
                        .nestKind(NestKind.TOP_LEVEL).typeParameterCount(1).build(),
                ClassInfo.present("e/E$Inner", ClassKind.CLASS)
                        .nestKind(NestKind.INNER_MEMBER).outerInternalName("e/E")
                        .typeParameterCount(1).build(),
                ClassInfo.present("e/Color", ClassKind.CLASS)
                        .nestKind(NestKind.TOP_LEVEL).enumType(true).build()))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().onDemand("java.util").build())
                .build();
        final SignatureContext innerContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Le/E$Inner;"))
                .classTypeParameters("<V>", "<K>")
                .build();
        final SignatureContext enumContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Le/Color;"))
                .build();
        final MethodModel inner = compiler.constructor(SignatureInput.of(
                "Inner(K key, V value, List<V> values)"), innerContext).valueOrThrow().model();
        final MethodModel enumeration = compiler.constructor(
                SignatureInput.of("Color()"), enumContext).valueOrThrow().model();
        final SignaturePrintOptions options = DEFAULTS.withImports(compiler.imports());

        assertAll(
                () -> assertThat(SignaturePrinter.method(inner, options))
                        .isEqualTo("Inner(K key, V value, List<V> values)"),
                () -> assertThat(SignaturePrinter.method(enumeration, options)).isEqualTo("Color()"));
    }

    @Test
    @DisplayName("all public reference arguments reject null")
    void rejectsNullReferences() {
        final MethodTypeDesc descriptor = MethodTypeDesc.ofDescriptor("()V");
        final MethodModel method = SignatureCompiler.defaults().method("void f()").valueOrThrow().model();
        final ClassHeaderModel header = SignatureCompiler.defaults().classHeader("class X").valueOrThrow().model();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.type(
                        (ClassDesc) null, DEFAULTS)).withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.type(
                        ConstantDescs.CD_Object, null)).withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.method(
                        (MethodTypeDesc) null, null, DEFAULTS)).withMessage("descriptor"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.method(
                        descriptor, null, null)).withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.type(
                        (de.splatgames.aether.nodes.kit.jvmsig.model.JvmType) null, DEFAULTS))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.method(
                        (MethodModel) null, DEFAULTS)).withMessage("method"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.method(method, null))
                        .withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.classHeader(
                        null, DEFAULTS)).withMessage("header"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.classHeader(header, null))
                        .withMessage("options"));
    }

    /**
     * Asserts one descriptor with default options.
     *
     * @param descriptor descriptor text
     * @param expected expected rendering
     */
    private static void assertType(@NotNull final String descriptor,
            @NotNull final String expected) {
        assertThat(SignaturePrinter.type(ClassDesc.ofDescriptor(descriptor), DEFAULTS)).isEqualTo(expected);
    }

    /**
     * Asserts one descriptor rendered with imports.
     *
     * @param descriptor descriptor text
     * @param imports imports under test
     * @param expected expected rendering
     */
    private static void assertImported(@NotNull final String descriptor,
            @NotNull final Imports imports,
            @NotNull final String expected) {
        assertThat(SignaturePrinter.type(
                ClassDesc.ofDescriptor(descriptor), DEFAULTS.withImports(imports))).isEqualTo(expected);
    }
}
