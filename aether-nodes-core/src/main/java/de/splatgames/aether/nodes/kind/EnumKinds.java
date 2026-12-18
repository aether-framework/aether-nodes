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
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * Binds every constant of a declaration enum to one registry's syntax kinds.
 *
 * <h2>Declaration</h2>
 * {@link #of(Class)} creates a private registry and derives a root-locale lower-case namespace from the enum's simple
 * name, then registers constants in ordinal order. It is safe in a static field declared after the enum constants. A
 * declaration's {@link KindDeclaration#spec()} method must not read that field while initialization is in progress.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=declareEnum :
 * @SuppressWarnings("ImmutableEnumChecker")
 * enum CalcKind implements KindDeclaration {
 *
 *     NUMBER(KindSpec.token().withDisplay("number")),
 *
 *     PLUS(KindSpec.fixed("+")),
 *
 *     MINUS(KindSpec.fixed("-")),
 *
 *     STAR(KindSpec.fixed("*")),
 *
 *     L_PAREN(KindSpec.fixed("(")),
 *
 *     R_PAREN(KindSpec.fixed(")")),
 *
 *     LET(KindSpec.keyword("let")),
 *
 *     WHITESPACE(KindSpec.trivia()),
 *
 *     UNKNOWN(KindSpec.errorToken()),
 *
 *     EOF(KindSpec.eof()),
 *
 *     BINARY(KindSpec.node()),
 *
 *     ERROR(KindSpec.errorNode());
 *
 *     static final EnumKinds<CalcKind> KINDS = EnumKinds.of(CalcKind.class);
 *
 *     @NotNull
 *     private final KindSpec spec;
 *
 *     CalcKind(@NotNull final KindSpec spec) {
 *         this.spec = spec;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public KindSpec spec() {
 *         return this.spec;
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Conversion</h2>
 * {@link #kind(Enum)} performs one ordinal-indexed array read. {@link #constant(SyntaxKind)} returns {@code null} for a
 * foreign registry or a kind not declared by the enum, while {@link #require(SyntaxKind)} rejects that case. Constants
 * with class bodies are recognized through {@link Enum#getDeclaringClass()}.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=switchOnKind :
 * final CalcKind constant = CalcKind.KINDS.constant(kind);
 * if (constant == null) {
 *     return "foreign";
 * }
 * return switch (constant) {
 *     case PLUS, MINUS, STAR -> "operator";
 *     default -> "other";
 * };
 * // PLUS, MINUS and STAR produce "operator".
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Vocabulary and thread safety</h2>
 * The first successful {@link #vocabulary()} call derives required roles, conventional bracket pairs and the exact
 * set of enum fixed-text kinds. Every later call returns the same immutable instance. Derivation failures are not
 * cached. Bindings are immutable apart from this safely published cache and are thread-safe. A registry owns at most
 * one binding per enum class.
 *
 * @param <E> the enum declaration type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KindDeclaration
 * @see KindRegistry#register(String, Class)
 * @see Vocabulary
 */
public final class EnumKinds<E extends Enum<E> & KindDeclaration> {

    /**
     * Retains the registry that owns all mapped kinds.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Retains the namespace used to register every enum constant.
     */
    @NotNull
    private final String namespace;

    /**
     * Retains the exact enum class used for type-safe reverse conversion.
     */
    @NotNull
    private final Class<E> type;

    /**
     * Stores kinds by their declaration constant's ordinal.
     */
    @NotNull
    private final SyntaxKind[] byOrdinal;

    /**
     * Exposes the ordinal table through an immutable precomputed list.
     */
    @NotNull
    private final List<SyntaxKind> kinds;

    /**
     * Serializes only successful first vocabulary publication.
     */
    @NotNull
    private final Object vocabularyLock = new Object();

    /**
     * Caches the successfully derived vocabulary; failures leave it unset.
     */
    @Nullable
    private volatile Vocabulary vocabulary;

    /**
     * Takes ownership of a complete ordinal table created by atomic enum registration.
     *
     * @param registry the owning registry
     * @param namespace the validated registration namespace
     * @param type the exact declaration enum class
     * @param byOrdinal the exclusively owned complete ordinal table
     */
    EnumKinds(@NotNull final KindRegistry registry, @NotNull final String namespace,
              @NotNull final Class<E> type, @NotNull final SyntaxKind[] byOrdinal) {
        this.registry = registry;
        this.namespace = namespace;
        this.type = type;
        this.byOrdinal = byOrdinal;
        this.kinds = List.of(byOrdinal);
    }

    /**
     * Creates a binding in a fresh registry using a derived namespace.
     *
     * <p>The namespace is the enum's simple name converted with {@link Locale#ROOT}. If that result does not match
     * {@code [a-z][a-z0-9._-]{0,63}}, callers use
     * {@code KindRegistry.create().register(namespace, type)} with an explicit namespace instead.
     *
     * @param <E> the enum declaration type
     * @param type the declaration enum class
     * @return a new binding in a new registry
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if no namespace can be derived, {@code type} is not an enum or has no constants,
     *         a constant name is invalid, or a declaration returns a {@code null} specification
     */
    @NotNull
    @Contract(value = "_ -> new")
    public static <E extends Enum<E> & KindDeclaration> EnumKinds<E> of(@NotNull final Class<E> type) {
        Objects.requireNonNull(type, "type");
        final String namespace = type.getSimpleName().toLowerCase(Locale.ROOT);
        if (!KindRegistry.isNamespace(namespace)) {
            throw new IllegalArgumentException(
                    "cannot derive a kind namespace from enum " + type.getName() + ": \"" + namespace
                            + "\" does not match [a-z][a-z0-9._-]{0,63}; use "
                            + "KindRegistry.create().register(namespace, type)");
        }
        return KindRegistry.create().register(namespace, type);
    }

    /**
     * Returns the registry that owns every mapped kind.
     *
     * @return the binding's registry
     */
    @NotNull
    @Contract(pure = true)
    public KindRegistry registry() {
        return this.registry;
    }

    /**
     * Returns the namespace shared by every mapped kind.
     *
     * @return the exact registration namespace
     */
    @NotNull
    @Contract(pure = true)
    public String namespace() {
        return this.namespace;
    }

    /**
     * Returns the exact declaration enum class.
     *
     * @return the class used during registration
     */
    @NotNull
    @Contract(pure = true)
    public Class<E> type() {
        return this.type;
    }

    /**
     * Returns mapped kinds in enum ordinal order.
     *
     * @return the precomputed immutable kind list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxKind> kinds() {
        return this.kinds;
    }

    /**
     * Returns the syntax kind mapped to an enum constant.
     *
     * @param constant the non-null declaration constant of this binding's enum type
     * @return the kind at {@link Enum#ordinal() constant.ordinal()}
     * @throws NullPointerException if {@code constant} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("EnumOrdinal")
    public SyntaxKind kind(@NotNull final E constant) {
        Objects.requireNonNull(constant, "constant");
        return this.byOrdinal[constant.ordinal()];
    }

    /**
     * Converts an enum-backed syntax kind to its declaration constant when it belongs to this binding.
     *
     * @param kind the syntax kind to inspect
     * @return the originating enum constant, or {@code null} for a foreign or non-enum kind
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public E constant(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        if (kind.registry() != this.registry) {
            return null;
        }
        final KindDeclaration declaration = kind.declaration();
        if (declaration instanceof final Enum<?> enumConstant
                && enumConstant.getDeclaringClass() == this.type) {
            return this.type.cast(enumConstant);
        }
        return null;
    }

    /**
     * Converts a syntax kind to its declaration constant or rejects it.
     *
     * @param kind the syntax kind to require from this binding
     * @return the originating enum constant
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code kind} is foreign or was not declared by the declaration enum
     */
    @NotNull
    @Contract(pure = true)
    public E require(@NotNull final SyntaxKind kind) {
        Objects.requireNonNull(kind, "kind");
        final E constant = constant(kind);
        if (constant == null) {
            throw new IllegalArgumentException(
                    "kind " + kind.qualifiedName() + " is not declared by enum "
                            + this.type.getName() + " in this registry");
        }
        return constant;
    }

    /**
     * Creates a registry-bound set from one or more declaration constants.
     *
     * <p>Duplicate constants are accepted and contribute one member.
     *
     * @param first the first declaration constant
     * @param rest additional declaration constants
     * @return a new set containing all supplied mapped kinds
     * @throws NullPointerException if {@code first}, {@code rest} or an element of {@code rest} is {@code null}
     */
    @NotNull
    @SafeVarargs
    @Contract(value = "_, _ -> new", pure = true)
    public final KindSet setOf(@NotNull final E first, @NotNull final E... rest) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(rest, "rest");
        final SyntaxKind[] mappedRest = new SyntaxKind[rest.length];
        for (int index = 0; index < rest.length; index++) {
            final E constant = Objects.requireNonNull(rest[index], "rest");
            mappedRest[index] = kind(constant);
        }
        return KindSet.of(kind(first), mappedRest);
    }

    /**
     * Returns the single lazily derived vocabulary for the declaration enum.
     *
     * <p>Derivation requires exactly one end-of-input kind, one error token and one error node. Duplicate or absent
     * roles throw in that order. Conventional pairs {@code ()}, {@code []} and {@code {}} are added when both
     * non-keyword fixed token kinds exist. Only fixed-text kinds declared by the enum are explicitly included, so
     * later plugin registrations do not enter the cached vocabulary.
     *
     * @return the single successfully derived immutable vocabulary
     * @throws IllegalStateException if a required role is absent or duplicated, or non-contextual fixed text is
     *         duplicated
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        final Vocabulary cached = this.vocabulary;
        if (cached != null) {
            return cached;
        }
        synchronized (this.vocabularyLock) {
            final Vocabulary locked = this.vocabulary;
            if (locked != null) {
                return locked;
            }
            final Vocabulary created = deriveVocabulary();
            this.vocabulary = created;
            return created;
        }
    }

    /**
     * Returns a bounded summary of namespace, enum class and constant count.
     *
     * @return a summary in the form {@code EnumKinds[namespace: class, n kinds]}
     */
    @NotNull
    @Override
    public String toString() {
        return "EnumKinds[" + this.namespace + ": " + this.type.getName()
                + ", " + this.byOrdinal.length + " kinds]";
    }

    /**
     * Derives roles, conventional brackets and an explicit fixed-kind set from ordinal data.
     *
     * @return a new vocabulary when every derivation contract is satisfied
     * @throws IllegalStateException if a required role is absent or duplicated, or fixed text is duplicated
     */
    @NotNull
    private Vocabulary deriveVocabulary() {
        final ArrayList<SyntaxKind> eofKinds = new ArrayList<>();
        final ArrayList<SyntaxKind> errorTokens = new ArrayList<>();
        final ArrayList<SyntaxKind> errorNodes = new ArrayList<>();
        final ArrayList<SyntaxKind> fixedKinds = new ArrayList<>();
        for (final SyntaxKind kind : this.byOrdinal) {
            if (kind.isEof()) {
                eofKinds.add(kind);
            }
            if (kind.isError() && kind.isToken()) {
                errorTokens.add(kind);
            }
            if (kind.isError() && kind.isNode()) {
                errorNodes.add(kind);
            }
            if (kind.fixedText() != null) {
                fixedKinds.add(kind);
            }
        }

        final SyntaxKind eof = requireSingleRole(eofKinds, "eof");
        final SyntaxKind errorToken = requireSingleRole(errorTokens, "error token");
        final SyntaxKind errorNode = requireSingleRole(errorNodes, "error node");
        final SyntaxKind lParen = findPunctuation("(");
        final SyntaxKind rParen = findPunctuation(")");
        final SyntaxKind lBracket = findPunctuation("[");
        final SyntaxKind rBracket = findPunctuation("]");
        final SyntaxKind lCurly = findPunctuation("{");
        final SyntaxKind rCurly = findPunctuation("}");

        final Vocabulary.Builder builder = Vocabulary.builder(this.registry)
                .eof(eof)
                .errorToken(errorToken)
                .errorNode(errorNode);
        if (lParen != null && rParen != null) {
            builder.bracket(lParen, rParen);
        }
        if (lBracket != null && rBracket != null) {
            builder.bracket(lBracket, rBracket);
        }
        if (lCurly != null && rCurly != null) {
            builder.bracket(lCurly, rCurly);
        }
        final KindSet included = fixedKinds.isEmpty()
                ? KindSet.empty(this.registry)
                : KindSet.copyOf(fixedKinds);
        return builder.include(included).build();
    }

    /**
     * Requires exactly one kind for a derived vocabulary role.
     *
     * @param candidates matching kinds in ordinal order
     * @param role the stable role phrase used in failures
     * @return the sole matching kind
     * @throws IllegalStateException if no kind or more than one kind matches
     */
    @NotNull
    private SyntaxKind requireSingleRole(@NotNull final List<SyntaxKind> candidates,
                                         @NotNull final String role) {
        if (candidates.isEmpty()) {
            throw new IllegalStateException(
                    "enum " + this.type.getName() + " declares no " + role + " kind");
        }
        if (candidates.size() > 1) {
            final StringJoiner names = new StringJoiner(", ");
            for (final SyntaxKind candidate : candidates) {
                names.add(candidate.name());
            }
            throw new IllegalStateException(
                    "enum " + this.type.getName() + " declares " + candidates.size() + " " + role
                            + " kinds: " + names);
        }
        return candidates.getFirst();
    }

    /**
     * Finds the first non-keyword, non-contextual fixed token with exact text.
     *
     * <p>Duplicate fixed text is rejected later by vocabulary construction in ascending id order.
     *
     * @param text the conventional bracket spelling to find
     * @return the matching token kind, or {@code null}
     */
    @Nullable
    private SyntaxKind findPunctuation(@NotNull final String text) {
        for (final SyntaxKind kind : this.byOrdinal) {
            if (!kind.isKeyword() && !kind.isContextual() && text.equals(kind.fixedText())) {
                return kind;
            }
        }
        return null;
    }
}
