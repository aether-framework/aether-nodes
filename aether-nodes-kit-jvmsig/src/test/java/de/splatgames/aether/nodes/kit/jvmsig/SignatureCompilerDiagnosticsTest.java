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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrintOptions;
import de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrinter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins every compiler diagnostic code to its severity, primary span, and plain message.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureCompilerDiagnosticsTest {

    @Test
    @DisplayName("AN1075 reports an unresolved type name")
    void reportsUnresolvedType() {
        assertOnly(SignatureCompiler.defaults().type("Strng"), "AN1075", Severity.ERROR, 0, 5,
                "cannot resolve type `Strng`");
    }

    @Test
    @DisplayName("AN1076 reports the assumed binary class name")
    void reportsAssumedClass() {
        assertOnly(SignatureCompiler.builder().oracle(ClassOracle.none()).build().type("com.acme.Thing"),
                "AN1076", Severity.WARNING, 0, 14,
                "`com.acme.Thing` is not known to the class oracle; assuming the class `com.acme.Thing`");
    }

    @Test
    @DisplayName("AN1076 preserves binary member separators in the assumed class name")
    void reportsAssumedBinaryMemberName() {
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(ClassOracle.none()).build();

        assertOnly(compiler.type("com.acme.Map.Entry"), "AN1076", Severity.WARNING, 0, 18,
                "`com.acme.Map.Entry` is not known to the class oracle; assuming the class `com.acme.Map$Entry`");
        assertOnly(compiler.type("com.acme.Map$Entry"), "AN1076", Severity.WARNING, 0, 18,
                "`com.acme.Map$Entry` is not known to the class oracle; assuming the class `com.acme.Map$Entry`");
    }

    @Test
    @DisplayName("AN1075 suggests the nearest java.lang type spelling")
    void suggestsSimilarTypeSpelling() {
        final Diagnostic diagnostic = SignatureCompiler.defaults().type("Strng").diagnostics().get(0);

        assertThat(diagnostic.suggestions()).singleElement().satisfies(suggestion -> assertThat(suggestion.edits())
                .singleElement().satisfies(edit -> {
                    assertThat(edit.span().start()).isEqualTo(0);
                    assertThat(edit.span().end()).isEqualTo(5);
                    assertThat(edit.replacement()).isEqualTo("String");
                }));
    }

    @Test
    @DisplayName("AN1075 offers spelling suggestions only for simple names")
    void doesNotSuggestQualifiedNames() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(ClassOracle.none())
                .unknownClasses(UnknownClassPolicy.ERROR)
                .build();
        final Diagnostic diagnostic = compiler.type("x.Object").diagnostics().get(0);

        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("AN1075"),
                () -> assertThat(diagnostic.suggestions()).isEmpty());
    }

    @Test
    @DisplayName("AN1077 reports on-demand import candidates in declaration order")
    void reportsAmbiguousType() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("a/List", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0),
                present("b/List", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().onDemand("a").onDemand("b").implicitJavaLang(false).build())
                .build();

        assertOnly(compiler.type("List"), "AN1077", Severity.ERROR, 0, 4,
                "`List` is ambiguous: it matches a.List and b.List");
    }

    @Test
    @DisplayName("AN1078 reports known generic arity")
    void reportsTypeArgumentCount() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();

        assertOnly(compiler.type("Map<String>"), "AN1078", Severity.ERROR, 0, 11,
                "`Map` takes 2 type arguments, but 1 was given");
    }

    @Test
    @DisplayName("AN1079 reports arguments on a type variable")
    void reportsTypeVariableWithArguments() {
        final SignatureContext context = SignatureContext.builder().classTypeParameters("<T>").build();
        assertOnly(SignatureCompiler.defaults().type(SignatureInput.of("T<String>"), context),
                "AN1079", Severity.ERROR, 0, 9,
                "type variable `T` cannot have type arguments");
    }

    @Test
    @DisplayName("AN1080 reports qualification of a type variable")
    void reportsQualifiedTypeVariable() {
        final SignatureContext context = SignatureContext.builder().classTypeParameters("<T>").build();
        assertOnly(SignatureCompiler.defaults().type(SignatureInput.of("T.Inner"), context),
                "AN1080", Severity.ERROR, 0, 7,
                "type variable `T` cannot be qualified");
    }

    @Test
    @DisplayName("AN1081 reports a missing member of a known class")
    void reportsMissingMemberType() {
        assertOnly(SignatureCompiler.defaults().type("java.util.Map.Nope"),
                "AN1081", Severity.ERROR, 14, 18,
                "`Nope` is not a member type of `java.util.Map`");
    }

    @Test
    @DisplayName("AN1082 reports a static member selected from a parameterized type")
    void reportsStaticMemberOfParameterizedType() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();

        assertOnly(compiler.type("Map<String, String>.Entry"),
                "AN1082", Severity.ERROR, 20, 25,
                "static member type `Entry` cannot be selected from the parameterized type `java.util.Map`");
    }

    @Test
    @DisplayName("AN1083 reports the duplicate formal declaration")
    void reportsDuplicateTypeParameter() {
        assertOnly(SignatureCompiler.defaults().method("<T, T> void f()"),
                "AN1083", Severity.ERROR, 4, 5,
                "duplicate type parameter `T`");
    }

    @Test
    @DisplayName("AN1084 reports one cycle at its declaration-order first member")
    void reportsCyclicTypeParameterBounds() {
        assertOnly(SignatureCompiler.defaults().method("<T extends U, U extends T> void f()"),
                "AN1084", Severity.ERROR, 1, 2,
                "type parameter `T` has cyclic bounds");
    }

    @Test
    @DisplayName("AN1085 reports a class after the first bound")
    void reportsClassBoundNotFirst() {
        assertOnly(SignatureCompiler.defaults().method("<T extends Runnable & Number> void f()"),
                "AN1085", Severity.ERROR, 22, 28,
                "`Number` is a class and must be the first bound");
    }

    @Test
    @DisplayName("AN1086 reports an unconfirmed first-bound kind")
    void reportsUnknownBoundKind() {
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(ClassOracle.none()).build();
        final SignatureResult<CompiledMethod> result = compiler.method("<T extends com.acme.Thing> void f()");

        assertThat(result.diagnostics().codeIds()).containsExactly("AN1076", "AN1086");
        assertDiagnostic(result.diagnostics().get(1), "AN1086", Severity.WARNING, 11, 25,
                "cannot tell whether `com.acme.Thing` is an interface; the generic signature assumes a class");
    }

    @Test
    @DisplayName("AN1087 reports a bound following a type variable")
    void reportsTypeVariableBoundWithOthers() {
        assertOnly(SignatureCompiler.defaults().method("<T extends U & Runnable, U> void f()"),
                "AN1087", Severity.ERROR, 15, 23,
                "a type variable bound cannot be followed by further bounds");
    }

    @Test
    @DisplayName("AN1088 reports a primitive formal bound")
    void reportsInvalidBound() {
        assertOnly(SignatureCompiler.defaults().method("<T extends int> void f()"),
                "AN1088", Severity.ERROR, 11, 14,
                "`int` cannot be a type parameter bound");
    }

    @Test
    @DisplayName("AN1089 reports arguments on a package segment")
    void reportsPackageWithTypeArguments() {
        assertOnly(SignatureCompiler.defaults().type("java<String>.util.List"),
                "AN1089", Severity.ERROR, 0, 12,
                "`java` is a package and cannot have type arguments");
    }

    @Test
    @DisplayName("AN1090 reports an unknown constructor shape")
    void reportsUnknownConstructorShape() {
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(ClassOracle.none()).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("La/C;"))
                .build();

        assertOnly(compiler.constructor(SignatureInput.of("C()"), context),
                "AN1090", Severity.WARNING, 0, 3,
                "cannot tell whether `a.C` is an inner class; the descriptor has no outer instance parameter");
    }

    @Test
    @DisplayName("AN1091 reports local and anonymous constructors")
    void reportsLocalClassConstructor() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("a/C", ClassKind.CLASS, NestKind.LOCAL_OR_ANONYMOUS, null, 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("La/C;"))
                .build();

        assertOnly(compiler.constructor(SignatureInput.of("C()"), context),
                "AN1091", Severity.ERROR, 0, 3,
                "the constructor descriptor of the local or anonymous class `a.C` cannot be derived");
    }

    @Test
    @DisplayName("AN1092 reports a mismatched constructor source name")
    void reportsConstructorNameMismatch() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("a/C", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("La/C;"))
                .build();

        assertOnly(compiler.constructor(SignatureInput.of("D()"), context),
                "AN1092", Severity.WARNING, 0, 1,
                "constructor name `D` does not match the declaring class `C`");
    }

    @Test
    @DisplayName("AN1093 reports a parameterized exception type")
    void reportsTypeCannotBeThrown() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();

        assertOnly(compiler.method("void f() throws List<String>"),
                "AN1093", Severity.ERROR, 16, 28,
                "`List<String>` cannot be thrown");
    }

    @Test
    @DisplayName("AN1096 reports malformed raw signature text with the reader reason")
    void reportsMalformedJvmSignature() {
        final SignatureResult<String> result = SignaturePrinter.methodSignature(
                "(V)V", null, SignaturePrintOptions.defaults());
        final Diagnostic diagnostic = result.diagnostics().get(0);

        assertOnly(result, "AN1096", Severity.ERROR, 1, 2,
                "malformed signature `(V)V`");
        assertThat(diagnostic.labels()).singleElement().satisfies(label ->
                assertThat(label.message().toPlainString())
                        .isEqualTo("`V` is only allowed as the return type"));
    }

    @Test
    @DisplayName("AN1097 reports an invalid direct supertype with corrective help")
    void reportsInvalidSupertype() {
        final SignatureResult<CompiledClass> result = SignatureCompiler.defaults()
                .classHeader("class X<T> extends T");
        final Diagnostic diagnostic = result.diagnostics().get(0);

        assertOnly(result, "AN1097", Severity.ERROR, 19, 20,
                "`T` cannot be used as a supertype");
        assertThat(diagnostic.notes()).singleElement().satisfies(note ->
                assertThat(note.message().toPlainString())
                        .isEqualTo("a type variable cannot be used as a supertype"));
    }

    @Test
    @DisplayName("AN1098 reports class and interface kind mismatch")
    void reportsSupertypeKindMismatch() {
        assertOnly(SignatureCompiler.defaults().classHeader("class X extends Runnable"),
                "AN1098", Severity.ERROR, 16, 24,
                "`Runnable` is an interface, but a class is required here");
    }

    @Test
    @DisplayName("AN1099 reports both duplicate superinterface locations")
    void reportsDuplicateSuperinterface() {
        final SignatureResult<CompiledClass> result = SignatureCompiler.defaults()
                .classHeader("class X implements Runnable, Runnable");
        final Diagnostic diagnostic = result.diagnostics().get(0);

        assertOnly(result, "AN1099", Severity.ERROR, 29, 37,
                "duplicate superinterface `Runnable`");
        assertThat(diagnostic.labels()).hasSize(2);
        assertAll(
                () -> assertThat(diagnostic.labels().get(0).span().start()).isEqualTo(29),
                () -> assertThat(diagnostic.labels().get(0).span().end()).isEqualTo(37),
                () -> assertThat(diagnostic.labels().get(1).span().start()).isEqualTo(19),
                () -> assertThat(diagnostic.labels().get(1).span().end()).isEqualTo(27),
                () -> assertThat(diagnostic.labels().get(1).message().toPlainString())
                        .isEqualTo("first listed here"));
    }

    /**
     * Asserts the complete single-diagnostic contract of a result.
     *
     * @param result compiler result
     * @param code expected wire code
     * @param severity expected severity
     * @param start expected inclusive offset
     * @param end expected exclusive offset
     * @param message expected plain message
     */
    private static void assertOnly(@NotNull final SignatureResult<?> result,
            @NotNull final String code,
            @NotNull final Severity severity,
            final int start,
            final int end,
            @NotNull final String message) {
        assertThat(result.diagnostics().codeIds()).containsExactly(code);
        assertDiagnostic(result.diagnostics().get(0), code, severity, start, end, message);
    }

    /**
     * Asserts one diagnostic's metadata and primary location.
     *
     * @param diagnostic actual diagnostic
     * @param code expected wire code
     * @param severity expected severity
     * @param start expected inclusive offset
     * @param end expected exclusive offset
     * @param message expected plain message
     */
    private static void assertDiagnostic(@NotNull final Diagnostic diagnostic,
            @NotNull final String code,
            @NotNull final Severity severity,
            final int start,
            final int end,
            @NotNull final String message) {
        assertAll(
                () -> assertThat(diagnostic.code()).isNotNull().extracting(value -> value.id()).isEqualTo(code),
                () -> assertThat(diagnostic.severity()).isSameAs(severity),
                () -> assertThat(diagnostic.anchorSpan()).isNotNull().satisfies(span -> {
                    assertThat(span.start()).isEqualTo(start);
                    assertThat(span.end()).isEqualTo(end);
                }),
                () -> assertThat(diagnostic.message().toPlainString()).isEqualTo(message));
    }

    /**
     * Creates present class metadata for resolver fixtures.
     *
     * @param name internal name
     * @param kind class or interface kind
     * @param nest nesting relation
     * @param outer optional outer internal name
     * @param typeParameters generic arity
     * @return class metadata
     */
    @NotNull
    private static ClassInfo present(@NotNull final String name,
            @NotNull final ClassKind kind,
            @NotNull final NestKind nest,
            @Nullable final String outer,
            final int typeParameters) {
        return ClassInfo.present(name, kind)
                .nestKind(nest)
                .outerInternalName(outer)
                .typeParameterCount(typeParameters)
                .build();
    }
}
