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

/**
 * Defines immutable resolved models for JVM types, methods, and class headers.
 *
 * <p>Every model exposes JVM descriptor or generic-signature text without loading the represented classes. A method or
 * class header exposes both its complete generic signature and the nullable Signature-attribute value that matches
 * javac's attribute-necessity rule. Deeply nested models are traversed iteratively, including during equality, hashing,
 * and rendering.
 *
 * <p>The following compiled example builds a generic method model.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=methodModel :
 * final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
 * final TypeVariable t = new TypeVariable("T", comparable);
 * final MethodModel sort = MethodModel.builder(PrimitiveType.VOID)
 *         .name("sort")
 *         .typeParameter(new TypeParameter("T", null,
 *                 List.of(ClassType.parameterized(comparable, TypeArgument.superBound(t)))))
 *         .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t)), "list")
 *         .build();
 * // sort.descriptorString()   -> (Ljava/util/List;)V
 * // sort.signatureAttribute() -> <T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;)V
 * }
 * <!-- @formatter:on -->
 *
 * <p>All values in the package are immutable and thread-safe. The nested builders of {@link MethodModel} and
 * {@link ClassHeaderModel} are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmType
 * @see MethodModel
 * @see ClassHeaderModel
 */
package de.splatgames.aether.nodes.kit.jvmsig.model;
