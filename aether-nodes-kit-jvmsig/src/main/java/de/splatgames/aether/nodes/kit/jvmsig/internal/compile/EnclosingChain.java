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

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureContext;
import de.splatgames.aether.nodes.kit.jvmsig.internal.JvmNames;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeParameter;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Aligns declaring and enclosing class names with per-level type-parameter frames.
 *
 * <p>The chain is capped at 63 oracle transitions and stops on cycles. Extra context levels remain available with a
 * {@code null} class name so lexical type-parameter lookup is still deterministic. Header-scoped chains suppress member
 * lookup on level zero because a class's members are not in scope in its own header.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EnclosingChain {

    /**
     * Ordered declaring-to-enclosing levels.
     */
    @NotNull
    private final List<Level> levels;

    /**
     * Whether level zero is the class header currently being declared.
     */
    private final boolean headerScope;

    /**
     * Builds one bounded member-declaration enclosing chain.
     *
     * @param context signature compilation context
     * @param resolvedLevels resolved type parameters per context level
     * @param memo per-call oracle memo
     * @param syntaxStatic whether the parsed declaration writes {@code static}
     * @throws NullPointerException if an argument is {@code null}
     */
    public EnclosingChain(@NotNull final SignatureContext context,
            @NotNull final List<List<TypeParameter>> resolvedLevels,
            @NotNull final OracleMemo memo,
            final boolean syntaxStatic) {
        this(
                Objects.requireNonNull(context, "context"),
                context.declaringClass() == null ? null : JvmNames.internalName(context.declaringClass()),
                resolvedLevels,
                memo,
                syntaxStatic,
                false);
    }

    /**
     * Builds a class-header chain whose level zero is the class being declared.
     *
     * <p>The caller declares the class in {@code memo} before invoking this factory. Constructor-shape settings are
     * ignored. Level-zero reachability depends only on whether the header is static.
     *
     * @param context class-header context
     * @param declared declared internal name, or {@code null} for an anonymous header
     * @param resolvedLevels resolved context levels with an empty level zero
     * @param memo per-call oracle memo containing declared-class metadata
     * @param staticHeader whether the declaration is static or an interface
     * @return a new header-scoped chain
     * @throws NullPointerException if {@code context}, {@code resolvedLevels}, or {@code memo} is {@code null}
     */
    @NotNull
    public static EnclosingChain forClassHeader(@NotNull final SignatureContext context,
            @Nullable final String declared,
            @NotNull final List<List<TypeParameter>> resolvedLevels,
            @NotNull final OracleMemo memo,
            final boolean staticHeader) {
        return new EnclosingChain(context, declared, resolvedLevels, memo, staticHeader, true);
    }

    /**
     * Builds one aligned chain from an explicit level-zero internal name.
     *
     * @param context signature context
     * @param declaringInternalName explicit level-zero name, or {@code null}
     * @param resolvedLevels aligned parameter frames
     * @param memo per-call oracle memo
     * @param syntaxStatic whether implicit enclosing-instance qualification is suppressed
     * @param headerScope whether level zero is a class header
     * @throws NullPointerException if {@code context}, {@code resolvedLevels}, or {@code memo} is {@code null}
     */
    private EnclosingChain(@NotNull final SignatureContext context,
            @Nullable final String declaringInternalName,
            @NotNull final List<List<TypeParameter>> resolvedLevels,
            @NotNull final OracleMemo memo,
            final boolean syntaxStatic,
            final boolean headerScope) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(resolvedLevels, "resolvedLevels");
        Objects.requireNonNull(memo, "memo");
        final List<String> names = new ArrayList<>();
        final List<ClassInfo> information = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        String current = declaringInternalName;
        int transitions = 0;
        if (headerScope && current == null) {
            names.add(null);
            information.add(null);
            current = context.outerClass() == null ? null : JvmNames.internalName(context.outerClass());
            transitions++;
        }
        while (current != null && transitions < 63) {
            if (!seen.add(current)) {
                break;
            }
            final ClassInfo info = memo.lookup(current);
            names.add(current);
            information.add(info);
            String outer = null;
            if (info.status() == LookupStatus.PRESENT
                    && (info.nestKind() == NestKind.STATIC_MEMBER
                    || info.nestKind() == NestKind.INNER_MEMBER
                    || info.nestKind() == NestKind.LOCAL_OR_ANONYMOUS)) {
                outer = info.outerInternalName();
            }
            if (outer == null && transitions == 0 && context.outerClass() != null) {
                outer = JvmNames.internalName(context.outerClass());
            }
            current = outer;
            transitions++;
        }
        final int count = Math.max(names.size(), resolvedLevels.size());
        final List<Level> built = new ArrayList<>(count);
        boolean reachable = headerScope ? !syntaxStatic : !context.staticMember() && !syntaxStatic;
        for (int index = 0; index < count; index++) {
            final String name = index < names.size() ? names.get(index) : null;
            final ClassInfo info = index < information.size() ? information.get(index) : null;
            final boolean inner = (!headerScope && index == 0
                    && context.constructorShape() == ConstructorShape.INNER)
                    || (info != null && info.nestKind() == NestKind.INNER_MEMBER);
            final List<TypeParameter> parameters = index < resolvedLevels.size()
                    ? List.copyOf(resolvedLevels.get(index)) : List.of();
            built.add(new Level(name, info, parameters, inner, reachable));
            reachable = reachable && inner;
        }
        this.levels = List.copyOf(built);
        this.headerScope = headerScope;
    }

    /**
     * Stores an already validated lexical suffix.
     *
     * @param levels retained declaring-to-enclosing levels
     * @param headerScope whether level zero excludes member lookup
     */
    private EnclosingChain(@NotNull final List<Level> levels, final boolean headerScope) {
        this.levels = List.copyOf(levels);
        this.headerScope = headerScope;
    }

    /**
     * Returns levels in declaring-to-enclosing order.
     *
     * @return an unmodifiable list
     */
    @NotNull
    public @Unmodifiable List<Level> levels() {
        return this.levels;
    }

    /**
     * Reports whether level zero is a class's own header scope.
     *
     * @return whether member lookup is suppressed on level zero
     */
    public boolean headerScope() {
        return this.headerScope;
    }

    /**
     * Returns the lexical suffix beginning with one context level.
     *
     * <p>A textual class type-parameter section is itself a header scope. It may see its class name, already declared
     * parameters, and enclosing levels, but not member types declared inside that same class.
     *
     * @param firstLevel zero-based first retained level
     * @return a header-scoped chain whose level zero is the requested lexical level
     * @throws IllegalArgumentException if {@code firstLevel} is outside the available range
     */
    @NotNull
    public EnclosingChain fromLevel(final int firstLevel) {
        if (firstLevel < 0 || firstLevel >= this.levels.size()) {
            throw new IllegalArgumentException("invalid enclosing-chain level: " + firstLevel);
        }
        return new EnclosingChain(this.levels.subList(firstLevel, this.levels.size()), true);
    }

    /**
     * Describes one aligned class and lexical type-parameter level.
     *
     * @param internalName class internal name, or {@code null} beyond known enclosing metadata
     * @param info oracle answer for the class, or {@code null}
     * @param typeParameters resolved formal parameters for the level
     * @param inner whether the level is a non-static member class
     * @param reachableWithInstance whether implicit member qualification may use an enclosing instance
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Level(@Nullable String internalName,
            @Nullable ClassInfo info,
            @NotNull @Unmodifiable List<TypeParameter> typeParameters,
            boolean inner,
            boolean reachableWithInstance) {

        /**
         * Copies the type-parameter list.
         *
         * @throws NullPointerException if {@code typeParameters} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Level {
            typeParameters = List.copyOf(Objects.requireNonNull(typeParameters, "typeParameters"));
        }
    }
}
