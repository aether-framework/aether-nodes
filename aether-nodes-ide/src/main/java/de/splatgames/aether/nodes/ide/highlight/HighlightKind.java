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

package de.splatgames.aether.nodes.ide.highlight;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Identifies the semantic role assigned to highlighted source text.
 *
 * <p>The standard constants use the protocol-neutral wire names returned by {@link #name()}. Languages can define a
 * custom kind with a registered super type. Custom-kind equality compares the complete super-type chain by value; no
 * process-global registration or interning occurs.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightLegend
 */
public final class HighlightKind {

    /**
     * Namespace name or qualifier.
     */
    @NotNull
    public static final HighlightKind NAMESPACE = new HighlightKind("namespace", null);

    /**
     * General type name.
     */
    @NotNull
    public static final HighlightKind TYPE = new HighlightKind("type", null);

    /**
     * Class name.
     */
    @NotNull
    public static final HighlightKind CLASS = new HighlightKind("class", null);

    /**
     * Enumeration name.
     */
    @NotNull
    public static final HighlightKind ENUM = new HighlightKind("enum", null);

    /**
     * Interface name.
     */
    @NotNull
    public static final HighlightKind INTERFACE = new HighlightKind("interface", null);

    /**
     * Structure name.
     */
    @NotNull
    public static final HighlightKind STRUCT = new HighlightKind("struct", null);

    /**
     * Type-parameter name.
     */
    @NotNull
    public static final HighlightKind TYPE_PARAMETER = new HighlightKind("typeParameter", null);

    /**
     * Function or method parameter.
     */
    @NotNull
    public static final HighlightKind PARAMETER = new HighlightKind("parameter", null);

    /**
     * Local or global variable.
     */
    @NotNull
    public static final HighlightKind VARIABLE = new HighlightKind("variable", null);

    /**
     * Property name.
     */
    @NotNull
    public static final HighlightKind PROPERTY = new HighlightKind("property", null);

    /**
     * Enumeration member.
     */
    @NotNull
    public static final HighlightKind ENUM_MEMBER = new HighlightKind("enumMember", null);

    /**
     * Event name.
     */
    @NotNull
    public static final HighlightKind EVENT = new HighlightKind("event", null);

    /**
     * Free function name.
     */
    @NotNull
    public static final HighlightKind FUNCTION = new HighlightKind("function", null);

    /**
     * Method name.
     */
    @NotNull
    public static final HighlightKind METHOD = new HighlightKind("method", null);

    /**
     * Macro name.
     */
    @NotNull
    public static final HighlightKind MACRO = new HighlightKind("macro", null);

    /**
     * Language keyword.
     */
    @NotNull
    public static final HighlightKind KEYWORD = new HighlightKind("keyword", null);

    /**
     * Declaration modifier.
     */
    @NotNull
    public static final HighlightKind MODIFIER = new HighlightKind("modifier", null);

    /**
     * Source comment.
     */
    @NotNull
    public static final HighlightKind COMMENT = new HighlightKind("comment", null);

    /**
     * String literal.
     */
    @NotNull
    public static final HighlightKind STRING = new HighlightKind("string", null);

    /**
     * Numeric literal.
     */
    @NotNull
    public static final HighlightKind NUMBER = new HighlightKind("number", null);

    /**
     * Regular-expression literal.
     */
    @NotNull
    public static final HighlightKind REGEXP = new HighlightKind("regexp", null);

    /**
     * Operator token.
     */
    @NotNull
    public static final HighlightKind OPERATOR = new HighlightKind("operator", null);

    /**
     * Decorator or annotation.
     */
    @NotNull
    public static final HighlightKind DECORATOR = new HighlightKind("decorator", null);

    /**
     * Label name.
     */
    @NotNull
    public static final HighlightKind LABEL = new HighlightKind("label", null);

    /**
     * Standard kinds in their stable legend order.
     */
    @NotNull
    private static final List<HighlightKind> STANDARD = List.of(
            NAMESPACE, TYPE, CLASS, ENUM, INTERFACE, STRUCT, TYPE_PARAMETER, PARAMETER, VARIABLE, PROPERTY,
            ENUM_MEMBER, EVENT, FUNCTION, METHOD, MACRO, KEYWORD, MODIFIER, COMMENT, STRING, NUMBER, REGEXP,
            OPERATOR, DECORATOR, LABEL);

    /**
     * Wire name used in legends.
     */
    @NotNull
    private final String name;

    /**
     * Fallback kind for a custom kind, or {@code null} for a standard kind.
     */
    @Nullable
    private final HighlightKind superType;

    /**
     * Cached deterministic structural hash.
     */
    private final int hashCode;

    /**
     * Creates a validated standard or custom value.
     *
     * @param name the valid wire name
     * @param superType the custom fallback, or {@code null} for a standard kind
     */
    private HighlightKind(@NotNull final String name, @Nullable final HighlightKind superType) {
        this.name = name;
        this.superType = superType;
        this.hashCode = name.hashCode() * 31 + (superType == null ? 0 : superType.hashCode);
    }

    /**
     * Returns all standard kinds in the stable declaration order used by legends.
     *
     * @return the immutable 24-element standard-kind list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public static List<HighlightKind> standard() {
        return STANDARD;
    }

    /**
     * Creates a language-specific kind with a fallback kind.
     *
     * <p>The name contains only ASCII letters and digits, starts with a letter and has at most 128 UTF-16 units. A
     * standard wire name cannot be redefined; callers use the corresponding constant instead.
     *
     * @param name the language-specific wire name
     * @param superType the standard or custom fallback kind
     * @return a new value-equal custom kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is invalid or belongs to a standard kind
     */
    @NotNull
    @Contract("_, _ -> new")
    public static HighlightKind custom(@NotNull final String name, @NotNull final HighlightKind superType) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(superType, "superType");
        if (!validName(name, 128)) {
            throw new IllegalArgumentException("invalid highlight kind name: " + bounded(name));
        }
        for (final HighlightKind standard : STANDARD) {
            if (standard.name.equals(name)) {
                throw new IllegalArgumentException(
                        "highlight kind " + bounded(name) + " is a standard highlight kind; use the constant");
            }
        }
        return new HighlightKind(name, superType);
    }

    /**
     * Returns the stable wire name.
     *
     * @return the ASCII kind name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the custom fallback kind.
     *
     * @return the fallback kind, or {@code null} exactly for standard kinds
     */
    @Nullable
    @Contract(pure = true)
    public HighlightKind superType() {
        return this.superType;
    }

    /**
     * Reports whether the value is one of the standard constants.
     *
     * @return {@code true} exactly when no super type is present
     */
    @Contract(pure = true)
    public boolean isStandard() {
        return this.superType == null;
    }

    /**
     * Compares kind names and complete super-type chains without recursion.
     *
     * @param other the candidate value
     * @return {@code true} when both chains have the same names and length
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof HighlightKind right)) {
            return false;
        }
        HighlightKind leftCursor = this;
        HighlightKind rightCursor = right;
        while (leftCursor != null && rightCursor != null) {
            if (!leftCursor.name.equals(rightCursor.name)) {
                return false;
            }
            leftCursor = leftCursor.superType;
            rightCursor = rightCursor.superType;
        }
        return leftCursor == null && rightCursor == null;
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return the hash derived from the name and super-type chain
     */
    @Override
    public int hashCode() {
        return this.hashCode;
    }

    /**
     * Returns a bounded kind description.
     *
     * @return the kind name and, for custom kinds, its immediate fallback name
     */
    @NotNull
    @Override
    public String toString() {
        if (this.superType == null) {
            return "HighlightKind[" + this.name + "]";
        }
        return "HighlightKind[" + this.name + " <: " + this.superType.name + "]";
    }

    /**
     * Checks the restricted ASCII identifier grammar and length.
     *
     * @param value the candidate value
     * @param maximumLength the inclusive maximum length
     * @return {@code true} when the complete value matches the grammar
     */
    private static boolean validName(@NotNull final String value, final int maximumLength) {
        if (value.isEmpty() || value.length() > maximumLength || !asciiLetter(value.charAt(0))) {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (!asciiLetter(character) && (character < '0' || character > '9')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks one character against the accepted ASCII letter set.
     *
     * @param character the character to inspect
     * @return {@code true} for an upper- or lower-case ASCII letter
     */
    private static boolean asciiLetter(final char character) {
        return character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z';
    }

    /**
     * Bounds a rejected name without cutting a surrogate pair.
     *
     * @param value the rejected value
     * @return at most 64 UTF-16 units, including a truncation marker
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 61;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
