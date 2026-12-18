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

package de.splatgames.aether.nodes.jvm.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.lang.classfile.ClassHierarchyResolver;
import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Builds one ordered, cached hierarchy-resolver chain for a single emission.
 *
 * <p>Declared types are queried first, followed by user resolvers in registration order, the resource-parsing fallback,
 * and a terminal recorder. User failures are retained before being rethrown because the JDK verifier may convert the
 * thrown value into a {@code VerifyError}; the emitter can then restore the caller's original exception boundary. A
 * fallback runtime failure becomes a miss and is retained with its type for diagnostic context. Every answered
 * superclass edge is retained while the call runs. An answer that closes an observed superclass cycle is rejected
 * before the class-file API can enter its unbounded common-ancestor walk.
 *
 * <p>Instances are mutable and confined to one emission call. The exposed resolver owns one non-thread-safe cache that
 * is never shared between calls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ResolverChain {

    /**
     * Resolver over declarations captured by an immutable emitter.
     */
    @NotNull
    private final ClassHierarchyResolver declarations;

    /**
     * User resolvers in configured call order.
     */
    @NotNull
    private final @Unmodifiable List<ClassHierarchyResolver> userResolvers;

    /**
     * Resource-parsing fallback resolver.
     */
    @NotNull
    private final ClassHierarchyResolver fallback;

    /**
     * Cached composite resolver exposed to one {@code ClassFile} instance.
     */
    @NotNull
    private final ClassHierarchyResolver resolver;

    /**
     * Types whose successful or missing lookup result is cached.
     */
    @NotNull
    private final Set<ClassDesc> cachedTypes = new LinkedHashSet<>();

    /**
     * Non-null hierarchy answers indexed by their requested type.
     */
    @NotNull
    private final Map<ClassDesc, ClassHierarchyResolver.ClassHierarchyInfo> cachedAnswers = new LinkedHashMap<>();

    /**
     * Fallback failures paired with cached missing lookups.
     */
    @NotNull
    private final Map<ClassDesc, FallbackFailure> cachedFallbackFailures = new LinkedHashMap<>();

    /**
     * Answered type owners indexed by their structural hierarchy information.
     */
    @NotNull
    private final Map<ClassHierarchyResolver.ClassHierarchyInfo, List<ClassDesc>> answerOwners = new LinkedHashMap<>();

    /**
     * Requested nominal types indexed by the hierarchy information that names them as a superclass.
     */
    @NotNull
    private final Map<ClassHierarchyResolver.ClassHierarchyInfo, ClassDesc> knownTypes = new LinkedHashMap<>();

    /**
     * Observed direct superclass edges, which remain acyclic by construction.
     */
    @NotNull
    private final Map<ClassDesc, ClassDesc> observedSuperclasses = new LinkedHashMap<>();

    /**
     * Last type that reached the terminal missing resolver.
     */
    @Nullable
    private ClassDesc unresolvedType;

    /**
     * First exception or error thrown by a user resolver.
     */
    @Nullable
    private Throwable userFailure;

    /**
     * Most recent runtime failure from the fallback, paired with its lookup type.
     */
    @Nullable
    private FallbackFailure fallbackFailure;

    /**
     * Creates the ordered chain and its per-emission cache.
     *
     * @param declarations resolver over declared generated hierarchies
     * @param userResolvers user resolvers in call order
     * @param fallback resource-parsing fallback resolver
     * @throws NullPointerException if an argument or user resolver is {@code null}
     */
    public ResolverChain(@NotNull final ClassHierarchyResolver declarations,
                         @NotNull final List<ClassHierarchyResolver> userResolvers,
                         @NotNull final ClassHierarchyResolver fallback) {
        this.declarations = Objects.requireNonNull(declarations, "declarations");
        this.userResolvers = List.copyOf(Objects.requireNonNull(userResolvers, "userResolvers"));
        this.fallback = Objects.requireNonNull(fallback, "fallback");
        this.resolver = this::cachedResolve;
    }

    /**
     * Returns the cached composite resolver for the current emission.
     *
     * @return a resolver whose cache is local to this chain
     */
    @NotNull
    public ClassHierarchyResolver resolver() {
        return this.resolver;
    }

    /**
     * Returns the last type that no configured resolver could answer.
     *
     * @return the unresolved descriptor, or {@code null} when every observed lookup succeeded
     */
    @Nullable
    public ClassDesc unresolvedType() {
        return this.unresolvedType;
    }

    /**
     * Returns fallback failure context for the most recent throwing fallback lookup.
     *
     * @return the paired lookup failure, or {@code null} when the fallback has not thrown
     */
    @Nullable
    public FallbackFailure fallbackFailure() {
        return this.fallbackFailure;
    }

    /**
     * Clears unresolved and fallback observations before a distinct verification pass.
     *
     * <p>The first user failure is deliberately retained until it is rethrown.
     */
    public void clearLookupObservations() {
        this.unresolvedType = null;
        this.fallbackFailure = null;
    }

    /**
     * Rethrows the first user-resolver failure with its original identity and type.
     *
     * @throws RuntimeException if a user resolver threw that runtime exception
     * @throws Error if a user resolver threw that error
     */
    public void rethrowUserFailure() {
        final Throwable failure = this.userFailure;
        if (failure instanceof RuntimeException exception) {
            throw exception;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    /**
     * Returns a cached hierarchy answer while restoring observations for a cached miss.
     *
     * @param type the requested nominal type
     * @return hierarchy information, or {@code null} after recording a miss
     * @throws IllegalArgumentException if an observed answer closes a superclass cycle
     */
    @Nullable
    private ClassHierarchyResolver.ClassHierarchyInfo cachedResolve(@NotNull final ClassDesc type) {
        if (this.cachedTypes.contains(type)) {
            final ClassHierarchyResolver.ClassHierarchyInfo cached = this.cachedAnswers.get(type);
            if (cached == null) {
                this.unresolvedType = type;
                this.fallbackFailure = this.cachedFallbackFailures.get(type);
            }
            return cached;
        }
        final ClassHierarchyResolver.ClassHierarchyInfo information = this.resolve(type);
        this.cachedTypes.add(type);
        if (information != null) {
            this.cachedAnswers.put(type, information);
        }
        return information;
    }

    /**
     * Resolves one type through declarations, users, fallback and terminal recording.
     *
     * @param type the requested nominal type
     * @return hierarchy information, or {@code null} after recording a miss
     * @throws IllegalArgumentException if an observed answer closes a superclass cycle
     */
    @Nullable
    private ClassHierarchyResolver.ClassHierarchyInfo resolve(@NotNull final ClassDesc type) {
        ClassHierarchyResolver.ClassHierarchyInfo information = this.declarations.getClassInfo(type);
        if (information != null) {
            return this.rememberAnswer(type, information);
        }
        for (final ClassHierarchyResolver userResolver : this.userResolvers) {
            try {
                information = userResolver.getClassInfo(type);
            } catch (final RuntimeException | Error failure) {
                if (this.userFailure == null) {
                    this.userFailure = failure;
                }
                throw failure;
            }
            if (information != null) {
                return this.rememberAnswer(type, information);
            }
        }
        try {
            information = this.fallback.getClassInfo(type);
        } catch (final RuntimeException failure) {
            this.fallbackFailure = new FallbackFailure(type, failure);
            this.cachedFallbackFailures.put(type, this.fallbackFailure);
            information = null;
        }
        if (information != null) {
            return this.rememberAnswer(type, information);
        }
        this.unresolvedType = type;
        return null;
    }

    /**
     * Records one answered type and rejects newly completed superclass cycles.
     *
     * @param type requested nominal type
     * @param information resolved hierarchy information
     * @return the supplied information
     * @throws IllegalArgumentException if the answer closes an observed superclass cycle
     */
    @NotNull
    private ClassHierarchyResolver.ClassHierarchyInfo rememberAnswer(@NotNull final ClassDesc type,
            @NotNull final ClassHierarchyResolver.ClassHierarchyInfo information) {
        final ClassHierarchyResolver.ClassHierarchyInfo typeInformation =
                ClassHierarchyResolver.ClassHierarchyInfo.ofClass(type);
        if (this.knownTypes.putIfAbsent(typeInformation, type) == null) {
            final List<ClassDesc> owners = this.answerOwners.get(typeInformation);
            if (owners != null) {
                for (final ClassDesc owner : owners) {
                    this.rememberSuperclass(owner, type);
                }
            }
        }
        this.answerOwners.computeIfAbsent(information, ignored -> new ArrayList<>()).add(type);
        final ClassDesc superclass = this.knownTypes.get(information);
        if (superclass != null) {
            this.rememberSuperclass(type, superclass);
        }
        return information;
    }

    /**
     * Records one direct superclass edge after proving it does not form a cycle.
     *
     * @param type observed class type
     * @param superclass observed direct superclass
     * @throws IllegalArgumentException if the edge closes a superclass cycle
     */
    private void rememberSuperclass(@NotNull final ClassDesc type, @NotNull final ClassDesc superclass) {
        if (this.observedSuperclasses.containsKey(type)) {
            return;
        }
        if (this.formsSuperclassCycle(type, superclass)) {
            throw new IllegalArgumentException(
                    "cyclic superclass hierarchy: " + type.displayName() + " -> " + superclass.displayName());
        }
        this.observedSuperclasses.put(type, superclass);
    }

    /**
     * Tests whether adding one direct superclass edge reaches its source through recorded edges.
     *
     * @param type proposed class type
     * @param superclass proposed direct superclass
     * @return {@code true} if adding the edge would form a cycle
     */
    private boolean formsSuperclassCycle(@NotNull final ClassDesc type, @NotNull final ClassDesc superclass) {
        ClassDesc current = superclass;
        for (int remaining = this.observedSuperclasses.size() + 1; remaining > 0; remaining--) {
            if (current.equals(type)) {
                return true;
            }
            current = this.observedSuperclasses.get(current);
            if (current == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * Retains a resource-parsing fallback failure with the descriptor it was reading.
     *
     * @param type the requested class-or-interface descriptor
     * @param failure the fallback runtime exception converted to a miss
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record FallbackFailure(@NotNull ClassDesc type, @NotNull RuntimeException failure) {

        /**
         * Rejects null failure context.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FallbackFailure {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(failure, "failure");
        }
    }
}
