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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns an isolated, append-only namespace of interned {@link SyntaxKind} values.
 *
 * <h2>Registration</h2>
 * Direct registration adds one name and specification. Enum registration snapshots every declaration before
 * acquiring the writer lock, validates the complete group, and then publishes all constants atomically in ordinal
 * order. Repeating registration of the same enum and namespace returns the same {@link EnumKinds} binding. Different
 * enum classes may
 * share a namespace when their names do not collide.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pluginKinds :
 * final KindRegistry registry = KindRegistry.create();
 * final EnumKinds<CalcKind> base = registry.register("calc", CalcKind.class);
 * final SyntaxKind power = registry.register("calc.power", "STAR_STAR", KindSpec.fixed("**"));
 * final Vocabulary vocabulary = base.vocabulary()
 *         .toBuilder()
 *         .include(KindSet.of(power))
 *         .build();
 * final List<String> punctuation = new ArrayList<>();
 * for (final SyntaxKind kind : vocabulary.punctuation()) {
 *     punctuation.add(Objects.requireNonNull(kind.fixedText()));
 * }
 * // ["**", "+", "-", "*", "(", ")"]
 * return List.copyOf(punctuation);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ids and determinism</h2>
 * Ids are dense from {@code 0} through {@code size() - 1}, follow registration order, and are never changed or reused.
 * Two registries receiving identical sequences produce identical ids and qualified names while retaining distinct kind
 * identities. At most {@value #MAX_KINDS} kinds can be registered. Namespaces match
 * {@code [a-z][a-z0-9._-]{0,63}} and names match {@code [A-Za-z_][A-Za-z0-9_]{0,127}}.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. A private lock serializes writers; readers use volatile snapshots and never acquire that
 * lock. A concurrent read may or may not observe a registration in progress. Once registration returns, every later
 * {@link #kind(int)}, {@link #find(String, String)}, {@link #size()}, {@link #kinds()} and {@link #binding(Class)} call
 * observes it. A grouped enum registration is never partially visible through the indexed view.
 *
 * <h2>Lifetime</h2>
 * There is no global registry. Each language or isolated language instance creates its own registry. Registered kinds,
 * enum declarations and enum classes are strongly retained until their registry becomes unreachable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxKind
 * @see EnumKinds
 * @see KindSet
 */
public final class KindRegistry {

    /**
     * Defines the maximum number of kinds in one registry and therefore the exclusive upper bound of kind ids.
     */
    public static final int MAX_KINDS = 65_535;

    /**
     * Defines the initial indexed-storage capacity before the first growth.
     */
    private static final int INITIAL_CAPACITY = 64;

    /**
     * Serializes append operations while leaving all reads lock-free.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Supports exact qualified-name lookup without using map iteration for observable ordering.
     */
    @NotNull
    private final ConcurrentHashMap<String, SyntaxKind> byQualifiedName = new ConcurrentHashMap<>();

    /**
     * Publishes indexed storage before the corresponding volatile size increase.
     */
    @NotNull
    private volatile SyntaxKind[] kinds = new SyntaxKind[INITIAL_CAPACITY];

    /**
     * Publishes the number of fully initialized indexed slots.
     */
    private volatile int size;

    /**
     * Publishes enum bindings through copy-on-write snapshots scanned by class identity.
     */
    @NotNull
    private volatile EnumKinds<?>[] bindings = new EnumKinds<?>[0];

    /**
     * Creates an empty registry with no global or static association.
     */
    private KindRegistry() {
    }

    /**
     * Creates an independent empty registry.
     *
     * @return a new registry with size zero
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static KindRegistry create() {
        return new KindRegistry();
    }

    /**
     * Registers one syntax kind and returns its interned identity.
     *
     * <p>Duplicate detection precedes capacity checking, so attempting to add an existing qualified name to a full
     * registry reports the duplicate. Successful registration assigns the current {@link #size()} as the id.
     *
     * @param namespace the namespace matching {@code [a-z][a-z0-9._-]{0,63}}
     * @param name the name matching {@code [A-Za-z_][A-Za-z0-9_]{0,127}}
     * @param spec the immutable properties to copy into the kind
     * @return the newly registered interned kind
     * @throws NullPointerException if {@code namespace}, {@code name} or {@code spec} is {@code null}
     * @throws IllegalArgumentException if the namespace or name is invalid, or the qualified name is already registered
     * @throws IllegalStateException if the registry already contains {@value #MAX_KINDS} distinct kinds
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", mutates = "this")
    public SyntaxKind register(@NotNull final String namespace, @NotNull final String name,
                               @NotNull final KindSpec spec) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(spec, "spec");
        requireNamespace(namespace);
        requireName(namespace, name);
        final String qualifiedName = namespace + ":" + name;
        synchronized (this.lock) {
            if (this.byQualifiedName.containsKey(qualifiedName)) {
                throw new IllegalArgumentException("kind " + qualifiedName + " is already registered");
            }
            requireRemaining(1);
            final int id = this.size;
            ensureCapacity(id + 1);
            final SyntaxKind kind = new SyntaxKind(this, id, namespace, name, spec, null);
            this.kinds[id] = kind;
            this.size = id + 1;
            this.byQualifiedName.put(qualifiedName, kind);
            return kind;
        }
    }

    /**
     * Registers all constants of an enum atomically in ordinal order.
     *
     * <p>Declaration names and specifications are read before the writer lock is acquired. If validation, a declaration
     * callback, duplicate detection or capacity checking fails, no constant and no binding is added. Re-registering the
     * same enum class in the same namespace returns the original binding; a different namespace is rejected.
     *
     * @param <E> the enum declaration type
     * @param namespace the namespace matching {@code [a-z][a-z0-9._-]{0,63}}
     * @param type the enum class whose constants implement {@link KindDeclaration}
     * @return the single binding for {@code type} in this registry
     * @throws NullPointerException if {@code namespace} or {@code type} is {@code null}
     * @throws IllegalArgumentException if the namespace or a declaration name is invalid, {@code type} is not an enum,
     *         the enum is empty, a specification is {@code null}, a name collides, or the type has another namespace
     * @throws IllegalStateException if all constants do not fit within {@value #MAX_KINDS} kinds
     */
    @NotNull
    @Contract(mutates = "this")
    public <E extends Enum<E> & KindDeclaration> EnumKinds<E> register(@NotNull final String namespace,
            @NotNull final Class<E> type) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(type, "type");
        requireNamespace(namespace);

        final EnumKinds<E> fastBinding = findBinding(type);
        if (fastBinding != null) {
            return requireNamespaceMatch(namespace, type, fastBinding);
        }

        final E[] constants = type.getEnumConstants();
        if (constants == null) {
            throw new IllegalArgumentException("not an enum class: " + type.getName());
        }
        if (constants.length == 0) {
            throw new IllegalArgumentException("enum " + type.getName() + " declares no constants");
        }

        final String[] names = new String[constants.length];
        final KindSpec[] specs = new KindSpec[constants.length];
        for (int index = 0; index < constants.length; index++) {
            final E constant = constants[index];
            final String name = constant.name();
            final KindSpec spec = constant.spec();
            if (spec == null) {
                throw new IllegalArgumentException(
                        "spec() of " + type.getName() + "." + name + " returned null");
            }
            requireName(namespace, name);
            names[index] = name;
            specs[index] = spec;
        }

        synchronized (this.lock) {
            final EnumKinds<E> lockedBinding = findBinding(type);
            if (lockedBinding != null) {
                return requireNamespaceMatch(namespace, type, lockedBinding);
            }
            for (final String name : names) {
                final String qualifiedName = namespace + ":" + name;
                if (this.byQualifiedName.containsKey(qualifiedName)) {
                    throw new IllegalArgumentException("kind " + qualifiedName + " is already registered");
                }
            }
            requireRemaining(constants.length);
            final int firstId = this.size;
            ensureCapacity(firstId + constants.length);
            final SyntaxKind[] byOrdinal = new SyntaxKind[constants.length];
            for (int index = 0; index < constants.length; index++) {
                final SyntaxKind kind = new SyntaxKind(
                        this, firstId + index, namespace, names[index], specs[index], constants[index]);
                byOrdinal[index] = kind;
                this.kinds[firstId + index] = kind;
            }
            this.size = firstId + constants.length;
            for (final SyntaxKind kind : byOrdinal) {
                this.byQualifiedName.put(kind.qualifiedName(), kind);
            }
            final EnumKinds<E> binding = new EnumKinds<>(this, namespace, type, byOrdinal);
            final EnumKinds<?>[] newBindings = Arrays.copyOf(this.bindings, this.bindings.length + 1);
            newBindings[newBindings.length - 1] = binding;
            this.bindings = newBindings;
            return binding;
        }
    }

    /**
     * Returns the interned kind at a dense id.
     *
     * @param id the registry-local id in {@code [0, size())}
     * @return the single kind object assigned to {@code id}
     * @throws IndexOutOfBoundsException if {@code id} is negative or not less than {@link #size()}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind(@Range(from = 0, to = 65_534) final int id) {
        final int currentSize = this.size;
        Objects.checkIndex(id, currentSize);
        return this.kinds[id];
    }

    /**
     * Finds a kind by exact namespace and name.
     *
     * <p>Syntactically invalid strings are ordinary misses and do not throw. Matching is case-sensitive.
     *
     * @param namespace the exact namespace to search
     * @param name the exact declared name to search
     * @return the interned kind, or {@code null} when no exact qualified name is registered
     * @throws NullPointerException if {@code namespace} or {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxKind find(@NotNull final String namespace, @NotNull final String name) {
        Objects.requireNonNull(namespace, "namespace");
        Objects.requireNonNull(name, "name");
        return this.byQualifiedName.get(namespace + ":" + name);
    }

    /**
     * Finds the enum binding registered for a class by class identity.
     *
     * @param <E> the enum declaration type
     * @param type the exact enum class to search for
     * @return the registry's binding for {@code type}, or {@code null} when the class has not been registered
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public <E extends Enum<E> & KindDeclaration> EnumKinds<E> binding(@NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        return findBinding(type);
    }

    /**
     * Returns the number of registered kinds.
     *
     * @return a value from {@code 0} through {@value #MAX_KINDS}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_KINDS) int size() {
        return this.size;
    }

    /**
     * Returns an immutable snapshot in ascending id order.
     *
     * <p>Kinds registered after the call are not added to the returned list.
     *
     * @return a new immutable list containing every currently published kind
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public @Unmodifiable List<SyntaxKind> kinds() {
        final int currentSize = this.size;
        final SyntaxKind[] snapshot = this.kinds;
        return List.of(Arrays.copyOf(snapshot, currentSize));
    }

    /**
     * Returns a bounded summary containing the current size.
     *
     * @return a summary in the form {@code KindRegistry[size=n]}
     */
    @NotNull
    @Override
    public String toString() {
        return "KindRegistry[size=" + this.size + "]";
    }

    /**
     * Reports whether a string matches the complete ASCII namespace grammar.
     *
     * @param namespace the non-null string to validate
     * @return {@code true} for one through 64 allowed code units
     */
    @Contract(pure = true)
    static boolean isNamespace(@NotNull final String namespace) {
        final int length = namespace.length();
        if (length == 0 || length > 64 || !isLowerAscii(namespace.charAt(0))) {
            return false;
        }
        for (int index = 1; index < length; index++) {
            final char character = namespace.charAt(index);
            if (!isLowerAscii(character) && !isAsciiDigit(character)
                    && character != '.' && character != '_' && character != '-') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a string matches the complete ASCII kind-name grammar.
     *
     * @param name the non-null string to validate
     * @return {@code true} for one through 128 allowed code units
     */
    @Contract(pure = true)
    static boolean isName(@NotNull final String name) {
        final int length = name.length();
        if (length == 0 || length > 128 || !isNameStart(name.charAt(0))) {
            return false;
        }
        for (int index = 1; index < length; index++) {
            final char character = name.charAt(index);
            if (!isNameStart(character) && !isAsciiDigit(character)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds one copy-on-write binding snapshot entry without using class hashes.
     *
     * @param <E> the enum declaration type
     * @param type the exact enum class to compare by identity
     * @return the matching binding, or {@code null}
     */
    @Nullable
    @SuppressWarnings("unchecked")
    private <E extends Enum<E> & KindDeclaration> EnumKinds<E> findBinding(@NotNull final Class<E> type) {
        final EnumKinds<?>[] snapshot = this.bindings;
        for (final EnumKinds<?> binding : snapshot) {
            if (binding.type() == type) {
                return (EnumKinds<E>) binding;
            }
        }
        return null;
    }

    /**
     * Returns an existing binding when its namespace matches and rejects a conflicting request otherwise.
     *
     * @param <E> the enum declaration type
     * @param namespace the newly requested namespace
     * @param type the enum class being registered
     * @param binding the existing class binding
     * @return {@code binding} when its namespace matches
     * @throws IllegalArgumentException if the existing namespace differs
     */
    @NotNull
    private static <E extends Enum<E> & KindDeclaration> EnumKinds<E> requireNamespaceMatch(
            @NotNull final String namespace, @NotNull final Class<E> type,
            @NotNull final EnumKinds<E> binding) {
        if (!binding.namespace().equals(namespace)) {
            throw new IllegalArgumentException(
                    "enum " + type.getName() + " is already registered in namespace "
                            + binding.namespace() + ", not " + namespace);
        }
        return binding;
    }

    /**
     * Rejects an invalid namespace with the stable public error message.
     *
     * @param namespace the non-null namespace to validate
     * @throws IllegalArgumentException if the namespace does not match the ASCII grammar
     */
    private static void requireNamespace(@NotNull final String namespace) {
        if (!isNamespace(namespace)) {
            throw new IllegalArgumentException(
                    "invalid kind namespace \"" + namespace + "\": expected [a-z][a-z0-9._-]{0,63}");
        }
    }

    /**
     * Rejects an invalid name with the stable public error message.
     *
     * @param namespace the already validated namespace used in the message
     * @param name the non-null name to validate
     * @throws IllegalArgumentException if the name does not match the ASCII grammar
     */
    private static void requireName(@NotNull final String namespace, @NotNull final String name) {
        if (!isName(name)) {
            throw new IllegalArgumentException(
                    "invalid kind name \"" + name + "\" in namespace " + namespace
                            + ": expected [A-Za-z_][A-Za-z0-9_]{0,127}");
        }
    }

    /**
     * Verifies that a grouped append fits before storage is modified.
     *
     * @param requested the positive number of kinds in the append
     * @throws IllegalStateException if fewer than {@code requested} ids remain
     */
    private void requireRemaining(final int requested) {
        final int remaining = MAX_KINDS - this.size;
        if (requested > remaining) {
            throw new IllegalStateException(
                    "kind registry is full: requested " + requested + ", remaining " + remaining
                            + " of " + MAX_KINDS);
        }
    }

    /**
     * Grows indexed storage once and publishes the new array before any size increase.
     *
     * @param required the number of slots needed by the pending append
     */
    private void ensureCapacity(final int required) {
        final SyntaxKind[] current = this.kinds;
        if (required <= current.length) {
            return;
        }
        final int grown = Math.min(Math.max(required, current.length * 2), MAX_KINDS);
        this.kinds = Arrays.copyOf(current, grown);
    }

    /**
     * Reports whether a code unit is a lower-case ASCII letter.
     *
     * @param character the code unit to test
     * @return {@code true} for {@code a} through {@code z}
     */
    @Contract(pure = true)
    private static boolean isLowerAscii(final char character) {
        return character >= 'a' && character <= 'z';
    }

    /**
     * Reports whether a code unit can begin an ASCII kind name.
     *
     * @param character the code unit to test
     * @return {@code true} for an ASCII letter or underscore
     */
    @Contract(pure = true)
    private static boolean isNameStart(final char character) {
        return isLowerAscii(character) || (character >= 'A' && character <= 'Z') || character == '_';
    }

    /**
     * Reports whether a code unit is an ASCII digit.
     *
     * @param character the code unit to test
     * @return {@code true} for {@code 0} through {@code 9}
     */
    @Contract(pure = true)
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }
}
