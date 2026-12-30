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
import org.jetbrains.annotations.Debug;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Locale;

/**
 * Identifies one interned token or node category in a {@link KindRegistry}.
 *
 * <h2>Identity and ids</h2>
 * Equality is object identity: two kinds are equal only when they are the same interned object from the same registry.
 * The registry assigns dense ids in registration order and never changes or reuses them. {@link #hashCode()} is the id,
 * making hashes deterministic for identical registration sequences; kinds from different registries may have the same
 * hash and remain unequal.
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
 * <h2>Names and display</h2>
 * {@link #qualifiedName()} combines the registry namespace and declared name. Display text is copied from an explicit
 * specification override, quoted with backticks for fixed text, rendered as {@code end of input} for the end marker, or
 * derived from the lower-case declaration name with underscores replaced by spaces. Case conversion uses the root
 * locale and is independent of the process locale.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A registry fully constructs a kind before publishing it to lock-free readers
 * and retains the single instance for its lifetime.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KindRegistry
 * @see KindSpec
 * @see EnumKinds
 */
@Debug.Renderer(text = "qualifiedName()")
public final class SyntaxKind {

    /**
     * Marks a token kind in the copied internal flag mask.
     */
    private static final int TOKEN = 1;

    /**
     * Marks a node kind in the copied internal flag mask.
     */
    private static final int NODE = 1 << 1;

    /**
     * Marks trivia in the copied internal flag mask.
     */
    private static final int TRIVIA = 1 << 2;

    /**
     * Marks a comment in the copied internal flag mask.
     */
    private static final int COMMENT = 1 << 3;

    /**
     * Marks a documentation comment in the copied internal flag mask.
     */
    private static final int DOC = 1 << 4;

    /**
     * Marks an error token or node in the copied internal flag mask.
     */
    private static final int ERROR = 1 << 5;

    /**
     * Marks end of input in the copied internal flag mask.
     */
    private static final int EOF = 1 << 6;

    /**
     * Marks a virtual token in the copied internal flag mask.
     */
    private static final int VIRTUAL = 1 << 7;

    /**
     * Marks a reserved keyword in the copied internal flag mask.
     */
    private static final int KEYWORD = 1 << 8;

    /**
     * Marks a contextual keyword in the copied internal flag mask.
     */
    private static final int CONTEXTUAL = 1 << 9;

    /**
     * Retains the registry that owns and interns the kind.
     */
    @NotNull
    private final KindRegistry registry;

    /**
     * Stores the dense id assigned in registration order.
     */
    private final int id;

    /**
     * Stores the validated language or extension namespace.
     */
    @NotNull
    private final String namespace;

    /**
     * Stores the validated declared name.
     */
    @NotNull
    private final String name;

    /**
     * Caches the namespace and name joined for lookup and diagnostics.
     */
    @NotNull
    private final String qualifiedName;

    /**
     * Caches explicit or derived single-line display text.
     */
    @NotNull
    private final String display;

    /**
     * Stores category flags copied from the registration specification.
     */
    private final int flags;

    /**
     * Stores exact fixed text for fixed, keyword and contextual kinds.
     */
    @Nullable
    private final String fixedText;

    /**
     * Retains the enum constant for enum-backed kinds.
     */
    @Nullable
    private final KindDeclaration declaration;

    /**
     * Creates a fully validated kind immediately before registry publication.
     *
     * <p>The registry is the sole caller and has already validated the id, namespace, name and specification.
     *
     * @param registry the owning registry
     * @param id the dense id assigned by the registry
     * @param namespace the validated namespace
     * @param name the validated declared name
     * @param spec the immutable registration specification
     * @param declaration the originating enum constant, or {@code null} for direct registration
     */
    SyntaxKind(@NotNull final KindRegistry registry, final int id, @NotNull final String namespace,
               @NotNull final String name, @NotNull final KindSpec spec,
               @Nullable final KindDeclaration declaration) {
        this.registry = registry;
        this.id = id;
        this.namespace = namespace;
        this.name = name;
        this.qualifiedName = namespace + ":" + name;
        this.flags = spec.flags();
        this.fixedText = spec.fixedText();
        this.declaration = declaration;
        final String explicitDisplay = spec.display();
        if (explicitDisplay != null) {
            this.display = explicitDisplay;
        } else if (this.fixedText != null) {
            this.display = "`" + this.fixedText + "`";
        } else if (this.isEof()) {
            this.display = "end of input";
        } else {
            this.display = name.toLowerCase(Locale.ROOT).replace('_', ' ');
        }
    }

