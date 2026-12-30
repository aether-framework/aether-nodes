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

package de.splatgames.aether.nodes.ide.assist;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names the purpose of a code action as a path of dot-separated segments, from general to specific.
 *
 * <p>Editors use the kind to group actions, to choose an icon, and to ask for one group only. The constants are the
 * names that the Language Server Protocol predefines and that every editor knows. A language adds its own by
 * extending one of them, such as {@code quickfix.imports.add}: an editor that does not know the longer name treats
 * the action like the known part.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Kinds with the same name are equal.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class CodeActionKind implements Comparable<CodeActionKind> {

    /**
     * Repairs a problem that a diagnostic reports: {@code quickfix}.
     */
    @NotNull
    public static final CodeActionKind QUICK_FIX = new CodeActionKind("quickfix");

    /**
     * Restructures code without changing what it does: {@code refactor}.
     */
    @NotNull
    public static final CodeActionKind REFACTOR = new CodeActionKind("refactor");

    /**
     * Moves a selected part into a declaration of its own: {@code refactor.extract}.
     */
    @NotNull
    public static final CodeActionKind REFACTOR_EXTRACT = new CodeActionKind("refactor.extract");

    /**
     * Replaces uses by what they refer to: {@code refactor.inline}.
     */
    @NotNull
    public static final CodeActionKind REFACTOR_INLINE = new CodeActionKind("refactor.inline");

    /**
     * Writes the same thing in another form: {@code refactor.rewrite}.
     */
    @NotNull
    public static final CodeActionKind REFACTOR_REWRITE = new CodeActionKind("refactor.rewrite");

    /**
     * Applies to a whole file: {@code source}.
     */
    @NotNull
    public static final CodeActionKind SOURCE = new CodeActionKind("source");

    /**
     * Sorts and cleans up imports: {@code source.organizeImports}.
     */
    @NotNull
    public static final CodeActionKind SOURCE_ORGANIZE_IMPORTS = new CodeActionKind("source.organizeImports");

    /**
     * Applies every fix of a file that needs no decision: {@code source.fixAll}.
     */
    @NotNull
    public static final CodeActionKind SOURCE_FIX_ALL = new CodeActionKind("source.fixAll");

    /**
     * Complete dot-separated name.
     */
    @NotNull
    private final String value;

    /**
     * Keeps one validated name.
     *
     * @param value the complete name
     */
    private CodeActionKind(@NotNull final String value) {
        this.value = value;
    }

    /**
     * Creates a kind from its complete name.
     *
     * @param value segments separated by dots, such as {@code quickfix.imports.add}; case matters
     * @return a kind equal to every other kind of that name
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty, has an empty segment or contains white space
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CodeActionKind of(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        boolean segmentStart = true;
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (Character.isWhitespace(character) || Character.isSpaceChar(character)) {
                throw new IllegalArgumentException("a code action kind has no white space, found some at " + index);
            }
            if (character == '.' && segmentStart) {
                throw new IllegalArgumentException("a code action kind has no empty segment, found one at " + index);
            }
            segmentStart = character == '.';
        }
        if (segmentStart) {
            throw new IllegalArgumentException(value.isEmpty()
                    ? "a code action kind is not empty"
                    : "a code action kind does not end with a dot");
        }
        return new CodeActionKind(value);
    }

    /**
     * Returns the complete name.
     *
     * @return the dot-separated name, never empty
     */
    @NotNull
    @Contract(pure = true)
    public String value() {
        return this.value;
    }

    /**
     * Reports whether another kind is this one or a more specific form of it.
     *
     * <p>Whole segments count: {@code quickfix} contains {@code quickfix} and {@code quickfix.imports.add}, but not
     * {@code quickfixes}.
     *
     * @param other the kind to test
     * @return whether the name of {@code other} equals this one or continues it after a dot
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final CodeActionKind other) {
        Objects.requireNonNull(other, "other");
        return other.value.startsWith(this.value)
                && (other.value.length() == this.value.length() || other.value.charAt(this.value.length()) == '.');
    }

    /**
     * Orders kinds by name.
     *
     * @param other the kind to compare with
     * @return the order of the names as strings, consistent with {@link #equals(Object)}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final CodeActionKind other) {
        return this.value.compareTo(Objects.requireNonNull(other, "other").value);
    }

    /**
     * Compares the names.
     *
     * @param object the value to compare
     * @return {@code true} for a kind of the same name
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof CodeActionKind other && this.value.equals(other.value));
    }

    /**
     * Hashes the name.
     *
     * @return the hash of the name
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.value.hashCode();
    }

    /**
     * Returns the name.
     *
     * @return the same text as {@link #value()}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.value;
    }
}
