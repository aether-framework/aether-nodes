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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Collection;
import java.util.Objects;

/**
 * Looks up the class metadata required to resolve JVM signatures.
 *
 * <p>An oracle describes a particular world of classes. Every answer repeats the requested internal name and uses
 * {@link LookupStatus#ABSENT} rather than an exception when an authoritative source has no such class. An unknown
 * answer means that the oracle has no authoritative claim or could not describe an existing class. Implementations do
 * not initialize classes and have no externally visible side effects.
 *
 * <h2>Usage</h2>
 * <p>Fixed project metadata can be composed with the running JDK and wrapped in a bounded cache:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=oracleComposition :
 * final ClassInfo inner = ClassInfo.present("com/example/Outer$Inner", ClassKind.CLASS)
 *         .nestKind(NestKind.INNER_MEMBER)
 *         .outerInternalName("com/example/Outer")
 *         .build();
 * final ClassOracle oracle = ClassOracle.caching(
 *         ClassOracle.of(List.of(inner)).orElse(ClassOracle.platform()), 4_096);
 * // oracle.lookup("com/example/Outer$Inner").nestKind() -> NestKind.INNER_MEMBER
 * // oracle.lookup("java/util/Map$Entry").kind()         -> ClassKind.INTERFACE
 * // oracle.lookup("com/example/Missing").status()       -> LookupStatus.ABSENT
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Implementation contract</h2>
 * <p>The answer is never {@code null}, and its {@link ClassInfo#internalName()} equals the argument exactly. An
 * implementation may reject a malformed internal name with {@link IllegalArgumentException}; all built-in oracles do.
 * Exceptions raised by user implementations propagate unchanged through built-in combinators.
 *
 * <h2>Thread safety</h2>
 * <p>Implementations must be thread-safe, deterministic for their lifetime, and side-effect free. Every built-in
 * implementation satisfies that contract. A caching oracle may invoke its delegate more than once during racing
 * lookups, so the delegate contract is required even when a cache is present.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassInfo
 * @see ClassBytesSource
 */
@FunctionalInterface
public interface ClassOracle {

    /**
     * Looks up one class by its slash-separated JVM internal name.
     *
     * @param internalName the internal name to describe
     * @return a non-null answer whose internal name equals {@code internalName}
     * @throws NullPointerException if {@code internalName} is {@code null}
     * @throws IllegalArgumentException if a built-in oracle receives a malformed internal name
     * @throws RuntimeException if a user implementation or its backing source fails
     */
    @NotNull
    ClassInfo lookup(@NotNull final String internalName);

    /**
     * Returns the shared oracle that has no knowledge of any class.
     *
     * <p>Every valid name receives an {@link LookupStatus#UNKNOWN} answer. Consequently this oracle is not a neutral
     * element of {@link #orElse(ClassOracle)}: a chain containing it cannot answer
     * {@link LookupStatus#ABSENT} unless an earlier component finds a present class.
     *
     * @return the identity-comparable shared oracle
     */
    @Contract(pure = true)
    @NotNull
    static ClassOracle none() {
        return NoneOracle.INSTANCE;
    }

    /**
     * Returns the shared, bounded oracle for classes visible to the JDK platform class loader.
     *
     * <p>The platform loader sees boot and platform classes but not ordinary application classes on the class path.
     * Classes may be loaded but are never initialized. Positive and negative answers are cached for up to 4,096
     * distinct names; names beyond that bound are looked up without being retained. Answers are deterministic for one
     * runtime image but can differ across JDK versions and custom runtime images.
     *
     * @return the identity-comparable shared platform oracle
     */
    @Contract(pure = true)
    @NotNull
    static ClassOracle platform() {
        return LoaderOracle.PLATFORM;
    }

