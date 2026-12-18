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
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies class-header resolution, validation, context semantics, and compiled views.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureCompilerClassHeaderTest {

    @Test
    @DisplayName("generic class and interface headers reproduce javac signatures")
    void compilesGenericHeaders() {
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .imports(Imports.builder().currentPackage("p").onDemand("java.util").build())
                .build();
        final CompiledClass box = compiler.classHeader(
                "class Box<T extends Comparable<T>> implements Comparable<Box<T>>").valueOrThrow();
        final CompiledClass map = compiler.classHeader(
                "interface Pair<K, V extends K> extends Map<K, V>, java.io.Serializable").valueOrThrow();

        assertAll(
                () -> assertThat(box.name()).isEqualTo("Box"),
                () -> assertThat(box.signatureAttribute()).isEqualTo(
                        "<T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;"
                                + "Ljava/lang/Comparable<Lp/Box<TT;>;>;"),
                () -> assertThat(box.genericSignature()).isEqualTo(box.signatureAttribute()),
                () -> assertThat(box.superclass().descriptorString()).isEqualTo("Ljava/lang/Object;"),
                () -> assertThat(box.interfaces()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/lang/Comparable;"),
                () -> assertThat(map.signatureAttribute()).isEqualTo(
                        "<K:Ljava/lang/Object;V:TK;>Ljava/lang/Object;Ljava/util/Map<TK;TV;>;"
                                + "Ljava/io/Serializable;"),
                () -> assertThat(map.superclass()).isEqualTo(ClassDesc.of("java.lang.Object")),
                () -> assertThat(map.interfaces()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/util/Map;", "Ljava/io/Serializable;"));
    }

    @Test
    @DisplayName("empty anonymous and implicit class headers use Object without an attribute")
    void compilesMinimalHeaders() {
        final CompiledClass empty = SignatureCompiler.defaults().classHeader("").valueOrThrow();
        final CompiledClass anonymous = SignatureCompiler.defaults()
                .classHeader("class <T> extends java.util.ArrayList<T>").valueOrThrow();
        final CompiledClass implicit = SignatureCompiler.defaults().classHeader("Box<T>").valueOrThrow();

        assertAll(
                () -> assertThat(empty.name()).isNull(),
                () -> assertThat(empty.signatureAttribute()).isNull(),
                () -> assertThat(empty.genericSignature()).isEqualTo("Ljava/lang/Object;"),
                () -> assertThat(empty.interfaces()).isEmpty(),
                () -> assertThat(anonymous.name()).isNull(),
                () -> assertThat(anonymous.signatureAttribute())
                        .isEqualTo("<T:Ljava/lang/Object;>Ljava/util/ArrayList<TT;>;"),
                () -> assertThat(implicit.name()).isEqualTo("Box"),
                () -> assertThat(implicit.signatureAttribute())
                        .isEqualTo("<T:Ljava/lang/Object;>Ljava/lang/Object;"));
    }

    @Test
    @DisplayName("a new inner class self type receives its generic enclosing qualification")
    void qualifiesUnknownInnerSelfType() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/Outer", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1)))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("p").build())
                .build();
        final SignatureContext inner = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Outer$New;"))
                .outerClass(ClassDesc.ofDescriptor("Lp/Outer;"))
                .classTypeParameters("", "<A>")
                .build();
        final SignatureContext staticMember = SignatureContext.builder()
                .declaringClass(ClassDesc.ofDescriptor("Lp/Outer$New;"))
                .outerClass(ClassDesc.ofDescriptor("Lp/Outer;"))
                .classTypeParameters("", "<A>")
                .staticMember(true)
                .build();

        final CompiledClass member = compiler.classHeader(SignatureInput.of(
                "class New implements Comparable<New>"), inner).valueOrThrow();
        final CompiledClass nested = compiler.classHeader(SignatureInput.of(
                "static class New implements Comparable<New>"), staticMember).valueOrThrow();
        final CompiledClass nestedInterface = compiler.classHeader(SignatureInput.of(
                "interface New extends Comparable<New>"), inner).valueOrThrow();

        assertAll(
                () -> assertThat(member.signatureAttribute()).isEqualTo(
                        "Ljava/lang/Object;Ljava/lang/Comparable<Lp/Outer<TA;>.New;>;"),
                () -> assertThat(nested.signatureAttribute()).isEqualTo(
                        "Ljava/lang/Object;Ljava/lang/Comparable<Lp/Outer$New;>;"),
                () -> assertThat(nestedInterface.signatureAttribute()).isEqualTo(
                        "Ljava/lang/Object;Ljava/lang/Comparable<Lp/Outer$New;>;"));
    }

    @Test
    @DisplayName("header self metadata gives the declared class its actual generic arity")
    void validatesDeclaredClassArity() {
        final SignatureResult<CompiledClass> result = SignatureCompiler.defaults().classHeader(
                "class Node<T> implements Comparable<Node<T, T>>");

        assertThat(result.diagnostics().codeIds()).containsExactly("AN1078");
    }

    @Test
    @DisplayName("direct supertype rules reject wrong kinds and duplicate erasures")
    void validatesDirectSupertypes() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();

        assertAll(
                () -> assertThat(compiler.classHeader("class X extends Runnable").diagnostics().codeIds())
                        .containsExactly("AN1098"),
                () -> assertThat(compiler.classHeader("interface X extends Object").diagnostics().codeIds())
                        .containsExactly("AN1098"),
                () -> assertThat(compiler.classHeader(
                        "class X implements Runnable, Runnable").diagnostics().codeIds())
                        .containsExactly("AN1099"),
                () -> assertThat(compiler.classHeader(
                        "class X implements Comparable<String>, Comparable<Integer>").diagnostics().codeIds())
                        .containsExactly("AN1099"),
                () -> assertThat(compiler.classHeader(
                        "class X extends java.util.ArrayList<? extends Number>").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader(
                        "class X<T> extends T").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader("class X extends int[]").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader(
                        "class X implements Comparable<String>, java.lang.Comparable<String>")
                        .diagnostics().codeIds()).containsExactly("AN1099"),
                () -> assertThat(compiler.classHeader(
                        "class W implements Comparable<?>").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader("class X implements int").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader("class X extends String[]").diagnostics().codeIds())
                        .containsExactly("AN1097"),
                () -> assertThat(compiler.classHeader(
                        "interface I implements Runnable").diagnostics().codeIds())
                        .containsExactly("AN1071"));
    }

    @Test
    @DisplayName("raw generic supertypes omit the Signature attribute")
    void omitsRawSupertypeSignatureAttribute() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/Base", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1)))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("p").build())
                .build();

        final CompiledClass compiled = compiler.classHeader(
                "class Raw extends Base implements Runnable").valueOrThrow();

        assertAll(
                () -> assertThat(compiled.signatureAttribute()).isNull(),
                () -> assertThat(compiled.genericSignature())
                        .isEqualTo("Lp/Base;Ljava/lang/Runnable;"),
                () -> assertThat(compiled.superclass().descriptorString()).isEqualTo("Lp/Base;"),
                () -> assertThat(compiled.interfaces()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/lang/Runnable;"));
    }

    @Test
    @DisplayName("only the direct supertype segment rejects wildcard arguments")
    void permitsWildcardsOnEnclosingSupertypeSegments() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("p/Nest", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 1),
                present("p/Nest$M", ClassKind.CLASS, NestKind.INNER_MEMBER, "p/Nest", 0)))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("p").build())
                .build();

        final CompiledClass exact = compiler.classHeader(
                "class Q extends Nest<String>.M").valueOrThrow();
        final CompiledClass wildcard = compiler.classHeader(
                "class R extends Nest<?>.M").valueOrThrow();
        final CompiledClass nested = compiler.classHeader(
                "class S implements java.util.List<java.util.List<?>>").valueOrThrow();

        assertAll(
                () -> assertThat(exact.signatureAttribute())
                        .isEqualTo("Lp/Nest<Ljava/lang/String;>.M;"),
                () -> assertThat(wildcard.signatureAttribute()).isEqualTo("Lp/Nest<*>.M;"),
                () -> assertThat(nested.signatureAttribute())
                        .isEqualTo("Ljava/lang/Object;Ljava/util/List<Ljava/util/List<*>;>;"));
    }

    @Test
    @DisplayName("unknown supertype kinds follow warning and promotion policies")
    void handlesUnknownSupertypeKinds() {
        final SignatureCompiler warnings = SignatureCompiler.builder()
                .oracle(ClassOracle.none())
                .unknownClasses(UnknownClassPolicy.ASSUME_WITH_WARNING)
                .build();
        final SignatureCompiler errors = SignatureCompiler.builder()
                .oracle(ClassOracle.none())
                .unknownClasses(UnknownClassPolicy.ASSUME_WITH_WARNING)
                .warningsAsErrors(true)
                .build();
        final String header = "class X extends com.acme.Base implements com.acme.Api";

        final SignatureResult<CompiledClass> warning = warnings.classHeader(header);
        final SignatureResult<CompiledClass> error = errors.classHeader(header);

        assertAll(
                () -> assertThat(warning.diagnostics().stream().map(diagnostic -> diagnostic.code().id()))
                        .containsExactly("AN1076", "AN1076"),
                () -> assertThat(warning.value()).isNotNull(),
                () -> assertThat(warning.valueOrThrow().superclass().descriptorString())
                        .isEqualTo("Lcom/acme/Base;"),
                () -> assertThat(warning.valueOrThrow().interfaces())
                        .extracting(ClassDesc::descriptorString).containsExactly("Lcom/acme/Api;"),
                () -> assertThat(error.value()).isNull(),
                () -> assertThatThrownBy(error::valueOrThrow)
                        .isInstanceOf(InvalidSignatureException.class));
    }

    @Test
    @DisplayName("class header formal bounds report duplicate cycles and invalid order")
    void validatesHeaderFormalBounds() {
        final SignatureCompiler compiler = SignatureCompiler.defaults();

        assertAll(
                () -> assertThat(compiler.classHeader("class C<T extends U, U extends T>")
                        .diagnostics().codeIds()).containsExactly("AN1084"),
                () -> assertThat(compiler.classHeader("class C<T, T>")
                        .diagnostics().codeIds()).containsExactly("AN1083"),
                () -> assertThat(compiler.classHeader("class C<T extends Runnable & Number>")
                        .diagnostics().codeIds()).containsExactly("AN1085"),
                () -> assertThat(compiler.classHeader(
                        "class Z<Z> extends java.util.ArrayList<Z>").valueOrThrow().signatureAttribute())
                        .isEqualTo("<Z:Ljava/lang/Object;>Ljava/util/ArrayList<TZ;>;"));
    }

    @Test
    @DisplayName("class headers honor feature and input length policies")
    void enforcesHeaderPolicies() {
        final SignatureCompiler modifiers = SignatureCompiler.builder()
                .feature(SignatureFeature.MODIFIERS, FeaturePolicy.REJECT)
                .build();
        final SignatureCompiler annotations = SignatureCompiler.builder()
                .feature(SignatureFeature.ANNOTATIONS, FeaturePolicy.REJECT)
                .build();
        final SignatureCompiler shortInput = SignatureCompiler.builder().maxInputLength(10).build();

        assertAll(
                () -> assertThat(modifiers.classHeader("public abstract class X")
                        .diagnostics().stream().map(diagnostic -> diagnostic.code().id()))
                        .containsExactly("AN1067", "AN1067"),
                () -> assertThat(annotations.classHeader("@Deprecated class X")
                        .diagnostics().codeIds()).containsExactly("AN1067"),
                () -> assertThat(shortInput.classHeader("class Xxxxx")
                        .diagnostics().codeIds()).containsExactly("AN1072"));
    }

    @Test
    @DisplayName("header members require explicit qualification through the declared class")
    void suppressesDeclaredClassMemberLookup() {
        final ClassOracle oracle = ClassOracle.of(List.of(
                present("q/C", ClassKind.CLASS, NestKind.TOP_LEVEL, null, 0),
                present("q/C$M", ClassKind.CLASS, NestKind.STATIC_MEMBER, "q/C", 0)))
                .orElse(ClassOracle.platform());
        final SignatureCompiler compiler = SignatureCompiler.builder()
                .oracle(oracle)
                .imports(Imports.builder().currentPackage("q").build())
                .build();

        final SignatureResult<CompiledClass> implicit = compiler.classHeader("class C<T extends M>");
        final CompiledClass explicit = compiler.classHeader("class C<T extends C.M>").valueOrThrow();

        assertAll(
                () -> assertThat(implicit.diagnostics().codeIds()).containsExactly("AN1075"),
                () -> assertThat(explicit.signatureAttribute())
                        .isEqualTo("<T:Lq/C$M;>Ljava/lang/Object;"));
    }

    @Test
    @DisplayName("header context level zero is ignored while later levels still resolve")
    void ignoresContextLevelZero() {
        final SignatureContext valid = SignatureContext.builder()
                .classTypeParameters("<T extends Nonexistent>", "<A>")
                .build();
        final SignatureContext invalid = SignatureContext.builder()
                .classTypeParameters("", "<A extends Nonexistent>")
                .build();

        assertAll(
                () -> assertThat(SignatureCompiler.defaults().classHeader(
                        SignatureInput.of("class G<B>"), valid).value()).isNotNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        SignatureCompiler.defaults().classHeader(SignatureInput.of("class G<B>"), invalid))
                        .withMessageContaining("cannot resolve type `Nonexistent`"));
    }

    @Test
    @DisplayName("declared class lookup is memoized once before self resolution")
    void memoizesDeclaredClassLookup() {
        final AtomicInteger lookups = new AtomicInteger();
        final ClassOracle oracle = internalName -> {
            if (internalName.equals("Node")) {
                lookups.incrementAndGet();
            }
            return ClassOracle.platform().lookup(internalName);
        };
        final SignatureCompiler compiler = SignatureCompiler.builder().oracle(oracle).build();

        final CompiledClass node = compiler.classHeader(
                "class Node<T> implements Comparable<Node<T>>").valueOrThrow();

        assertAll(
                () -> assertThat(node.signatureAttribute()).isEqualTo(
                        "<T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<LNode<TT;>;>;"),
                () -> assertThat(lookups).hasValue(1));
    }

    @Test
    @DisplayName("unit inputs retain their host source map and shifted spans")
    void retainsUnitSourceMap() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("Host.java", "@Header(\"class A extends Runnable\")"));
        final SignatureInput input = SignatureInput.of(map, unit, 9, 33);
        final SignatureResult<CompiledClass> result = SignatureCompiler.defaults()
                .classHeader(input, SignatureContext.none());

        assertAll(
                () -> assertThat(result.sourceMap()).isSameAs(map),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1098"),
                () -> assertThat(result.diagnostics().get(0).anchorSpan()).isNotNull().satisfies(span -> {
                    assertThat(span.start()).isEqualTo(25);
                    assertThat(span.end()).isEqualTo(33);
                }));
    }

    @Test
    @Tag("deep-nesting")
    @DisplayName("one thousand nested superclass arguments compile on a 512 KiB stack")
    void compilesDeepHeaderIteratively() throws InterruptedException {
        final SignatureCompiler compiler = SignatureCompiler.builder().maxTypeNesting(1024).build();
        final String header = "class X extends "
                + "java.util.ArrayList<".repeat(1_000) + "String" + ">".repeat(1_000);
        final AtomicReference<SignatureResult<CompiledClass>> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = Thread.ofPlatform().stackSize(512L * 1024L).unstarted(() -> {
            try {
                result.set(compiler.classHeader(header));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });

        thread.start();
        thread.join();

        assertAll(
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(result.get()).isNotNull(),
                () -> assertThat(result.get().diagnostics()).isEmpty(),
                () -> assertThat(result.get().value()).isNotNull());
    }

    @Test
    @DisplayName("class-header cancellation and null contracts match other entries")
    void enforcesCallContracts() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final SignatureCompiler compiler = SignatureCompiler.defaults();
        final SignatureInput input = SignatureInput.of("class X");

        assertAll(
                () -> assertThatThrownBy(() -> compiler.classHeader(
                        input, SignatureContext.none(), source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class),
                () -> assertThatNullPointerException().isThrownBy(() -> compiler.classHeader((String) null))
                        .withMessage("header"),
                () -> assertThatNullPointerException().isThrownBy(() -> compiler.classHeader(
                        null, SignatureContext.none())).withMessage("input"),
                () -> assertThatNullPointerException().isThrownBy(() -> compiler.classHeader(input, null))
                        .withMessage("context"),
                () -> assertThatNullPointerException().isThrownBy(() -> compiler.classHeader(
                        input, SignatureContext.none(), null)).withMessage("cancellation"));
    }

    /**
     * Creates one present class metadata fixture.
     *
     * @param name internal name
     * @param kind class kind
     * @param nest nest relationship
     * @param outer optional outer name
     * @param typeParameters generic arity
     * @return immutable metadata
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