    /**
     * Returns the dense registry-local id.
     *
     * <p>Ids range from {@code 0} through {@code 65_534}, are assigned in registration order and remain stable for the
     * registry's lifetime. An id has meaning only together with {@link #registry()}.
     *
     * @return the stable registry-local id
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 65_534) int id() {
        return this.id;
    }

    /**
     * Returns the registry that owns and interns the kind.
     *
     * @return the owning registry
     */
    @NotNull
    @Contract(pure = true)
    public KindRegistry registry() {
        return this.registry;
    }

    /**
     * Returns the registration namespace.
     *
     * @return the exact validated namespace
     */
    @NotNull
    @Contract(pure = true)
    public String namespace() {
        return this.namespace;
    }

    /**
     * Returns the declared name.
     *
     * @return the exact validated name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the precomputed registry lookup name.
     *
     * @return {@code namespace:name}
     */
    @NotNull
    @Contract(pure = true)
    public String qualifiedName() {
        return this.qualifiedName;
    }

    /**
     * Returns explicit or deterministically derived display text.
     *
     * @return the single-line phrase suitable for messages
     */
    @NotNull
    @Contract(pure = true)
    public String display() {
        return this.display;
    }

    /**
     * Returns exact fixed text when the kind has one.
     *
     * @return fixed text for fixed, keyword and contextual kinds; otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String fixedText() {
        return this.fixedText;
    }

    /**
     * Returns the enum declaration that produced the kind.
     *
     * @return the originating enum constant, or {@code null} for a directly registered kind
     */
    @Nullable
    @Contract(pure = true)
    public KindDeclaration declaration() {
        return this.declaration;
    }

    /**
     * Reports whether the kind represents a token.
     *
     * @return {@code true} for every token category
     */
    @Contract(pure = true)
    public boolean isToken() {
        return hasFlag(TOKEN);
    }

    /**
     * Reports whether the kind represents a syntax node.
     *
     * @return {@code true} for ordinary and error nodes
     */
    @Contract(pure = true)
    public boolean isNode() {
        return hasFlag(NODE);
    }

    /**
     * Reports whether the kind represents trivia.
     *
     * @return {@code true} for trivia, comments and documentation comments
     */
    @Contract(pure = true)
    public boolean isTrivia() {
        return hasFlag(TRIVIA);
    }

    /**
     * Reports whether the kind represents a comment.
     *
     * @return {@code true} for ordinary and documentation comments
     */
    @Contract(pure = true)
    public boolean isComment() {
        return hasFlag(COMMENT);
    }

    /**
     * Reports whether the kind represents a documentation comment.
     *
     * @return {@code true} only for documentation comments
     */
    @Contract(pure = true)
    public boolean isDocComment() {
        return hasFlag(DOC);
    }

    /**
     * Reports whether the kind represents an error token or error node.
     *
     * @return {@code true} for error tokens and error nodes
     */
    @Contract(pure = true)
    public boolean isError() {
        return hasFlag(ERROR);
    }

    /**
     * Reports whether the kind represents end of input.
     *
     * @return {@code true} only for the end-of-input token
     */
    @Contract(pure = true)
    public boolean isEof() {
        return hasFlag(EOF);
    }

    /**
     * Reports whether the kind represents a virtual token.
     *
     * @return {@code true} only for virtual tokens
     */
    @Contract(pure = true)
    public boolean isVirtual() {
        return hasFlag(VIRTUAL);
    }

    /**
     * Reports whether the kind represents a reserved keyword.
     *
     * @return {@code true} only for reserved keywords
     */
    @Contract(pure = true)
    public boolean isKeyword() {
        return hasFlag(KEYWORD);
    }

    /**
     * Reports whether the kind represents a contextual keyword.
     *
     * @return {@code true} only for contextual keywords
     */
    @Contract(pure = true)
    public boolean isContextual() {
        return hasFlag(CONTEXTUAL);
    }

    /**
     * Compares kinds by identity.
     *
     * @param other the possible same kind
     * @return {@code true} only when {@code other} is this instance
     * @since 0.2.0
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other;
    }

    /**
     * Returns the dense id as the deterministic identity hash.
     *
     * @return the same value as {@link #id()}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.id;
    }

    /**
     * Returns the concise declared name.
     *
     * @return the exact value of {@link #name()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.name;
    }

    /**
     * Tests one category flag copied from the specification.
     *
     * @param flag the single category bit to test
     * @return {@code true} when the bit is set
     */
    @Contract(pure = true)
    private boolean hasFlag(final int flag) {
        return (this.flags & flag) != 0;
    }
}
