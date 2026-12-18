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

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.MethodModel;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.List;

/**
 * Provides compiled snippets for direct construction of resolved JVM signature models.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmsigModelSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private JvmsigModelSnippets() {
    }

    /**
     * Builds a generic method with an interface-first recursive bound.
     *
     * @return the resolved method model shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static MethodModel methodModel() {
        // @formatter:off
        // @start region="methodModel"
        final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
        final TypeVariable t = new TypeVariable("T", comparable);
        final MethodModel sort = MethodModel.builder(PrimitiveType.VOID)
                .name("sort")
                .typeParameter(new TypeParameter("T", null,
                        List.of(ClassType.parameterized(comparable, TypeArgument.superBound(t)))))
                .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t)), "list")
                .build();
        // sort.descriptorString()   -> (Ljava/util/List;)V
        // sort.signatureAttribute() -> <T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;)V
        // @end
        // @formatter:on
        return sort;
    }

    /**
     * Builds flat and enclosing-chain member type forms.
     *
     * @return the two member types in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<ClassType> memberTypes() {
        // @formatter:off
        // @start region="memberType"
        final ClassType entry = ClassType.parameterized(
                ClassDesc.of("java.util.Map$Entry"),
                TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)),
                TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
        final ClassType e = ClassType.parameterized(
                ClassDesc.of("com.example.E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
        final ClassType inner = ClassType.member(e, "Inner");
        // entry.signatureString() -> Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;
        // inner.signatureString() -> Lcom/example/E<Ljava/lang/String;>.Inner;
        // @end
        // @formatter:on
        return List.of(entry, inner);
    }

    /**
     * Builds an inner-class constructor whose descriptor contains the enclosing instance.
     *
     * @return the inner constructor model shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static MethodModel innerConstructor() {
        // @formatter:off
        // @start region="innerConstructor"
        final MethodModel constructor = MethodModel.builder(PrimitiveType.VOID)
                .constructor(ConstructorShape.INNER, ClassDesc.of("com.example.E"))
                .parameter(PrimitiveType.INT, "a")
                .build();
        // constructor.descriptorString()   -> (Lcom/example/E;I)V
        // constructor.signatureAttribute() -> null
        // @end
        // @formatter:on
        return constructor;
    }

    /**
     * Builds a generic class header with a parameterized superinterface.
     *
     * @return the class-header model shown in the documentation
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static ClassHeaderModel classHeader() {
        // @formatter:off
        // @start region="classHeader"
        final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
        final ClassHeaderModel box = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
                .name("Box")
                .typeParameter(TypeParameter.unbounded("T"))
                .superinterface(ClassType.parameterized(
                        ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(t)))
                .build();
        // box.signatureAttribute()
        // -> <T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;
        // @end
        // @formatter:on
        return box;
    }
}
