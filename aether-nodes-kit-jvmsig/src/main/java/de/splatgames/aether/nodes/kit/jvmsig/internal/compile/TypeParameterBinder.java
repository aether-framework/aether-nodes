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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kit.jvmsig.KitJvmsigCodes;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeVariable;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SegmentSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeParamSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Binds formal type parameters in three phases: names, erasures, then complete bounds.
 *
 * <p>Direct erasure dependencies are followed iteratively. A cycle produces one diagnostic at its declaration-order
 * first member and uses {@code java/lang/Object} placeholders so later checks remain total.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypeParameterBinder {

    /**
     * Immutable compiler settings.
     */
    @NotNull
    private final CompilerSettings settings;

    /**
     * Per-call oracle memo.
     */
    @NotNull
    private final OracleMemo memo;

    /**
     * Diagnostic helper.
     */
    @NotNull
    private final Report report;

    /**
     * Enclosing class and type-parameter levels.
     */
    @NotNull
    private final EnclosingChain chain;

    /**
     * Cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Creates a binder for one declaration scope.
     *
     * @param settings compiler settings
     * @param memo per-call oracle memo
     * @param report diagnostic helper
     * @param chain enclosing levels
     * @param cancellation cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    public TypeParameterBinder(@NotNull final CompilerSettings settings,
            @NotNull final OracleMemo memo,
            @NotNull final Report report,
            @NotNull final EnclosingChain chain,
            @NotNull final Cancellation cancellation) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.memo = Objects.requireNonNull(memo, "memo");
        this.report = Objects.requireNonNull(report, "report");
        this.chain = Objects.requireNonNull(chain, "chain");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Resolves formal parameters in declaration order, omitting duplicate declarations after reporting them.
     *
     * @param syntax parsed formal parameters
     * @return immutable resolved parameters
     * @throws NullPointerException if {@code syntax} or an element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public List<TypeParameter> bind(@NotNull final List<TypeParamSyntax> syntax) {
        Objects.requireNonNull(syntax, "syntax");
        final List<TypeParamSyntax> unique = this.unique(syntax);
        if (unique.isEmpty()) {
            return List.of();
        }
        final int count = unique.size();
        final int[] edges = new int[count];
        Arrays.fill(edges, -1);
        final ClassDesc[] baseErasures = new ClassDesc[count];
        final List<TypeParameter> provisional = new ArrayList<>(count);
        for (final TypeParamSyntax parameter : unique) {
            provisional.add(TypeParameter.unbounded(parameter.name()));
        }
        final TypeResolver erasureResolver = this.resolver(provisional);
        for (int index = 0; index < count; index++) {
            if ((index & 255) == 0) {
                this.cancellation.checkCancelled();
            }
            final TypeParamSyntax parameter = unique.get(index);
            if (parameter.bounds().isEmpty()) {
                baseErasures[index] = ConstantDescs.CD_Object;
                continue;
            }
            final TypeSyntax first = parameter.bounds().getFirst();
            final int edge = directLocalReference(first, unique);
            if (edge >= 0) {
                edges[index] = edge;
                continue;
            }
            final JvmType bound = erasureResolver.resolve(first, 0);
            baseErasures[index] = bound == null || bound instanceof PrimitiveType || bound instanceof ArrayType
                    ? ConstantDescs.CD_Object : bound.erasure();
        }
        final boolean[] cyclic = new boolean[count];
        final ClassDesc[] erasures = this.followErasures(unique, edges, baseErasures, cyclic);
        final List<TypeParameter> placeholders = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            placeholders.add(new TypeParameter(unique.get(index).name(), ClassType.of(erasures[index]), List.of()));
        }
        final TypeResolver resolver = this.resolver(placeholders);
        final List<TypeParameter> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            this.cancellation.checkCancelled();
            final TypeParamSyntax parameter = unique.get(index);
            if (cyclic[index]) {
                result.add(TypeParameter.unbounded(parameter.name()));
            } else {
                result.add(this.bindBounds(parameter, resolver, erasures[index]));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Creates a type resolver whose highest-precedence frame is the supplied formal list.
     *
     * @param methodParameters current formal parameters
     * @return a new iterative resolver
     */
    @NotNull
    public TypeResolver resolver(@NotNull final List<TypeParameter> methodParameters) {
        final NameResolver names = new NameResolver(this.settings, this.memo, this.report,
                methodParameters, this.chain);
        return new TypeResolver(names, this.report, this.cancellation);
    }

    /**
     * Keeps first declarations and reports later duplicate names.
     *
     * @param syntax source parameters
     * @return unique declarations in source order
     */
    @NotNull
    private List<TypeParamSyntax> unique(@NotNull final List<TypeParamSyntax> syntax) {
        final Map<String, TypeParamSyntax> first = new LinkedHashMap<>();
        for (int index = 0; index < syntax.size(); index++) {
            final TypeParamSyntax parameter = Objects.requireNonNull(syntax.get(index), "syntax[" + index + "]");
            final TypeParamSyntax prior = first.putIfAbsent(parameter.name(), parameter);
            if (prior != null) {
                this.report.duplicateTypeParameter(parameter.name(), parameter.start(), nameEnd(parameter),
                        prior.start(), nameEnd(prior));
            }
        }
        return List.copyOf(first.values());
    }

    /**
     * Follows direct same-list erasure edges and reports each cycle once.
     *
     * @param syntax unique declarations
     * @param edges direct dependency indices or {@code -1}
     * @param base terminal erasures
     * @param cyclic output cycle-member flags
     * @return final erasures
     */
    @NotNull
    private ClassDesc[] followErasures(@NotNull final List<TypeParamSyntax> syntax,
            @NotNull final int[] edges,
            @NotNull final ClassDesc[] base,
            @NotNull final boolean[] cyclic) {
        final int count = syntax.size();
        final ClassDesc[] result = new ClassDesc[count];
        final int[] state = new int[count];
        for (int start = 0; start < count; start++) {
            if (state[start] == 2) {
                continue;
            }
            final List<Integer> path = new ArrayList<>();
            final Map<Integer, Integer> positions = new LinkedHashMap<>();
            int current = start;
            while (current >= 0 && state[current] != 2 && !positions.containsKey(current)) {
                positions.put(current, path.size());
                path.add(current);
                state[current] = 1;
                current = edges[current];
            }
            if (current >= 0 && positions.containsKey(current)) {
                final int cycleStart = positions.get(current);
                int firstIndex = Integer.MAX_VALUE;
                for (int index = cycleStart; index < path.size(); index++) {
                    firstIndex = Math.min(firstIndex, path.get(index));
                    cyclic[path.get(index)] = true;
                }
                final TypeParamSyntax first = syntax.get(firstIndex);
                final List<Integer> ranges = new ArrayList<>();
                for (int index = cycleStart; index < path.size(); index++) {
                    final int memberIndex = path.get(index);
                    if (memberIndex != firstIndex) {
                        final TypeParamSyntax member = syntax.get(memberIndex);
                        ranges.add(member.start());
                        ranges.add(nameEnd(member));
                    }
                }
                this.report.cyclicTypeParameter(first.name(), first.start(), nameEnd(first), ranges);
            }
            ClassDesc inherited = current >= 0 && result[current] != null ? result[current] : null;
            for (int index = path.size() - 1; index >= 0; index--) {
                final int member = path.get(index);
                if (cyclic[member]) {
                    result[member] = ConstantDescs.CD_Object;
                } else if (edges[member] < 0) {
                    result[member] = base[member] == null ? ConstantDescs.CD_Object : base[member];
                    inherited = result[member];
                } else {
                    result[member] = inherited == null ? ConstantDescs.CD_Object : inherited;
                    inherited = result[member];
                }
                state[member] = 2;
            }
        }
        return result;
    }

    /**
     * Resolves complete bounds and chooses JVM class-bound versus interface-bound positions.
     *
     * @param syntax one unique formal declaration
     * @param resolver resolver carrying final erasure placeholders
     * @param erasure precomputed erasure
     * @return a valid type-parameter model or an unbounded recovery value
     */
    @NotNull
    private TypeParameter bindBounds(@NotNull final TypeParamSyntax syntax,
            @NotNull final TypeResolver resolver,
            @NotNull final ClassDesc erasure) {
        if (syntax.bounds().isEmpty()) {
            return TypeParameter.unbounded(syntax.name());
        }
        JvmType classBound = null;
        final List<ClassType> interfaces = new ArrayList<>();
        boolean invalid = false;
        for (int index = 0; index < syntax.bounds().size(); index++) {
            final TypeSyntax boundSyntax = syntax.bounds().get(index);
            final JvmType bound = resolver.resolve(boundSyntax, 0);
            if (bound == null) {
                invalid = true;
                continue;
            }
            if (bound instanceof PrimitiveType || bound instanceof ArrayType) {
                this.report.emit(KitJvmsigCodes.INVALID_BOUND, boundSyntax.start(), boundSyntax.end(),
                        Arg.type("type", this.report.typeText(boundSyntax.start(), boundSyntax.end())));
                invalid = true;
                continue;
            }
            if (bound instanceof final TypeVariable variable) {
                if (index == 0) {
                    classBound = variable;
                    if (syntax.bounds().size() > 1) {
                        final TypeSyntax second = syntax.bounds().get(1);
                        this.report.emit(KitJvmsigCodes.TYPE_VARIABLE_BOUND_WITH_OTHERS,
                                second.start(), second.end());
                        invalid = true;
                        break;
                    }
                } else {
                    this.report.emit(KitJvmsigCodes.TYPE_VARIABLE_BOUND_WITH_OTHERS,
                            boundSyntax.start(), boundSyntax.end());
                    invalid = true;
                }
                continue;
            }
            final ClassType classType = (ClassType) bound;
            final ClassInfo info = boundSyntax instanceof final TypeSyntax.Named named
                    ? resolver.classInfo(named) : null;
            final ClassKind kind = info == null ? null : info.kind();
            if (index == 0) {
                if (kind == ClassKind.INTERFACE) {
                    interfaces.add(classType);
                } else {
                    classBound = classType;
                    if (kind == null) {
                        this.report.emit(KitJvmsigCodes.UNKNOWN_BOUND_KIND,
                                boundSyntax.start(), boundSyntax.end(),
                                Arg.type("type", this.report.typeText(boundSyntax.start(), boundSyntax.end())));
                    }
                }
            } else if (kind == ClassKind.CLASS) {
                this.report.emit(KitJvmsigCodes.CLASS_BOUND_NOT_FIRST,
                        boundSyntax.start(), boundSyntax.end(),
                        Arg.type("type", this.report.typeText(boundSyntax.start(), boundSyntax.end())));
                invalid = true;
            } else {
                interfaces.add(classType);
            }
        }
        if (invalid || (classBound == null && interfaces.isEmpty())) {
            return new TypeParameter(syntax.name(), ClassType.of(erasure), List.of());
        }
        return new TypeParameter(syntax.name(), classBound, interfaces);
    }

    /**
     * Detects a raw single-segment reference to another parameter of the same list.
     *
     * @param syntax first bound
     * @param parameters unique declarations
     * @return referenced index, or {@code -1}
     */
    private static int directLocalReference(@NotNull final TypeSyntax syntax,
            @NotNull final List<TypeParamSyntax> parameters) {
        if (!(syntax instanceof final TypeSyntax.Named named) || named.dimensions() != 0
                || named.segments().size() != 1) {
            return -1;
        }
        final SegmentSyntax segment = named.segments().getFirst();
        if (segment.arguments() != null) {
            return -1;
        }
        for (int index = 0; index < parameters.size(); index++) {
            if (parameters.get(index).name().equals(segment.name())) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Returns the identifier-only end of a formal declaration.
     *
     * @param parameter formal syntax
     * @return exclusive name end
     */
    private static int nameEnd(@NotNull final TypeParamSyntax parameter) {
        return parameter.start() + parameter.name().length();
    }
}
