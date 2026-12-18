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
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import de.splatgames.aether.nodes.kit.jvmsig.model.TypeArgument;
import de.splatgames.aether.nodes.kit.jvmsig.model.WildcardKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SegmentSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureLexer;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeArgSyntax;
import de.splatgames.aether.nodes.kit.jvmsig.syntax.TypeSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Converts nested type syntax to JVM models with an explicit post-order work stack.
 *
 * <p>Cancellation is checked every 256 processed frames. The algorithm uses heap space proportional to syntax size and
 * never consumes Java call-stack depth for input nesting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
@SuppressWarnings("IdentityHashMapUsage")
public final class TypeResolver {

    /**
     * Name-resolution phase shared by all types in one declaration.
     */
    @NotNull
    private final NameResolver names;

    /**
     * Diagnostic helper.
     */
    @NotNull
    private final Report report;

    /**
     * Cancellation token checked at bounded intervals.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Resolved type values keyed by syntax-node identity.
     */
    @NotNull
    private final Map<TypeSyntax, Resolved> resolved = new IdentityHashMap<>();

    /**
     * Final class metadata keyed by named syntax identity.
     */
    @NotNull
    private final Map<TypeSyntax.Named, ClassInfo> classInformation = new IdentityHashMap<>();

    /**
     * Creates one iterative resolver.
     *
     * @param names name resolver
     * @param report diagnostic helper
     * @param cancellation cancellation token
     * @throws NullPointerException if an argument is {@code null}
     */
    public TypeResolver(@NotNull final NameResolver names,
            @NotNull final Report report,
            @NotNull final Cancellation cancellation) {
        this.names = Objects.requireNonNull(names, "names");
        this.report = Objects.requireNonNull(report, "report");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Resolves one type and applies additional declarator or varargs dimensions.
     *
     * @param syntax root syntax
     * @param additionalDimensions dimensions outside the type syntax
     * @return resolved JVM type, or {@code null} after a diagnostic failure
     * @throws NullPointerException if {@code syntax} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    public JvmType resolve(@NotNull final TypeSyntax syntax, final int additionalDimensions) {
        Objects.requireNonNull(syntax, "syntax");
        if (additionalDimensions < 0 || (long) syntax.dimensions() + additionalDimensions > 255L) {
            this.report.emit(KitJvmsigCodes.TOO_MANY_DIMENSIONS, syntax.start(), syntax.end(),
                    Arg.count("count", (long) syntax.dimensions() + additionalDimensions,
                            "dimension", "dimensions"));
            return null;
        }
        this.resolveTree(syntax);
        final Resolved result = this.resolved.get(syntax);
        if (result == null || result.type() == null) {
            return null;
        }
        if (result.type() == PrimitiveType.VOID && additionalDimensions > 0) {
            this.report.emit(KitJvmsigCodes.VOID_NOT_RETURN_TYPE, syntax.start(), syntax.end(),
                    Arg.keyword("keyword", "void"));
            return null;
        }
        return additionalDimensions == 0
                ? result.type() : ArrayType.of(result.type(), additionalDimensions);
    }

    /**
     * Returns final class metadata recorded while resolving a named type.
     *
     * @param syntax named syntax already passed to {@link #resolve(TypeSyntax, int)}
     * @return final segment metadata, or {@code null} for failure or a type variable
     * @throws NullPointerException if {@code syntax} is {@code null}
     */
    @Nullable
    public ClassInfo classInfo(@NotNull final TypeSyntax.Named syntax) {
        return this.classInformation.get(Objects.requireNonNull(syntax, "syntax"));
    }

    /**
     * Performs iterative post-order assembly for one syntax subtree.
     *
     * @param root root syntax
     */
    private void resolveTree(@NotNull final TypeSyntax root) {
        if (this.resolved.containsKey(root)) {
            return;
        }
        final Deque<Frame> work = new ArrayDeque<>();
        work.push(new Frame(root, false));
        int processed = 0;
        while (!work.isEmpty()) {
            if ((processed++ & 255) == 0) {
                this.cancellation.checkCancelled();
            }
            final Frame frame = work.pop();
            if (this.resolved.containsKey(frame.syntax())) {
                continue;
            }
            if (!frame.expanded()) {
                work.push(new Frame(frame.syntax(), true));
                this.pushChildren(frame.syntax(), work);
            } else {
                this.assemble(frame.syntax());
            }
        }
    }

    /**
     * Pushes nested argument and wildcard-bound types in reverse source order.
     *
     * @param syntax parent syntax
     * @param work explicit stack
     */
    private void pushChildren(@NotNull final TypeSyntax syntax, @NotNull final Deque<Frame> work) {
        if (!(syntax instanceof final TypeSyntax.Named named)) {
            return;
        }
        final List<SegmentSyntax> segments = named.segments();
        for (int segmentIndex = segments.size() - 1; segmentIndex >= 0; segmentIndex--) {
            final List<TypeArgSyntax> arguments = segments.get(segmentIndex).arguments();
            if (arguments == null) {
                continue;
            }
            for (int argumentIndex = arguments.size() - 1; argumentIndex >= 0; argumentIndex--) {
                final TypeSyntax child = childType(arguments.get(argumentIndex));
                if (child != null && !this.resolved.containsKey(child)) {
                    work.push(new Frame(child, false));
                }
            }
        }
    }

    /**
     * Returns the nested type carried by one argument.
     *
     * @param argument argument syntax
     * @return exact type or wildcard bound, or {@code null}
     */
    @Nullable
    private static TypeSyntax childType(@NotNull final TypeArgSyntax argument) {
        return switch (argument) {
            case final TypeArgSyntax.Type exact -> exact.type();
            case final TypeArgSyntax.Wildcard wildcard -> wildcard.bound();
        };
    }

    /**
     * Assembles one syntax node after all nested argument types are available.
     *
     * @param syntax syntax node
     */
    private void assemble(@NotNull final TypeSyntax syntax) {
        switch (syntax) {
            case final TypeSyntax.Missing missing -> {
                if (!this.report.hasErrors()) {
                    this.report.unresolved("<missing>", missing.start(), missing.end(), List.of());
                }
                this.resolved.put(missing, Resolved.failure());
            }
            case final TypeSyntax.Primitive primitive -> this.assemblePrimitive(primitive);
            case final TypeSyntax.Named named -> this.assembleNamed(named);
        }
    }

    /**
     * Assembles a primitive and its direct dimensions.
     *
     * @param syntax primitive syntax
     */
    private void assemblePrimitive(@NotNull final TypeSyntax.Primitive syntax) {
        if (syntax.type() == PrimitiveType.VOID && syntax.dimensions() > 0) {
            this.report.emit(KitJvmsigCodes.VOID_NOT_RETURN_TYPE, syntax.start(), syntax.end(),
                    Arg.keyword("keyword", "void"));
            this.resolved.put(syntax, Resolved.failure());
            return;
        }
        final JvmType type = syntax.dimensions() == 0
                ? syntax.type() : ArrayType.of(syntax.type(), syntax.dimensions());
        this.resolved.put(syntax, new Resolved(type));
    }

    /**
     * Assembles resolved arguments and invokes named-type resolution.
     *
     * @param syntax named syntax
     */
    private void assembleNamed(@NotNull final TypeSyntax.Named syntax) {
        final Map<SegmentSyntax, List<TypeArgument>> argumentMap = new IdentityHashMap<>();
        boolean failed = false;
        for (final SegmentSyntax segment : syntax.segments()) {
            if (!SignatureLexer.isIdentifier(segment.name())) {
                if (!this.report.hasErrors()) {
                    this.report.unresolved(segment.name(), segment.start(),
                            segment.start() + segment.name().length(), List.of());
                }
                failed = true;
                continue;
            }
            final List<TypeArgSyntax> arguments = segment.arguments();
            if (arguments == null) {
                continue;
            }
            final java.util.ArrayList<TypeArgument> assembled = new java.util.ArrayList<>();
            for (final TypeArgSyntax argument : arguments) {
                final TypeArgument resolvedArgument = this.assembleArgument(argument);
                if (resolvedArgument == null) {
                    failed = true;
                } else {
                    assembled.add(resolvedArgument);
                }
            }
            argumentMap.put(segment, List.copyOf(assembled));
        }
        if (failed) {
            this.resolved.put(syntax, Resolved.failure());
            return;
        }
        final NameResolver.Resolution resolution = this.names.resolve(syntax, argumentMap);
        JvmType type = resolution.type();
        if (type != null && syntax.dimensions() > 0) {
            type = ArrayType.of(type, syntax.dimensions());
        }
        this.resolved.put(syntax, new Resolved(type));
        if (resolution.classInfo() != null) {
            this.classInformation.put(syntax, resolution.classInfo());
        }
    }

    /**
     * Converts one source type argument after its nested type was resolved.
     *
     * @param syntax argument syntax
     * @return model argument, or {@code null} after failure
     */
    @Nullable
    private TypeArgument assembleArgument(@NotNull final TypeArgSyntax syntax) {
        if (syntax instanceof final TypeArgSyntax.Wildcard wildcard
                && wildcard.kind() == WildcardKind.UNBOUNDED) {
            return TypeArgument.unbounded();
        }
        final TypeSyntax child = childType(syntax);
        final Resolved childResult = child == null ? null : this.resolved.get(child);
        final JvmType type = childResult == null ? null : childResult.type();
        if (type == null) {
            return null;
        }
        if (type instanceof PrimitiveType) {
            this.report.emit(KitJvmsigCodes.PRIMITIVE_TYPE_ARGUMENT, syntax.start(), syntax.end(),
                    Arg.type("type", this.report.typeText(syntax.start(), syntax.end())));
            return null;
        }
        return switch (syntax) {
            case final TypeArgSyntax.Type _ -> TypeArgument.exact(type);
            case final TypeArgSyntax.Wildcard wildcard -> switch (wildcard.kind()) {
                case UNBOUNDED -> TypeArgument.unbounded();
                case EXTENDS -> TypeArgument.extendsBound(type);
                case SUPER -> TypeArgument.superBound(type);
            };
        };
    }

    /**
     * Holds one explicit work-stack entry.
     *
     * @param syntax syntax node
     * @param expanded whether children have already been pushed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Frame(@NotNull TypeSyntax syntax, boolean expanded) {

        /**
         * Validates the syntax reference.
         *
         * @throws NullPointerException if {@code syntax} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Frame {
            Objects.requireNonNull(syntax, "syntax");
        }
    }

    /**
     * Wraps a nullable result so identity maps can distinguish failure from absence.
     *
     * @param type resolved type or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Resolved(@Nullable JvmType type) {

        /**
         * Creates a failure marker.
         *
         * @return a new null-valued marker
         */
        @NotNull
        private static Resolved failure() {
            return new Resolved(null);
        }
    }
}
