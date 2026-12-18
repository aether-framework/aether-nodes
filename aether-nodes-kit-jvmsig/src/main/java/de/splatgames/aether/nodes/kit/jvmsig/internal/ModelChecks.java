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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Enforces consistency rules that require a complete method or class-header model.
 *
 * <p>Declared erasures are indexed for lookup only. Traversal follows declaration order and pre-order within each type,
 * so an exception always identifies the first inconsistent occurrence deterministically.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ModelChecks {

    /**
     * Prevents instantiation of the stateless checks.
     */
    private ModelChecks() {
    }

    /**
     * Requires every occurrence of a locally declared type variable to use its declaration's erasure.
     *
     * <p>Type variables not named by {@code declared} belong to an enclosing declaration and are ignored. Formal bounds
     * are visited first, followed by {@code roots}, both in declaration order.
     *
     * @param declared the local formal type parameters
     * @param roots the return, parameter, exception, superclass, or superinterface roots to inspect
     * @throws NullPointerException if a list or an element is {@code null}
     * @throws IllegalArgumentException if the first locally declared variable occurrence has a different erasure
     */
    public static void requireConsistentTypeVariables(@NotNull final List<TypeParameter> declared,
            @NotNull final List<JvmType> roots) {
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(roots, "roots");
        final Map<String, ClassDesc> erasures = new HashMap<>();
        for (int index = 0; index < declared.size(); index++) {
            final TypeParameter parameter = Objects.requireNonNull(declared.get(index), "declared[" + index + "]");
            erasures.put(parameter.name(), parameter.erasure());
        }
        for (final TypeParameter parameter : declared) {
            if (parameter.classBound() != null) {
                requireConsistent(parameter.classBound(), erasures);
            }
            for (final ClassType interfaceBound : parameter.interfaceBounds()) {
                requireConsistent(interfaceBound, erasures);
            }
        }
        for (int index = 0; index < roots.size(); index++) {
            final JvmType root = Objects.requireNonNull(roots.get(index), "roots[" + index + "]");
            requireConsistent(root, erasures);
        }
    }

    /**
     * Requires formal type-parameter names to be unique.
     *
     * @param typeParameters the parameters in declaration order
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException for the first name repeated in declaration order
     */
    public static void requireDistinctTypeParameters(@NotNull final List<TypeParameter> typeParameters) {
        Objects.requireNonNull(typeParameters, "typeParameters");
        final Set<String> names = new HashSet<>();
        for (int index = 0; index < typeParameters.size(); index++) {
            final TypeParameter parameter = Objects.requireNonNull(
                    typeParameters.get(index), "typeParameters[" + index + "]");
            if (!names.add(parameter.name())) {
                throw new IllegalArgumentException("duplicate type parameter " + parameter.name());
            }
        }
    }

    /**
     * Requires type-variable class bounds not to form a cycle among locally declared parameters.
     *
     * <p>Each parameter contributes at most one edge, so the walk follows the bound graph without recursion. A bound
     * whose name belongs to an enclosing declaration has no local edge. The reported members are ordered by
     * declaration, rather than the point at which the walk enters the cycle.
     *
     * @param typeParameters the distinct parameters in declaration order
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if type-variable class bounds form a cycle
     */
    public static void requireAcyclicTypeVariableClassBounds(@NotNull final List<TypeParameter> typeParameters) {
        Objects.requireNonNull(typeParameters, "typeParameters");
        final Map<String, Integer> indices = new HashMap<>();
        for (int index = 0; index < typeParameters.size(); index++) {
            final TypeParameter parameter = Objects.requireNonNull(
                    typeParameters.get(index), "typeParameters[" + index + "]");
            indices.put(parameter.name(), index);
        }

        final int[] next = new int[typeParameters.size()];
        for (int index = 0; index < typeParameters.size(); index++) {
            final TypeParameter parameter = typeParameters.get(index);
            if (parameter.classBound() instanceof final TypeVariable variable) {
                final Integer target = indices.get(variable.name());
                if (target != null) {
                    next[index] = target + 1;
                }
            }
        }

        final int[] states = new int[typeParameters.size()];
        for (int start = 0; start < typeParameters.size(); start++) {
            if (states[start] != 0) {
                continue;
            }
            int current = start;
            while (current >= 0 && states[current] == 0) {
                states[current] = 1;
                current = next[current] - 1;
            }
            if (current >= 0 && states[current] == 1) {
                final boolean[] cycleMembers = new boolean[typeParameters.size()];
                int member = current;
                do {
                    cycleMembers[member] = true;
                    member = next[member] - 1;
                } while (member != current);
                final StringBuilder message = new StringBuilder("cyclic type-variable class bounds: ");
                boolean first = true;
                for (int index = 0; index < typeParameters.size(); index++) {
                    if (cycleMembers[index]) {
                        if (!first) {
                            message.append(", ");
                        }
                        message.append(typeParameters.get(index).name());
                        first = false;
                    }
                }
                throw new IllegalArgumentException(message.toString());
            }
            current = start;
            while (current >= 0 && states[current] == 1) {
                states[current] = 2;
                current = next[current] - 1;
            }
        }
    }

    /**
     * Walks one type tree iteratively in pre-order and checks known type-variable erasures.
     *
     * @param root the root type
     * @param declaredErasures locally declared names and their erasures
     * @throws IllegalArgumentException if a known variable occurrence has a different erasure
     */
    private static void requireConsistent(@NotNull final JvmType root,
            @NotNull final Map<String, ClassDesc> declaredErasures) {
        final ArrayDeque<Object> work = new ArrayDeque<>();
        work.push(root);
        while (!work.isEmpty()) {
            final Object item = work.pop();
            if (item instanceof final TypeVariable variable) {
                final ClassDesc declared = declaredErasures.get(variable.name());
                if (declared != null && !declared.equals(variable.erasure())) {
                    throw new IllegalArgumentException("type variable " + variable.name() + " has erasure "
                            + variable.erasure().descriptorString() + " but its type parameter erases to "
                            + declared.descriptorString());
                }
            } else if (item instanceof final ArrayType array) {
                work.push(array.component());
            } else if (item instanceof final ClassType classType) {
                for (int index = classType.arguments().size() - 1; index >= 0; index--) {
                    work.push(classType.arguments().get(index));
                }
                if (classType.outer() != null) {
                    work.push(classType.outer());
                }
            } else if (item instanceof final TypeArgument.Exact exact) {
                work.push(exact.type());
            } else if (item instanceof final TypeArgument.Wildcard wildcard && wildcard.bound() != null) {
                work.push(wildcard.bound());
            }
        }
    }
}
