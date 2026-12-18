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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.MethodSignature;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies method and constructor descriptors, signatures, attribute necessity, validation, and builder snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MethodModelTest {

    @Test
    @DisplayName("plain and raw methods have descriptors but no Signature attribute")
    void plainAndRawMethodsNeedNoAttribute() {
        final MethodModel plain = MethodModel.builder(PrimitiveType.VOID)
                .name("plain")
                .parameter(classType(ConstantDescs.CD_String), "s")
                .parameter(ArrayType.of(PrimitiveType.INT, 1), "a")
                .build();
        final MethodModel rawOnly = MethodModel.builder(PrimitiveType.VOID)
                .name("rawOnly")
                .parameter(classType(ConstantDescs.CD_List), "l")
                .build();

        assertAll(
                () -> verify(plain, "(Ljava/lang/String;[I)V", null, false, List.of()),
                () -> assertThat(plain.signatureString()).isEqualTo("(Ljava/lang/String;[I)V"),
                () -> assertThat(plain.toString())
                        .isEqualTo("MethodModel[plain (Ljava/lang/String;[I)V]"),
                () -> verify(rawOnly, "(Ljava/util/List;)V", null, false, List.of()));
    }

    @Test
    @DisplayName("sort method matches javac descriptor, signature, varargs, and exceptions")
    void sortMethodMatchesJavac() {
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final TypeVariable k = new TypeVariable("K", ConstantDescs.CD_Object);
        final TypeVariable t = new TypeVariable("T", comparable);
        final TypeParameter formalT = new TypeParameter(
                "T",
                null,
                List.of(ClassType.parameterized(comparable, TypeArgument.superBound(t))));
        final MethodModel sort = MethodModel.builder(PrimitiveType.VOID)
                .name("sort")
                .typeParameter(formalT)
                .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t)), "list")
                .parameter(ClassType.parameterized(
                        ClassDesc.of("java.util.Map$Entry"), TypeArgument.exact(k), TypeArgument.exact(t)), "e")
                .parameter(ArrayType.of(classType(ConstantDescs.CD_String), 1), "rest")
                .exception(classType(ClassDesc.of("java.io.IOException")))
                .varargs(true)
                .build();

        verify(
                sort,
                "(Ljava/util/List;Ljava/util/Map$Entry;[Ljava/lang/String;)V",
                "<T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;"
                        + "Ljava/util/Map$Entry<TK;TT;>;[Ljava/lang/String;)V",
                true,
                List.of("Ljava/io/IOException;"));
    }

    @Test
    @DisplayName("class and interface bound erasures match javac generic method output")
    void boundedGenericMethodsMatchJavac() {
        final TypeVariable x = new TypeVariable("X", ConstantDescs.CD_Number);
        final MethodModel pick = MethodModel.builder(x)
                .typeParameter(new TypeParameter(
                        "X",
                        classType(ConstantDescs.CD_Number),
                        List.of(classType(ClassDesc.of("java.lang.Runnable")))))
                .parameter(ArrayType.of(x, 1), "xs")
                .parameter(ArrayType.of(PrimitiveType.INT, 2), "m")
                .build();

        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final MethodModel max = MethodModel.builder(t)
                .typeParameter(new TypeParameter(
                        "T",
                        classType(ConstantDescs.CD_Object),
                        List.of(ClassType.parameterized(comparable, TypeArgument.exact(t)))))
                .parameter(ClassType.parameterized(
                        ConstantDescs.CD_Collection, TypeArgument.extendsBound(t)), "c")
                .build();

        final TypeVariable comparableT = new TypeVariable("T", comparable);
        final MethodModel f = MethodModel.builder(comparableT)
                .typeParameter(new TypeParameter(
                        "T",
                        null,
                        List.of(
                                ClassType.parameterized(comparable, TypeArgument.exact(comparableT)),
                                classType(ClassDesc.of("java.io.Serializable")))))
                .parameter(comparableT, "t")
                .build();

        assertAll(
                () -> verify(
                        pick,
                        "([Ljava/lang/Number;[[I)Ljava/lang/Number;",
                        "<X:Ljava/lang/Number;:Ljava/lang/Runnable;>([TX;[[I)TX;",
                        false,
                        List.of()),
                () -> verify(
                        max,
                        "(Ljava/util/Collection;)Ljava/lang/Object;",
                        "<T:Ljava/lang/Object;:Ljava/lang/Comparable<TT;>;>"
                                + "(Ljava/util/Collection<+TT;>;)TT;",
                        false,
                        List.of()),
                () -> verify(
                        f,
                        "(Ljava/lang/Comparable;)Ljava/lang/Comparable;",
                        "<T::Ljava/lang/Comparable<TT;>;:Ljava/io/Serializable;>(TT;)TT;",
                        false,
                        List.of()));
    }

    @Test
    @DisplayName("generic member return types use outer-chain signature syntax")
    void genericMemberReturnTypeMatchesJavac() {
        final ClassType e = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(classType(ConstantDescs.CD_String)));
        final MethodModel make = MethodModel.builder(ClassType.member(e, "Inner"))
                .parameter(classType(ConstantDescs.CD_String), "s")
                .build();

        verify(
                make,
                "(Ljava/lang/String;)LE$Inner;",
                "(Ljava/lang/String;)LE<Ljava/lang/String;>.Inner;",
                false,
                List.of());
    }

    @Test
    @DisplayName("identity and class-level type-variable methods retain generic signatures")
    void typeVariableMethodsMatchJavac() {
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final MethodModel id = MethodModel.builder(t)
                .typeParameter(TypeParameter.unbounded("T"))
                .parameter(t, "t")
                .build();
        final TypeVariable k = new TypeVariable("K", ConstantDescs.CD_Object);
        final MethodModel usesK = MethodModel.builder(PrimitiveType.VOID)
                .parameter(k, "k")
                .build();
        final TypeVariable u = new TypeVariable("U", ConstantDescs.CD_Object);
        final MethodModel tv = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(TypeParameter.unbounded("T"))
                .typeParameter(new TypeParameter(
                        "U", new TypeVariable("T", ConstantDescs.CD_Object), List.of()))
                .parameter(u, "u")
                .build();

        assertAll(
                () -> verify(
                        id,
                        "(Ljava/lang/Object;)Ljava/lang/Object;",
                        "<T:Ljava/lang/Object;>(TT;)TT;",
                        false,
                        List.of()),
                () -> verify(usesK, "(Ljava/lang/Object;)V", "(TK;)V", false, List.of()),
                () -> verify(
                        tv,
                        "(Ljava/lang/Object;)V",
                        "<T:Ljava/lang/Object;U:TT;>(TU;)V",
                        false,
                        List.of()));
    }

    @Test
    @DisplayName("thrown type variables cause every declared exception to enter the signature")
    void thrownTypeVariablesMatchJavacRule() {
        final TypeVariable x = new TypeVariable("X", ConstantDescs.CD_Exception);
        final ClassType io = classType(ClassDesc.of("java.io.IOException"));
        final MethodModel thrower = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(new TypeParameter("X", classType(ConstantDescs.CD_Exception), List.of()))
                .exception(x)
                .build();
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final MethodModel g = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(TypeParameter.unbounded("T"))
                .parameter(t, "t")
                .exception(io)
                .build();
        final MethodModel h = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(TypeParameter.unbounded("T"))
                .typeParameter(new TypeParameter("X", classType(ConstantDescs.CD_Exception), List.of()))
                .parameter(t, "t")
                .exception(io)
                .exception(x)
                .build();
        final TypeVariable classX = new TypeVariable("X", ConstantDescs.CD_Exception);
        final MethodModel classLevel = MethodModel.builder(PrimitiveType.VOID)
                .exception(classX)
                .exception(io)
                .build();

        assertAll(
                () -> verify(
                        thrower,
                        "()V",
                        "<X:Ljava/lang/Exception;>()V^TX;",
                        false,
                        List.of("Ljava/lang/Exception;")),
                () -> verify(
                        g,
                        "(Ljava/lang/Object;)V",
                        "<T:Ljava/lang/Object;>(TT;)V",
                        false,
                        List.of("Ljava/io/IOException;")),
                () -> verify(
                        h,
                        "(Ljava/lang/Object;)V",
                        "<T:Ljava/lang/Object;X:Ljava/lang/Exception;>(TT;)V^Ljava/io/IOException;^TX;",
                        false,
                        List.of("Ljava/io/IOException;", "Ljava/lang/Exception;")),
                () -> verify(
                        classLevel,
                        "()V",
                        "()V^TX;^Ljava/io/IOException;",
                        false,
                        List.of("Ljava/lang/Exception;", "Ljava/io/IOException;")));
    }

    @Test
    @DisplayName("wildcards, arrays, and generic varargs match javac output")
    void wildcardAndVarargsMethodsMatchJavac() {
        final TypeVariable k = new TypeVariable("K", ConstantDescs.CD_Object);
        final ClassType stringList = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(classType(ConstantDescs.CD_String)));
        final MethodModel wild = MethodModel.builder(
                        ArrayType.of(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.unbounded()), 1))
                .parameter(ClassType.parameterized(
                        ConstantDescs.CD_Map,
                        TypeArgument.extendsBound(k),
                        TypeArgument.superBound(stringList)), "m")
                .build();
        final MethodModel genericVarargs = MethodModel.builder(PrimitiveType.VOID)
                .parameter(ArrayType.of(stringList, 1), "ls")
                .varargs(true)
                .build();

        assertAll(
                () -> verify(
                        wild,
                        "(Ljava/util/Map;)[Ljava/util/List;",
                        "(Ljava/util/Map<+TK;-Ljava/util/List<Ljava/lang/String;>;>;)[Ljava/util/List<*>;",
                        false,
                        List.of()),
                () -> verify(
                        genericVarargs,
                        "([Ljava/util/List;)V",
                        "([Ljava/util/List<Ljava/lang/String;>;)V",
                        true,
                        List.of()));
    }

    @Test
    @DisplayName("plain and generic inner constructors omit the synthetic outer from signatures")
    void innerConstructorsMatchJavac() {
        final ClassDesc e = ClassDesc.of("E");
        final MethodModel plain = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, e)
                .parameter(PrimitiveType.INT, "a")
                .build();
        final TypeVariable k = new TypeVariable("K", ConstantDescs.CD_Object);
        final TypeVariable v = new TypeVariable("V", ConstantDescs.CD_Object);
        final MethodModel generic = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, e)
                .parameter(k, "k")
                .parameter(v, "v")
                .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(v)), "l")
                .build();

        assertAll(
                () -> verify(plain, "(LE;I)V", null, false, List.of()),
                () -> assertThat(plain.signatureString()).isEqualTo("(I)V"),
                () -> verify(
                        generic,
                        "(LE;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;)V",
                        "(TK;TV;Ljava/util/List<TV;>;)V",
                        false,
                        List.of()));
    }

    @Test
    @DisplayName("enum constructors always have source-only Signature attributes")
    void enumConstructorsMatchJavac() {
        final MethodModel empty = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.ENUM, null)
                .build();
        final MethodModel withInt = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.ENUM, null)
                .parameter(PrimitiveType.INT, "r")
                .build();
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final MethodModel genericVarargs = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.ENUM, null)
                .typeParameter(TypeParameter.unbounded("T"))
                .parameter(t, "t")
                .parameter(ArrayType.of(PrimitiveType.INT, 1), "x")
                .varargs(true)
                .build();

        assertAll(
                () -> verify(empty, "(Ljava/lang/String;I)V", "()V", false, List.of()),
                () -> assertThat(empty.toString()).isEqualTo(
                        "MethodModel[<init> (Ljava/lang/String;I)V signature=()V]"),
                () -> verify(withInt, "(Ljava/lang/String;II)V", "(I)V", false, List.of()),
                () -> verify(
                        genericVarargs,
                        "(Ljava/lang/String;ILjava/lang/Object;[I)V",
                        "<T:Ljava/lang/Object;>(TT;[I)V",
                        true,
                        List.of()));
    }

    @Test
    @DisplayName("plain generic and record constructors match javac descriptors and signatures")
    void plainConstructorsMatchJavac() {
        final TypeVariable x = new TypeVariable("X", ConstantDescs.CD_Exception);
        final MethodModel generic = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.PLAIN, null)
                .typeParameter(new TypeParameter("X", classType(ConstantDescs.CD_Exception), List.of()))
                .parameter(x, "x")
                .exception(x)
                .build();
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final MethodModel record = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.PLAIN, null)
                .parameter(t, "t")
                .parameter(PrimitiveType.INT, "x")
                .build();

        assertAll(
                () -> verify(
                        generic,
                        "(Ljava/lang/Exception;)V",
                        "<X:Ljava/lang/Exception;>(TX;)V^TX;",
                        false,
                        List.of("Ljava/lang/Exception;")),
                () -> verify(record, "(Ljava/lang/Object;I)V", "(TT;I)V", false, List.of()));
    }

    @Test
    @DisplayName("deep, static nested, and generic member constructor forms match javac")
    void remainingJavacParityFormsMatch() {
        final ClassType e = ClassType.parameterized(
                ClassDesc.of("E"), TypeArgument.exact(classType(ConstantDescs.CD_String)));
        final ClassType deepReturn = ClassType.member(
                ClassType.member(
                        ClassType.member(e, "A2", TypeArgument.exact(classType(ConstantDescs.CD_Integer))),
                        "B2"),
                "C2",
                TypeArgument.exact(classType(ConstantDescs.CD_Long)));
        final MethodModel deep = MethodModel.builder(deepReturn).build();
        final MethodModel staticNested = MethodModel.builder(ClassType.parameterized(
                        ClassDesc.of("E$SNested"), TypeArgument.exact(classType(ConstantDescs.CD_String))))
                .build();
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final TypeVariable u = new TypeVariable("U", ConstantDescs.CD_Object);
        final TypeVariable a = new TypeVariable("A", ConstantDescs.CD_Object);
        final TypeVariable b = new TypeVariable("B", ConstantDescs.CD_Object);
        final MethodModel inner = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("O1"))
                .typeParameter(new TypeParameter("T", u, List.of()))
                .typeParameter(TypeParameter.unbounded("U"))
                .parameter(t, "t")
                .parameter(u, "u")
                .parameter(a, "a")
                .parameter(ArrayType.of(b, 1), "bs")
                .exception(classType(ClassDesc.of("java.io.IOException")))
                .varargs(true)
                .build();
        final TypeVariable x = new TypeVariable("X", ConstantDescs.CD_Exception);
        final MethodModel outer = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.PLAIN, null)
                .typeParameter(new TypeParameter("X", classType(ConstantDescs.CD_Exception), List.of()))
                .parameter(x, "x")
                .exception(x)
                .build();
        final TypeVariable c = new TypeVariable("C", ConstantDescs.CD_Object);
        final MethodModel staticConstructor = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.PLAIN, null)
                .parameter(c, "c")
                .build();
        final MethodModel g2Inner = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("G2"))
                .parameter(PrimitiveType.INT, "a")
                .build();

        assertAll(
                () -> verify(deep, "()LE$A2$B2$C2;",
                        "()LE<Ljava/lang/String;>.A2<Ljava/lang/Integer;>.B2.C2<Ljava/lang/Long;>;",
                        false, List.of()),
                () -> verify(staticNested, "()LE$SNested;", "()LE$SNested<Ljava/lang/String;>;", false, List.of()),
                () -> verify(inner, "(LO1;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;[Ljava/lang/Object;)V",
                        "<T:TU;U:Ljava/lang/Object;>(TT;TU;TA;[TB;)V", true, List.of("Ljava/io/IOException;")),
                () -> verify(outer, "(Ljava/lang/Exception;)V", "<X:Ljava/lang/Exception;>(TX;)V^TX;",
                        false, List.of("Ljava/lang/Exception;")),
                () -> verify(staticConstructor, "(Ljava/lang/Object;)V", "(TC;)V", false, List.of()),
                () -> verify(g2Inner, "(LG2;I)V", null, false, List.of()));
    }

    @Test
    @DisplayName("constructor return type and outer-instance shape are validated in order")
    void constructorShapeIsValidated() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.INT)
                                .constructor(ConstructorShape.PLAIN, null)
                                .build())
                        .withMessage("constructor return type must be void"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .constructor(ConstructorShape.INNER, null)
                                .build())
                        .withMessage("INNER constructor needs an outer instance class"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .constructor(ConstructorShape.ENUM, ClassDesc.of("E"))
                                .build())
                        .withMessage("ENUM constructor must not have an outer instance class"));
    }

    @Test
    @DisplayName("rejected constructor replacements leave the prior configuration intact")
    void rejectedConstructorReplacementLeavesBuilderUnchanged() {
        final MethodModel.Builder builder = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("E"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.constructor(ConstructorShape.PLAIN, ClassDesc.ofDescriptor("La<b;")))
                .withMessage("outer instance class must not contain '<': a<b");

        assertThat(builder.build().descriptorString()).isEqualTo("(LE;)V");
    }

    @Test
    @DisplayName("variable arity declarations require a final array parameter")
    void varargsRequiresFinalArray() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).varargs(true).build())
                        .withMessage("variable arity method needs at least one parameter"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .parameter(classType(ConstantDescs.CD_String), "s")
                                .varargs(true)
                                .build())
                        .withMessage("variable arity parameter must be an array type: Ljava/lang/String;"),
                () -> assertThat(MethodModel.builder(PrimitiveType.VOID)
                        .parameter(ArrayType.of(PrimitiveType.INT, 2), "a")
                        .varargs(true)
                        .build()
                        .descriptorString()).isEqualTo("([[I)V"));
    }

    @Test
    @DisplayName("exception types must be non-parameterized class types or variables")
    void invalidExceptionTypesAreRejected() {
        final ClassType genericList = ClassType.parameterized(
                ConstantDescs.CD_List, TypeArgument.exact(classType(ConstantDescs.CD_String)));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .exception(PrimitiveType.INT)
                                .build())
                        .withMessage("exception type must be a class type or a type variable: int"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .exception(ArrayType.of(PrimitiveType.INT, 1))
                                .build())
                        .withMessage("exception type must be a class type or a type variable: [I"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .exception(genericList)
                                .build())
                        .withMessage("exception type must not be parameterized: "
                                + "Ljava/util/List<Ljava/lang/String;>;"));
    }

    @Test
    @DisplayName("duplicate formal names and inconsistent local erasures are rejected")
    void formalTypeParametersAreConsistent() {
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final TypeVariable wrongT = new TypeVariable("T", ConstantDescs.CD_Object);
        final TypeParameter comparableT = new TypeParameter(
                "T",
                null,
                List.of(ClassType.parameterized(comparable, TypeArgument.exact(wrongT))));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .typeParameter(TypeParameter.unbounded("T"))
                                .typeParameter(TypeParameter.unbounded("T"))
                                .build())
                        .withMessage("duplicate type parameter T"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .typeParameter(comparableT)
                                .build())
                        .withMessage("type variable T has erasure Ljava/lang/Object; "
                                + "but its type parameter erases to Ljava/lang/Comparable;"));
    }

    @Test
    @DisplayName("self-referential type-variable class bounds are rejected")
    void rejectsSelfReferentialTypeVariableClassBound() {
        final TypeParameter self = new TypeParameter(
                "T", new TypeVariable("T", ConstantDescs.CD_Object), List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .typeParameter(self)
                                .build())
                        .withMessage("cyclic type-variable class bounds: T"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                                .typeParameter(self)
                                .build())
                        .withMessage("cyclic type-variable class bounds: T"));
    }

    @Test
    @DisplayName("two-variable type-variable class-bound cycles are rejected")
    void rejectsTwoVariableTypeVariableClassBoundCycle() {
        final TypeParameter t = new TypeParameter(
                "T", new TypeVariable("U", ConstantDescs.CD_Object), List.of());
        final TypeParameter u = new TypeParameter(
                "U", new TypeVariable("T", ConstantDescs.CD_Object), List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .typeParameter(t)
                                .typeParameter(u)
                                .build())
                        .withMessage("cyclic type-variable class bounds: T, U"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                                .typeParameter(t)
                                .typeParameter(u)
                                .build())
                        .withMessage("cyclic type-variable class bounds: T, U"));
    }

    @Test
    @DisplayName("longer type-variable class-bound cycles name variables in declaration order")
    void rejectsLongerTypeVariableClassBoundCycle() {
        final TypeParameter u = new TypeParameter(
                "U", new TypeVariable("V", ConstantDescs.CD_Object), List.of());
        final TypeParameter t = new TypeParameter(
                "T", new TypeVariable("U", ConstantDescs.CD_Object), List.of());
        final TypeParameter v = new TypeParameter(
                "V", new TypeVariable("T", ConstantDescs.CD_Object), List.of());

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID)
                                .typeParameter(u)
                                .typeParameter(t)
                                .typeParameter(v)
                                .build())
                        .withMessage("cyclic type-variable class bounds: U, T, V"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                                .typeParameter(u)
                                .typeParameter(t)
                                .typeParameter(v)
                                .build())
                        .withMessage("cyclic type-variable class bounds: U, T, V"));
    }

    @Test
    @DisplayName("non-cyclic type-variable class-bound chains are accepted")
    void acceptsNonCyclicTypeVariableClassBoundChain() {
        final TypeParameter t = new TypeParameter(
                "T", new TypeVariable("U", ConstantDescs.CD_Object), List.of());
        final TypeParameter u = TypeParameter.unbounded("U");
        final MethodModel method = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(t)
                .typeParameter(u)
                .build();
        final ClassHeaderModel header = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .typeParameter(t)
                .typeParameter(u)
                .build();

        assertAll(
                () -> assertThat(method.signatureString()).isEqualTo("<T:TU;U:Ljava/lang/Object;>()V"),
                () -> assertThat(header.signatureString())
                        .isEqualTo("<T:TU;U:Ljava/lang/Object;>Ljava/lang/Object;"));
    }

    @Test
    @DisplayName("method and parameter names reject signature delimiters but accept non-BMP text")
    void namesAreValidated() {
        final MethodModel unicode = MethodModel.builder(PrimitiveType.VOID).name("𝔸").build();

        assertAll(
                () -> assertThat(unicode.name()).isEqualTo("𝔸"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).name("<init>"))
                        .withMessage("method name must not contain '<': <init>"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).name("a.b"))
                        .withMessage("method name must not contain '.': a.b"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).name(""))
                        .withMessage("method name must not be empty"));
    }

    @Test
    @DisplayName("builder rejects null reference arguments by their parameter names")
    void builderRejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(null))
                        .withMessage("returnType"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).typeParameter(null))
                        .withMessage("typeParameter"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).parameter((Parameter) null))
                        .withMessage("parameter"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).parameter(null, null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).exception(null))
                        .withMessage("exceptionType"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> MethodModel.builder(PrimitiveType.VOID).constructor(null, null))
                        .withMessage("shape"));
    }

    @Test
    @DisplayName("builder snapshots are independent and expose unmodifiable lists")
    void builderSnapshotsAreIndependent() {
        final MethodModel.Builder builder = MethodModel.builder(PrimitiveType.VOID)
                .name("m")
                .parameter(PrimitiveType.INT, "a");
        final MethodModel first = builder.build();
        final MethodModel same = builder.build();
        builder.parameter(PrimitiveType.LONG, "b");
        final MethodModel changed = builder.build();

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotSameAs(same),
                () -> assertThat(first.descriptorString()).isEqualTo("(I)V"),
                () -> assertThat(changed.descriptorString()).isEqualTo("(IJ)V"),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> first.parameters().clear()),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> first.typeParameters().clear()),
                () -> assertThatExceptionOfType(UnsupportedOperationException.class)
                        .isThrownBy(() -> first.exceptionTypes().clear()));
    }

    @Test
    @DisplayName("long method names are bounded in renderings")
    void longNamesAreBoundedInRenderings() {
        final MethodModel method = MethodModel.builder(PrimitiveType.VOID).name("m".repeat(1_000_000)).build();

        assertThat(method.toString()).hasSizeLessThanOrEqualTo(276).contains("...");
    }

    @Test
    @DisplayName("parameter names affect method equality and hashes")
    void parameterNamesAffectValueSemantics() {
        final MethodModel first = MethodModel.builder(PrimitiveType.VOID)
                .parameter(PrimitiveType.INT, "a")
                .build();
        final MethodModel second = MethodModel.builder(PrimitiveType.VOID)
                .parameter(PrimitiveType.INT, "b")
                .build();

        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }

    @Test
    @DisplayName("method equality distinguishes every declaration property")
    void equalityDistinguishesEveryDeclarationProperty() {
        final ArrayType strings = ArrayType.of(classType(ConstantDescs.CD_String), 1);
        final MethodModel fixedArity = MethodModel.builder(PrimitiveType.VOID).parameter(strings, "p").build();
        final MethodModel variableArity = MethodModel.builder(PrimitiveType.VOID)
                .parameter(strings, "p")
                .varargs(true)
                .build();
        final MethodModel plainConstructor = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.PLAIN, null)
                .build();
        final MethodModel enumConstructor = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.ENUM, null)
                .build();
        final MethodModel firstInner = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("gen.First"))
                .build();
        final MethodModel secondInner = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("gen.Second"))
                .build();
        final MethodModel ioException = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(TypeParameter.unbounded("T"))
                .exception(classType(ClassDesc.of("java.io.IOException")))
                .build();
        final MethodModel runtimeException = MethodModel.builder(PrimitiveType.VOID)
                .typeParameter(TypeParameter.unbounded("T"))
                .exception(classType(ClassDesc.of("java.lang.RuntimeException")))
                .build();
        final MethodModel voidReturn = MethodModel.builder(PrimitiveType.VOID).build();
        final MethodModel intReturn = MethodModel.builder(PrimitiveType.INT).build();
        final MethodModel objectErasure = MethodModel.builder(new TypeVariable("K", ConstantDescs.CD_Object)).build();
        final MethodModel numberErasure = MethodModel.builder(new TypeVariable("K", ConstantDescs.CD_Number)).build();

        assertAll(
                () -> assertThat(fixedArity).isNotEqualTo(variableArity),
                () -> assertThat(plainConstructor).isNotEqualTo(enumConstructor),
                () -> assertThat(firstInner).isNotEqualTo(secondInner),
                () -> assertThat(ioException).isNotEqualTo(runtimeException),
                () -> assertThat(voidReturn).isNotEqualTo(intReturn),
                () -> assertThat(objectErasure).isNotEqualTo(numberErasure));
    }

    /**
     * Checks all externally observable method encodings and round-trips them through the JDK parsers.
     *
     * @param method the model to verify
     * @param descriptor the literal expected descriptor
     * @param signatureAttribute the literal expected Signature attribute, or {@code null}
     * @param varargs the literal expected variable-arity flag
     * @param exceptionDescriptors the literal expected erased exception descriptors
     */
    private static void verify(@NotNull final MethodModel method,
            @NotNull final String descriptor,
            @Nullable final String signatureAttribute,
            final boolean varargs,
            @NotNull final List<String> exceptionDescriptors) {
        final List<String> actualExceptions = new ArrayList<>();
        for (final JvmType exceptionType : method.exceptionTypes()) {
            actualExceptions.add(exceptionType.erasure().descriptorString());
        }
        assertAll(
                () -> assertThat(method.descriptorString()).isEqualTo(descriptor),
                () -> assertThat(MethodTypeDesc.ofDescriptor(method.descriptorString()).descriptorString())
                        .isEqualTo(descriptor),
                () -> assertThat(method.signatureAttribute()).isEqualTo(signatureAttribute),
                () -> assertThat(MethodSignature.parseFrom(method.signatureString()).signatureString())
                        .isEqualTo(method.signatureString()),
                () -> assertThat(method.isVarargs()).isEqualTo(varargs),
                () -> assertThat(actualExceptions).containsExactlyElementsOf(exceptionDescriptors));
    }

    /**
     * Wraps a class descriptor as a raw resolved class type.
     *
     * @param descriptor the class or interface descriptor
     * @return a new raw class type
     */
    @NotNull
    private static ClassType classType(@NotNull final ClassDesc descriptor) {
        return ClassType.of(descriptor);
    }
}
