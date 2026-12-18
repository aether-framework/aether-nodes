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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.MethodSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.ParamSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureParser;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies text compilation, resolution, limits, cancellation, and compiler settings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureCompilerTest {

    @Test
    @DisplayName("defaults compile primitive arrays and java.lang names without an oracle lookup")
    void compilesDefaultMethodWithoutOracleLookup() {
        final AtomicInteger lookups = new AtomicInteger();
        final ClassOracle oracle = internalName -> {
            lookups.incrementAndGet();
            return ClassInfo.unknown(internalName);
        };
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();

        final SignatureResult<CompiledMethod> result = compiler.method("void foo(String s, int[] a)");

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.valueOrThrow().descriptor()).isEqualTo("(Ljava/lang/String;[I)V"),
                () -> assertThat(result.valueOrThrow().signatureAttribute()).isNull(),
                () -> assertThat(result.valueOrThrow().parameterNames()).containsExactly("s", "a"),
                () -> assertThat(lookups).hasValue(0));
    }

    @Test
    @DisplayName("annotation argument literal words are skipped before compilation")
    void compilesMethodsWithLiteralWordsInAnnotationArguments() {
        final SignatureCompiler compiler = SignatureCompiler.builder().build();

        final SignatureResult<CompiledMethod> trueArgument = compiler.method(
                "@Deprecated(forRemoval = true) void f()");
        final SignatureResult<CompiledMethod> falseArgument = compiler.method("@A(value = false) void f()");
        final SignatureResult<CompiledMethod> nullArgument = compiler.method("@A(value = null) void f()");

        assertAll(
                () -> assertThat(trueArgument.diagnostics()).isEmpty(),
                () -> assertThat(falseArgument.diagnostics()).isEmpty(),
                () -> assertThat(nullArgument.diagnostics()).isEmpty(),
                () -> assertThat(trueArgument.valueOrThrow().descriptor()).isEqualTo("()V"),
                () -> assertThat(falseArgument.valueOrThrow().descriptor()).isEqualTo("()V"),
                () -> assertThat(nullArgument.valueOrThrow().descriptor()).isEqualTo("()V"));
    }

    @Test
    @DisplayName("generic methods reproduce javac descriptors signatures varargs and exceptions")
    void compilesGenericMethodLikeJavac() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").onDemand("java.io").build())
                .build();
        final SignatureContext context = SignatureContext.builder().classTypeParameters("<K>").build();

        final CompiledMethod method = compiler.method(SignatureInput.of(
                "<T extends Comparable<? super T>> void c2(List<T> list, Map.Entry<K, T> e, "
                        + "String... rest) throws java.io.IOException"), context).valueOrThrow();

        assertAll(
                () -> assertThat(method.descriptor())
                        .isEqualTo("(Ljava/util/List;Ljava/util/Map$Entry;[Ljava/lang/String;)V"),
                () -> assertThat(method.signatureAttribute()).isEqualTo(
                        "<T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;"
                                + "Ljava/util/Map$Entry<TK;TT;>;[Ljava/lang/String;)V"),
                () -> assertThat(method.isVarargs()).isTrue(),
                () -> assertThat(method.exceptionTypes()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/io/IOException;"));
    }

    @Test
    @DisplayName("simple inner member names receive implicit generic outer qualification")
    void qualifiesImplicitInnerMember() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/Outer", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("p/Outer$In", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/Outer", 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Outer;"))
                .classTypeParameters("<A>")
                .build();

        final CompiledMethod method = compiler.method(SignatureInput.of("In make()"), context).valueOrThrow();

        assertAll(
                () -> assertThat(method.descriptor()).isEqualTo("()Lp/Outer$In;"),
                () -> assertThat(method.signatureAttribute()).isEqualTo("()Lp/Outer<TA;>.In;"));
    }

    @Test
    @DisplayName("an enclosing class's own simple name resolves without a current-package import")
    void resolvesEnclosingClassOwnName() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("q/Outer", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lq/Outer;"))
                .classTypeParameters("<A>")
                .build();

        final CompiledMethod method = compiler.method(SignatureInput.of("Outer<A> self()"), context).valueOrThrow();

        assertAll(
                () -> assertThat(method.descriptor()).isEqualTo("()Lq/Outer;"),
                () -> assertThat(method.signatureAttribute()).isEqualTo("()Lq/Outer<TA;>;"));
    }

    @Test
    @DisplayName("inner class self names retain reachable generic enclosing qualification")
    void qualifiesInnerSelfNames() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/Outer", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("p/Outer$Deep", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/Outer", 0),
                present("t/O", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("t/O$Gen", ClassKind.CLASS, NestKind.INNER_MEMBER, "t/O", 1),
                present("t/O$St", ClassKind.CLASS, NestKind.STATIC_MEMBER, "t/O", 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext deepContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Outer$Deep;"))
                .classTypeParameters("", "<A>")
                .build();
        final SignatureContext genericContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lt/O$Gen;"))
                .classTypeParameters("<B>", "<A>")
                .build();
        final SignatureContext staticContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lt/O$St;"))
                .classTypeParameters("", "<A>")
                .build();

        final CompiledMethod deep = compiler.method(
                SignatureInput.of("Deep self()"), deepContext).valueOrThrow();
        final CompiledMethod generic = compiler.method(
                SignatureInput.of("Gen<B> self()"), genericContext).valueOrThrow();
        final CompiledMethod raw = compiler.method(
                SignatureInput.of("Gen raw()"), genericContext).valueOrThrow();
        final CompiledMethod nested = compiler.method(
                SignatureInput.of("St self()"), staticContext).valueOrThrow();

        assertAll(
                () -> assertThat(deep.signatureAttribute()).isEqualTo("()Lp/Outer<TA;>.Deep;"),
                () -> assertThat(generic.signatureAttribute()).isEqualTo("()Lt/O<TA;>.Gen<TB;>;"),
                () -> assertThat(raw.signatureAttribute()).isNull(),
                () -> assertThat(nested.signatureAttribute()).isNull());
    }

    @Test
    @DisplayName("member types shadow class type parameters while method parameters shadow members")
    void followsJavacShadowingOrder() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("q/C", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("q/C$T", ClassKind.CLASS, NestKind.STATIC_MEMBER, "q/C", 0),
                present("q/C$T2", ClassKind.CLASS, NestKind.STATIC_MEMBER, "q/C", 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lq/C;"))
                .classTypeParameters("<T>")
                .build();

        final CompiledMethod member = compiler.method(SignatureInput.of("T f()"), context).valueOrThrow();
        final CompiledMethod local = compiler.method(SignatureInput.of("<T2> T2 g()"), context).valueOrThrow();

        assertAll(
                () -> assertThat(member.descriptor()).isEqualTo("()Lq/C$T;"),
                () -> assertThat(member.signatureAttribute()).isNull(),
                () -> assertThat(local.descriptor()).isEqualTo("()Ljava/lang/Object;"),
                () -> assertThat(local.signatureAttribute()).isEqualTo("<T2:Ljava/lang/Object;>()TT2;"));
    }

    @Test
    @DisplayName("inner and enum constructors include synthetic descriptor parameters but omit them from signatures")
    void compilesConstructorSyntheticParameters() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("e/E", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("e/E$Inner", ClassKind.CLASS, NestKind.INNER_MEMBER, "e/E", 1),
                ClassInfo.present("e/Color", ClassKind.CLASS)
                        .nestKind(NestKind.TOP_LEVEL).enumType(true).build()))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .oracle(oracle)
                .build();
        final SignatureContext innerContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Le/E$Inner;"))
                .classTypeParameters("<V>", "<K>")
                .build();
        final SignatureContext enumContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Le/Color;"))
                .build();

        final CompiledMethod inner = compiler.constructor(SignatureInput.of(
                "Inner(K k, V v, List<V> l)"), innerContext).valueOrThrow();
        final CompiledMethod enumeration = compiler.constructor(SignatureInput.of("Color()"), enumContext)
                .valueOrThrow();

        assertAll(
                () -> assertThat(inner.descriptor())
                        .isEqualTo("(Le/E;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;)V"),
                () -> assertThat(inner.signatureAttribute()).isEqualTo("(TK;TV;Ljava/util/List<TV;>;)V"),
                () -> assertThat(enumeration.descriptor()).isEqualTo("(Ljava/lang/String;I)V"),
                () -> assertThat(enumeration.signatureAttribute()).isEqualTo("()V"));
    }

    @Test
    @DisplayName("unknown constructor metadata warns and local constructor metadata fails")
    void diagnosesConstructorMetadata() {
        final SignatureCompiler unknownCompiler = SignatureCompiler.builder().oracle(ClassOracle.none()).build();
        final SignatureContext unknownContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("La/C;"))
                .build();
        final ClassOracle localOracle = ClassOracle.of(List.of(
                present("a/C", ClassKind.CLASS, NestKind.LOCAL_OR_ANONYMOUS, null, 0)));
        final SignatureCompiler localCompiler = SignatureCompiler.builder().oracle(localOracle).build();

        final SignatureResult<CompiledMethod> unknown = unknownCompiler.constructor(
                SignatureInput.of("C()"), unknownContext);
        final SignatureResult<CompiledMethod> local = localCompiler.constructor(
                SignatureInput.of("C()"), unknownContext);

        assertAll(
                () -> assertThat(unknown.diagnostics().codeIds()).containsExactly("AN1090"),
                () -> assertThat(unknown.value()).isNotNull(),
                () -> assertThat(local.diagnostics().codeIds()).containsExactly("AN1091"),
                () -> assertThat(local.value()).isNull());
    }

    @Test
    @DisplayName("unknown qualified classes follow the configured assume or error policy")
    void appliesUnknownClassPolicy() {
        final SignatureCompiler assume = SignatureCompiler.builder().oracle(ClassOracle.none()).build();
        final SignatureCompiler error = SignatureCompiler.builder()
                .oracle(ClassOracle.none())
                .unknownClasses(UnknownClassPolicy.ERROR)
                .build();

        final SignatureResult<CompiledType> assumed = assume.type("java.util.Map.Entry");
        final SignatureResult<CompiledType> rejected = error.type("java.util.Map.Entry");

        assertAll(
                () -> assertThat(assumed.diagnostics().codeIds()).containsExactly("AN1076"),
                () -> assertThat(assumed.valueOrThrow().descriptor()).isEqualTo("Ljava/util/Map$Entry;"),
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1075"),
                () -> assertThat(rejected.value()).isNull());
    }

    @Test
    @DisplayName("known generic arity type-variable qualification and static selection violations are errors")
    void diagnosesInvalidQualifiedTypes() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();
        final SignatureContext context = SignatureContext.builder().classTypeParameters("<T>").build();

        assertAll(
                () -> assertThat(compiler.type(SignatureInput.of("Map<String>"), context).diagnostics().codeIds())
                        .containsExactly("AN1078"),
                () -> assertThat(compiler.type(SignatureInput.of("T<String>"), context).diagnostics().codeIds())
                        .containsExactly("AN1079"),
                () -> assertThat(compiler.type(SignatureInput.of("T.Inner"), context).diagnostics().codeIds())
                        .containsExactly("AN1080"),
                () -> assertThat(compiler.type(SignatureInput.of("Map<String, String>.Entry"), context)
                        .diagnostics().codeIds()).containsExactly("AN1082"));
    }

    @Test
    @DisplayName("formal parameter errors are reported deterministically")
    void diagnosesInvalidTypeParameters() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.lang").build())
                .build();

        assertAll(
                () -> assertThat(compiler.method("<T, T> void f()").diagnostics().codeIds())
                        .containsExactly("AN1083"),
                () -> assertThat(compiler.method("<T extends U, U extends T> void f()").diagnostics().codeIds())
                        .containsExactly("AN1084"),
                () -> assertThat(compiler.method("<T extends U & Runnable, U> void f()").diagnostics().codeIds())
                        .containsExactly("AN1087"),
                () -> assertThat(compiler.method("<T extends Runnable & Number> void f()").diagnostics().codeIds())
                        .containsExactly("AN1085"),
                () -> assertThat(compiler.method("<T extends int> void f()").diagnostics().codeIds())
                        .containsExactly("AN1088"));
    }

    @Test
    @DisplayName("ambiguous on-demand imports fail while a single import wins")
    void resolvesImportAmbiguity() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("a/List", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0),
                present("b/List", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0)));
        final SignatureCompiler ambiguous = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().onDemand("a").onDemand("b").implicitJavaLang(false).build())
                .build();
        final SignatureCompiler explicit = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().single("a.List").onDemand("b").implicitJavaLang(false).build())
                .build();

        assertAll(
                () -> assertThat(ambiguous.type("List").diagnostics().codeIds()).containsExactly("AN1077"),
                () -> assertThat(explicit.type("List").valueOrThrow().descriptor()).isEqualTo("La/List;"));
    }

    @Test
    @DisplayName("throws clauses reject primitive array and parameterized classes")
    void rejectsNonThrowableShapes() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .build();

        assertAll(
                () -> assertThat(compiler.method("void f() throws int").diagnostics().codeIds())
                        .containsExactly("AN1093"),
                () -> assertThat(compiler.method("void f() throws int[]").diagnostics().codeIds())
                        .containsExactly("AN1093"),
                () -> assertThat(compiler.method("void f() throws List<String>").diagnostics().codeIds())
                        .containsExactly("AN1093"),
                () -> assertThat(compiler.method("<X extends Exception> void f() throws X")
                        .valueOrThrow().exceptionTypes()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/lang/Exception;"));
    }

    @Test
    @DisplayName("input and nesting limits fail before resolution")
    void enforcesInputAndNestingLimits() {
        final AtomicInteger lookups = new AtomicInteger();
        final ClassOracle oracle = internalName -> {
            lookups.incrementAndGet();
            return ClassInfo.unknown(internalName);
        };
        final SignatureCompiler shortInput = SignatureCompiler.builder()
                .oracle(oracle).maxInputLength(1).build();
        final SignatureCompiler nested = SignatureCompiler.builder().maxTypeNesting(2).build();

        final SignatureResult<CompiledType> tooLong = shortInput.type("int");
        final SignatureResult<CompiledType> tooDeep = nested.type("List<List<List<String>>>");
        final SignatureResult<CompiledType> defaultTooDeep = SignatureCompiler.defaults()
                .type("List<".repeat(129) + "String" + ">".repeat(129));

        assertAll(
                () -> assertThat(tooLong.diagnostics().codeIds()).containsExactly("AN1072"),
                () -> assertThat(tooDeep.diagnostics().codeIds()).containsExactly("AN0202"),
                () -> assertThat(defaultTooDeep.diagnostics().codeIds()).containsExactly("AN0202"),
                () -> assertThat(lookups).hasValue(0));
    }

    @Test
    @DisplayName("feature rejection reports each occurrence for declarations and standalone types")
    void rejectsConfiguredFeatures() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .feature(SignatureFeature.ANNOTATIONS, FeaturePolicy.REJECT)
                .build();

        assertAll(
                () -> assertThat(compiler.method("void f(@A @B String s)").diagnostics().stream()
                        .map(diagnostic -> diagnostic.code().id())).containsExactly("AN1067", "AN1067"),
                () -> assertThat(compiler.type("@A String").diagnostics().codeIds())
                        .containsExactly("AN1067"));
    }

    @Test
    @DisplayName("parse errors suppress resolution diagnostics and oracle calls")
    void suppressesResolutionAfterParseErrors() {
        final AtomicInteger lookups = new AtomicInteger();
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(internalName -> {
            lookups.incrementAndGet();
            return ClassInfo.unknown(internalName);
        }).build();

        final SignatureResult<CompiledMethod> result = compiler.method("void f(Strin s");

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).doesNotContain("AN1075", "AN1076"),
                () -> assertThat(lookups).hasValue(0));
    }

    @Test
    @DisplayName("unit inputs retain host offsets and source maps")
    void retainsUnitInputOffsets() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("Host.java", "@Sig(\"void f(Strin s)\")"));
        final SignatureInput input = SignatureInput.of(map, unit, 6, 21);

        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults()
                .method(input, SignatureContext.none());

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1075"),
                () -> assertThat(result.diagnostics().get(0).anchorSpan().start()).isEqualTo(13),
                () -> assertThat(result.diagnostics().get(0).anchorSpan().end()).isEqualTo(18),
                () -> assertThat(result.sourceMap()).isSameAs(map));
    }

    @Test
    @DisplayName("warning promotion removes the compiled value")
    void promotesWarningsToErrors() {
        final SignatureCompiler warnings = SignatureCompiler.builder().oracle(ClassOracle.none()).build();
        final SignatureCompiler errors = SignatureCompiler.builder()
                .oracle(ClassOracle.none()).warningsAsErrors(true).build();

        final SignatureResult<CompiledType> warning = warnings.type("java.util.List<String>");
        final SignatureResult<CompiledType> error = errors.type("java.util.List<String>");

        assertAll(
                () -> assertThat(warning.hasWarnings()).isTrue(),
                () -> assertThat(warning.value()).isNotNull(),
                () -> assertThat(error.hasErrors()).isTrue(),
                () -> assertThat(error.value()).isNull());
    }

    @Test
    @DisplayName("one thousand nested type arguments compile at the configured maximum depth")
    void compilesAtConfiguredMaximumDepth() throws InterruptedException {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().onDemand("java.util").build())
                .maxTypeNesting(1024)
                .build();
        final List<String> shapes = List.of(
                "List<".repeat(1_000) + "String" + ">".repeat(1_000),
                "java.util.List<".repeat(1_000) + "String" + ">".repeat(1_000),
                "java.util.Map<String, ".repeat(1_000) + "String" + ">".repeat(1_000),
                "List<? extends ".repeat(1_000) + "String" + ">".repeat(1_000),
                "List<".repeat(999) + "String[]" + ">".repeat(999));
        final AtomicReference<List<SignatureResult<CompiledType>>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(512L * 1024L).unstarted(() -> {
            try {
                result.set(shapes.stream().map(compiler::type).toList());
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(result.get()).allSatisfy(compiled -> {
                    assertThat(compiled.diagnostics()).isEmpty();
                    assertThat(compiled.value()).isNotNull();
                }));
    }

    @Test
    @DisplayName("one compiler produces identical results across sixteen concurrent workers")
    void supportsConcurrentCompilation() throws Exception {
        final SignatureCompiler compiler = SignatureCompiler.defaults();
        final List<String> signatures = List.of(
                "void f(String value)",
                "<T> T id(T value)",
                "long sum(int left, long right)",
                "java.util.List<String> copy(java.util.List<? extends String> values)");
        final List<SignatureResult<CompiledMethod>> expected = new ArrayList<>();
        for (final String signature : signatures) {
            expected.add(compiler.method(signature));
        }
        final List<Future<SignatureResult<CompiledMethod>>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(16)) {
            for (int task = 0; task < 2_000; task++) {
                final int index = task % signatures.size();
                futures.add(executor.submit(() -> compiler.method(signatures.get(index))));
            }
            for (int task = 0; task < futures.size(); task++) {
                final int index = task % signatures.size();
                final SignatureResult<CompiledMethod> actual = futures.get(task).get();
                assertThat(actual.value()).isEqualTo(expected.get(index).value());
                assertThat(actual.diagnostics()).isEqualTo(expected.get(index).diagnostics());
            }
        }
    }

    @Test
    @DisplayName("cancelled tokens propagate from every cancellation overload")
    void propagatesCancellation() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final SignatureInput input = SignatureInput.of("int");
        final SignatureContext constructorContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/C;"))
                .constructorShape(ConstructorShape.PLAIN)
                .build();

        assertAll(
                () -> assertThatThrownBy(() -> SignatureCompiler.defaults().method(
                        input, SignatureContext.none(), source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThatThrownBy(() -> SignatureCompiler.defaults().constructor(
                        input, constructorContext, source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThatThrownBy(() -> SignatureCompiler.defaults().type(
                        input, SignatureContext.none(), source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThatThrownBy(() -> SignatureCompiler.defaults().field(
                        input, SignatureContext.none(), source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class));
    }

    @Test
    @DisplayName("cancellation requested by an oracle callback aborts resolution")
    void observesCancellationDuringResolution() {
        final CancellationSource source = CancellationSource.create();
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(internalName -> {
            source.cancel();
            return ClassInfo.unknown(internalName);
        }).build();

        assertThatThrownBy(() -> compiler.type(
                SignatureInput.of("com.acme.Type"), SignatureContext.none(), source.token()))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }

    @Test
    @DisplayName("unconfirmed single imports shadow java.lang under the configured unknown-class policy")
    void resolvesUnconfirmedSingleImportsThroughUnknownClassPolicy() {
        final Imports imports = Imports.builder().single("com.acme.String").build();
        final SignatureCompiler assume = SignatureCompiler.builder()
                .imports(imports).oracle(ClassOracle.none()).build();
        final SignatureCompiler reject = SignatureCompiler.builder()
                .imports(imports).oracle(ClassOracle.none()).unknownClasses(UnknownClassPolicy.ERROR).build();

        final SignatureResult<CompiledMethod> assumed = assume.method("String value()");
        final SignatureResult<CompiledMethod> rejected = reject.method("String value()");

        assertAll(
                () -> assertThat(assumed.valueOrThrow().descriptor()).isEqualTo("()Lcom/acme/String;"),
                () -> assertThat(assumed.diagnostics().codeIds()).containsExactly("AN1076"),
                () -> assertThat(rejected.value()).isNull(),
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1075"));
    }

    @Test
    @DisplayName("raw generic inner members do not retain parameterized enclosing instances")
    void erasesImplicitOuterForRawGenericMembers() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("r/O", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("r/O$In2", ClassKind.CLASS, NestKind.INNER_MEMBER, "r/O", 1),
                present("r/O$Mid", ClassKind.CLASS, NestKind.INNER_MEMBER, "r/O", 1)));
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();
        final SignatureContext outer = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lr/O;"))
                .classTypeParameters("<A>")
                .build();
        final SignatureContext mid = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lr/O$Mid;"))
                .classTypeParameters("<B>", "<A>")
                .build();

        assertAll(
                () -> assertThat(compiler.method(SignatureInput.of("In2 rawIn2()"), outer)
                        .valueOrThrow().signatureAttribute()).isNull(),
                () -> assertThat(compiler.method(SignatureInput.of("Mid rawSelf()"), mid)
                        .valueOrThrow().signatureAttribute()).isNull());
    }

    @Test
    @DisplayName("outer context bounds cannot resolve nested class members or parameters")
    void resolvesContextBoundsOnlyAgainstTheirOwnAndOuterLevels() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/O", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("p/O$In", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/O", 1),
                present("p/Node", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0),
                present("p/O$In$Node", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/O$In", 0)));
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("p").build())
                .build();
        final SignatureContext resolvesPackageNode = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$In;"))
                .classTypeParameters("<X>", "<A extends Node>")
                .build();
        final SignatureContext rejectsInnerVariable = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$In;"))
                .classTypeParameters("<X>", "<A extends X>")
                .build();

        assertAll(
                () -> assertThat(compiler.method(SignatureInput.of("A value()"), resolvesPackageNode)
                        .valueOrThrow().descriptor()).isEqualTo("()Lp/Node;"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> compiler.method(
                        SignatureInput.of("A value()"), rejectsInnerVariable)));
    }

    @Test
    @DisplayName("context formal bounds cannot resolve members of their own class")
    void suppressesOwnMembersInContextFormalBounds() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("q/C", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("q/C$M", ClassKind.CLASS, NestKind.STATIC_MEMBER, "q/C", 0)))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("q").build())
                .build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lq/C;"))
                .classTypeParameters("<T extends M>")
                .build();

        assertThatIllegalArgumentException().isThrownBy(() -> compiler.method(
                        SignatureInput.of("T value()"), context))
                .withMessageContaining("cannot resolve type `M`");
    }

    @Test
    @DisplayName("inconsistent enclosing metadata falls back to the confirmed raw member type")
    void toleratesInconsistentEnclosingChains() {
        final ClassOracle contextOracle = ClassOracle.of(List.of(
                present("p/X", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0),
                present("p/X$M", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/X", 0)));
        final SignatureCompiler contextCompiler = SignatureCompiler.builder().oracle(contextOracle).build();
        final SignatureContext context = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/X;"))
                .constructorShape(ConstructorShape.INNER)
                .outerClass(ClassDesc.ofDescriptor("Lp/Y;"))
                .build();
        final ClassOracle oracleOuter = ClassOracle.of(List.of(
                present("p/Weird", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/Outer", 0),
                present("p/Weird$M", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/Weird", 0)));
        final SignatureCompiler oracleCompiler = SignatureCompiler.builder().oracle(oracleOuter).build();
        final SignatureContext oracleContext = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Weird;"))
                .build();

        assertAll(
                () -> assertThat(contextCompiler.constructor(SignatureInput.of("X(M value)"), context)
                        .valueOrThrow().descriptor()).isEqualTo("(Lp/Y;Lp/X$M;)V"),
                () -> assertThat(oracleCompiler.method(SignatureInput.of("M value()"), oracleContext)
                        .valueOrThrow().descriptor()).isEqualTo("()Lp/Weird$M;"));
    }

    @Test
    @DisplayName("caller-parsed syntax resolves exactly like the text method entry")
    void resolvesCallerParsedSyntaxLikeTextEntry() {
        final String text = "String value()";
        final SignatureInput input = SignatureInput.of(text);
        final MethodSyntax syntax = SignatureParser.parseMethod(SourceText.of("<signature>", text)).valueOrThrow();
        final SignatureCompiler compiler = SignatureCompiler.defaults();

        final SignatureResult<CompiledMethod> parsed = compiler.method(input, SignatureContext.none());
        final SignatureResult<CompiledMethod> resolved = compiler.resolve(syntax, input, SignatureContext.none());

        assertAll(
                () -> assertThat(resolved.value()).isEqualTo(parsed.value()),
                () -> assertThat(resolved.diagnostics()).isEqualTo(parsed.diagnostics()));
    }

    @Test
    @DisplayName("caller-built missing syntax returns AN1075 instead of throwing")
    void resolvesCallerBuiltMissingSyntaxAsDiagnostic() {
        final MethodSyntax syntax = new MethodSyntax(
                List.of(), List.of(), List.of(), new TypeSyntax.Missing(0, 0, 0), null, -1, -1,
                List.of(), 0, List.of(), 0, 0);

        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().resolve(
                syntax, SignatureInput.of("x"), SignatureContext.none());

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1075"));
    }

    @Test
    @DisplayName("caller-built syntax with a void parameter returns AN1060")
    void resolvesCallerBuiltVoidParametersAsDiagnostics() {
        final TypeSyntax.Primitive voidType = new TypeSyntax.Primitive(PrimitiveType.VOID, 0, 4, 0);
        final MethodSyntax syntax = new MethodSyntax(
                List.of(), List.of(), List.of(), voidType, "f", 5, 6,
                List.of(new ParamSyntax(new TypeSyntax.Primitive(PrimitiveType.VOID, 7, 11, 0),
                        false, "x", 12, 13, 0, false, 7, 13)),
                0, List.of(), 0, 14);

        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults().resolve(
                syntax, SignatureInput.of("void f(void x)"), SignatureContext.none());

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1060"));
    }

    @Test
    @DisplayName("void with return or parameter dimensions reports AN1060 without throwing")
    void reportsVoidDimensionsWithoutThrowing() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();
        final MethodSyntax voidVarargs = Objects.requireNonNull(
                SignatureParser.parseMethod(SourceText.of("<signature>", "void f(void... x)")).value(),
                "void varargs syntax");

        assertAll(
                () -> assertThat(compiler.method("void f()[]").diagnostics().codeIds()).containsExactly("AN1060"),
                () -> assertThat(compiler.resolve(voidVarargs, SignatureInput.of("void f(void... x)"),
                        SignatureContext.none()).diagnostics().codeIds()).containsExactly("AN1060"));
    }

    @Test
    @DisplayName("caller-parsed misplaced varargs does not leak a model construction exception")
    void resolvesMisplacedVarargsWithoutThrowing() {
        final String text = "void f(int... a, int b)";
        final MethodSyntax syntax = Objects.requireNonNull(
                SignatureParser.parseMethod(SourceText.of("<signature>", text)).value(), "varargs syntax");

        final SignatureResult<CompiledMethod> result = SignatureCompiler.defaults()
                .resolve(syntax, SignatureInput.of(text), SignatureContext.none());

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.valueOrThrow().descriptor()).isEqualTo("([II)V"),
                () -> assertThat(result.valueOrThrow().isVarargs()).isFalse());
    }

    @Test
    @DisplayName("receiver parameters must be first non-array parameters of instance methods")
    void rejectsMisplacedStaticRepeatedAndArrayReceivers() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();

        assertAll(
                () -> assertThat(compiler.method("void f(int a, Foo this)").diagnostics().codeIds())
                        .containsExactly("AN1094"),
                () -> assertThat(compiler.method("static void f(Foo this)").diagnostics().codeIds())
                        .containsExactly("AN1094"),
                () -> assertThat(compiler.method("void f(Foo this, Bar this)").diagnostics().codeIds())
                        .containsExactly("AN1094"),
                () -> assertThat(compiler.method("void f(Foo this[])").diagnostics().codeIds())
                        .containsExactly("AN1094"));
    }

    @Test
    @DisplayName("static contexts retain configured class type variables for descriptor compilation")
    void retainsClassTypeVariablesInStaticContexts() {
        final SignatureContext context = SignatureContext.builder()
                .classTypeParameters("<K>")
                .staticMember(true)
                .build();

        final SignatureResult<CompiledType> result = SignatureCompiler.defaults()
                .type(SignatureInput.of("K"), context);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.valueOrThrow().genericSignature()).isEqualTo("TK;"));
    }

    @Test
    @DisplayName("the default input limit accepts 65536 units and rejects 65537")
    void enforcesDefaultInputLengthBoundary() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();
        final SignatureResult<CompiledType> accepted = compiler.type(" ".repeat(65_533) + "int");
        final SignatureResult<CompiledType> rejected = compiler.type(" ".repeat(65_534) + "int");

        assertAll(
                () -> assertThat(accepted.diagnostics()).isEmpty(),
                () -> assertThat(accepted.valueOrThrow().descriptor()).isEqualTo("I"),
                () -> assertThat(rejected.diagnostics().codeIds()).containsExactly("AN1072"));
    }

    @Test
    @DisplayName("slot accounting covers instance static member inner and enum declarations")
    void enforcesParameterSlotsAcrossDeclarationShapes() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();
        final SignatureContext staticMember = SignatureContext.builder().staticMember(true).build();
        final SignatureContext inner = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/O$I;"))
                .constructorShape(ConstructorShape.INNER)
                .outerClass(ClassDesc.ofDescriptor("Lp/O;"))
                .build();
        final SignatureContext enumeration = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/E;"))
                .constructorShape(ConstructorShape.ENUM)
                .build();

        assertAll(
                () -> assertThat(compiler.method("void instance(" + longParameters(127) + ")").diagnostics()).isEmpty(),
                () -> assertThat(compiler.method("void instance(" + longParameters(128) + ")")
                        .diagnostics().codeIds()).containsExactly("AN1070"),
                () -> assertThat(compiler.method("static void staticMethod(" + longParameters(128) + ")")
                        .diagnostics().codeIds()).containsExactly("AN1070"),
                () -> assertThat(compiler.method(SignatureInput.of("void member(" + longParameters(127)
                        + ", int finalValue)"), staticMember).diagnostics()).isEmpty(),
                () -> assertThat(compiler.constructor(SignatureInput.of("I(" + longParameters(127) + ")"), inner)
                        .diagnostics().codeIds()).containsExactly("AN1070"),
                () -> assertThat(compiler.constructor(SignatureInput.of("E(" + longParameters(126) + ")"), enumeration)
                        .diagnostics()).isEmpty(),
                () -> assertThat(compiler.constructor(SignatureInput.of("E(" + longParameters(127) + ")"), enumeration)
                        .diagnostics().codeIds()).containsExactly("AN1070"));
    }

    @Test
    @DisplayName("constructor and builder misuse fail immediately")
    void rejectsConfigurationMisuse() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureCompiler.defaults()
                        .constructor(SignatureInput.of("C()"), SignatureContext.none())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureCompiler.builder()
                        .maxInputLength(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureCompiler.builder()
                        .maxTypeNesting(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> SignatureCompiler.builder()
                        .maxTypeNesting(1025)));
    }

    /**
     * Creates comma-separated long parameters with deterministic source names.
     *
     * @param count parameter count
     * @return source fragment with exactly {@code count} parameters
     */
    @NotNull
    private static String longParameters(final int count) {
        final List<String> parameters = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            parameters.add("long value" + index);
        }
        return String.join(", ", parameters);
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