    /**
     * Creates an uncached oracle backed by an explicit class loader.
     *
     * <p>A lookup can load the requested class through the loader but never initializes it. A
     * {@link ClassNotFoundException} becomes {@link LookupStatus#ABSENT}; any other {@link LinkageError} becomes
     * {@link LookupStatus#UNKNOWN}. Exceptions thrown directly by the loader propagate unchanged. Callers that repeat
     * lookups normally wrap the result with {@code ClassOracle.caching(ClassOracle.classLoader(loader), 4_096)}.
     *
     * @param loader the explicit loader that defines the oracle's class world
     * @return a new uncached loader oracle
     * @throws NullPointerException if {@code loader} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static ClassOracle classLoader(@NotNull final ClassLoader loader) {
        return new LoaderOracle(Objects.requireNonNull(loader, "loader"), false);
    }

    /**
     * Creates an authoritative oracle over fixed class information.
     *
     * <p>The input is copied defensively. A stored value is returned unchanged, including an absent or unknown value;
     * every name outside the set receives a newly created absent answer. Input iteration order does not affect any
     * answer. An empty collection is legal and is authoritative for an empty class world.
     *
     * @param classes the class information keyed by each value's internal name
     * @return a new fixed oracle
     * @throws NullPointerException if {@code classes} or an element is {@code null}
     * @throws IllegalArgumentException if two elements have the same internal name
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static ClassOracle of(@NotNull final Collection<ClassInfo> classes) {
        return new FixedOracle(Objects.requireNonNull(classes, "classes"));
    }

    /**
     * Creates a reflection-free oracle that reads class-file bytes.
     *
     * <p>The oracle never loads or initializes a class. A {@code null} byte array means absent. Malformed, truncated,
     * too-new, mismatched, or structurally inconsistent bytes whose metadata cannot be represented by {@link ClassInfo}
     * mean unknown rather than throwing. A present class is described from its access flags, nesting attributes,
     * enclosing method, and generic signature. One lookup performs work linear in the supplied class file. An exception
     * thrown by {@code source} propagates unchanged.
     *
     * @param source the thread-safe source of class-file bytes
     * @return a new class-file oracle
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    static ClassOracle fromClassBytes(@NotNull final ClassBytesSource source) {
        return new ClassBytesOracle(Objects.requireNonNull(source, "source"));
    }

    /**
     * Creates a bounded memoizing oracle.
     *
     * <p>Entries are never evicted. Once the cache reaches the configured size, later distinct names continue to call
     * the delegate and are not retained. Racing lookups may invoke the delegate more than once and can exceed the
     * nominal bound by a small number of entries; deterministic delegate answers keep the observable result unchanged.
     * A delegate answer that is {@code null} or names another class is rejected as a broken SPI contract.
     *
     * @param oracle the deterministic delegate to memoize
     * @param maxEntries the entry bound, from 1 through 1,000,000
     * @return a new caching oracle
     * @throws NullPointerException if {@code oracle} is {@code null}
     * @throws IllegalArgumentException if {@code maxEntries} is outside {@code [1, 1000000]}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    static ClassOracle caching(@NotNull final ClassOracle oracle,
            @Range(from = 1, to = 1_000_000) final int maxEntries) {
        return new CachingOracle(Objects.requireNonNull(oracle, "oracle"), maxEntries);
    }

    /**
     * Creates an ordered chain that retains the most informative answer.
     *
     * <p>Components are consulted from left to right. The first present answer wins. If none is present, the result is
     * unknown when any component answered unknown, and absent only when every component claimed absence. The operation
     * is associative; unknown does not stop the search. A {@code null} or wrong-name component answer is rejected as a
     * broken SPI contract, while component exceptions propagate unchanged.
     *
     * <p>Chains are flattened into an immutable list and lookup is linear in component count. Building a chain of
     * {@code n} oracles one at a time from the left copies {@code O(n^2)} references during construction, but lookups
     * never recurse.
     *
     * @param next the oracle consulted after all components of the receiver
     * @return a new flattened chain
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    default ClassOracle orElse(@NotNull final ClassOracle next) {
        return ChainedOracle.combine(this, Objects.requireNonNull(next, "next"));
    }
}
