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

import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Offers one change that the user can pick.
 *
 * <p>An action either carries its edit or computes it later. {@link #of} is right for nearly everything. Use
 * {@link #lazy} when computing the edit costs more than offering the action, such as an edit in many files: the
 * action then carries a string, and {@link CodeActionProvider#resolve} turns it into the edit once the user has
 * picked the action. So exactly one of {@link #edit()} and {@link #data()} is present.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The {@code with} methods return changed copies.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see CodeActionProvider
 */
public final class CodeAction {

    /**
     * Largest length of {@link #data()} in UTF-16 units. The data travels to the editor and back.
     */
    @ApiStatus.Internal
    public static final int MAX_DATA_LENGTH = 4_096;

    /**
     * One-line text shown to the user.
     */
    @NotNull
    private final String title;

    /**
     * Purpose of the action.
     */
    @NotNull
    private final CodeActionKind kind;

    /**
     * Change of the action; absent exactly when {@link #data} is present.
     */
    @Nullable
    private final WorkspaceEdit edit;

    /**
     * Key of an edit that is computed later; absent exactly when {@link #edit} is present.
     */
    @Nullable
    private final String data;

    /**
     * Whether the editor may put the action first.
     */
    private final boolean preferred;

    /**
     * Diagnostics that the action repairs.
     */
    @NotNull
    private final List<FileDiagnostic> solved;

    /**
     * Keeps validated parts.
     *
     * @param title the one-line text
     * @param kind the purpose
     * @param edit the change, or {@code null} for a lazy action
     * @param data the key of a lazy action, or {@code null}
     * @param preferred whether the editor may put the action first
     * @param solved an owned immutable list of repaired diagnostics
     */
    private CodeAction(@NotNull final String title, @NotNull final CodeActionKind kind,
                       @Nullable final WorkspaceEdit edit, @Nullable final String data, final boolean preferred,
                       @NotNull final List<FileDiagnostic> solved) {
        this.title = title;
        this.kind = kind;
        this.edit = edit;
        this.data = data;
        this.preferred = preferred;
        this.solved = solved;
    }

    /**
     * Creates an action that carries its edit.
     *
     * @param title the text shown to the user, one line
     * @param kind the purpose of the action
     * @param edit the change
     * @return a new action that is not preferred and names no diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code title} is blank or contains a line break or another control character,
     *         or if {@code edit} is empty
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static CodeAction of(@NotNull final String title, @NotNull final CodeActionKind kind,
                                @NotNull final WorkspaceEdit edit) {
        ActionTitle.require(Objects.requireNonNull(title, "title"));
        Objects.requireNonNull(kind, "kind");
        if (Objects.requireNonNull(edit, "edit").isEmpty()) {
            throw new IllegalArgumentException("a code action changes something, but its edit is empty");
        }
        return new CodeAction(title, kind, edit, null, false, List.of());
    }

    /**
     * Creates an action whose edit is computed when the user picks it.
     *
     * @param title the text shown to the user, one line
     * @param kind the purpose of the action
     * @param data what {@link CodeActionProvider#resolve} needs to compute the edit; it is stored in the editor, so it
     *         contains no secret
     * @return a new action that is not preferred and names no diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code title} is blank or contains a line break or another control character,
     *         or if {@code data} is longer than {@value #MAX_DATA_LENGTH} units
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static CodeAction lazy(@NotNull final String title, @NotNull final CodeActionKind kind,
                                  @NotNull final String data) {
        ActionTitle.require(Objects.requireNonNull(title, "title"));
        Objects.requireNonNull(kind, "kind");
        if (Objects.requireNonNull(data, "data").length() > MAX_DATA_LENGTH) {
            throw new IllegalArgumentException(
                    "the data of a code action has " + data.length() + " units, more than " + MAX_DATA_LENGTH);
        }
        return new CodeAction(title, kind, null, data, false, List.of());
    }

    /**
     * Returns a copy that is, or is not, the obvious choice.
     *
     * <p>Editors put a preferred action first and may bind it to a key, so mark one only when nothing about it is a
     * decision of the user.
     *
     * @param value whether the action is preferred
     * @return a new action
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeAction withPreferred(final boolean value) {
        return new CodeAction(this.title, this.kind, this.edit, this.data, value, this.solved);
    }

    /**
     * Returns a copy that names the diagnostics it repairs.
     *
     * @param diagnostics the repaired diagnostics; they replace the present ones
     * @return a new action
     * @throws NullPointerException if the list or an element is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public CodeAction withSolved(@NotNull final List<FileDiagnostic> diagnostics) {
        return new CodeAction(this.title, this.kind, this.edit, this.data, this.preferred,
                List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics")));
    }

    /**
     * Returns the text shown to the user.
     *
     * @return one non-blank line
     */
    @NotNull
    @Contract(pure = true)
    public String title() {
        return this.title;
    }

    /**
     * Returns the purpose of the action.
     *
     * @return the kind given at creation
     */
    @NotNull
    @Contract(pure = true)
    public CodeActionKind kind() {
        return this.kind;
    }

    /**
     * Returns the change.
     *
     * @return a non-empty edit, or {@code null} for an action created by {@link #lazy}
     */
    @Nullable
    @Contract(pure = true)
    public WorkspaceEdit edit() {
        return this.edit;
    }

    /**
     * Returns what the provider needs to compute the edit.
     *
     * @return the data of an action created by {@link #lazy}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String data() {
        return this.data;
    }

    /**
     * Reports whether the action is the obvious choice.
     *
     * @return {@code false} unless {@link #withPreferred} said otherwise
     */
    @Contract(pure = true)
    public boolean isPreferred() {
        return this.preferred;
    }

    /**
     * Returns the diagnostics that the action repairs.
     *
     * @return an unmodifiable list, empty unless {@link #withSolved} named some
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FileDiagnostic> solved() {
        return this.solved;
    }

    /**
     * Compares every part.
     *
     * @param object the value to compare
     * @return {@code true} when title, kind, edit, data, preference and repaired diagnostics are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof CodeAction other
                && this.title.equals(other.title)
                && this.kind.equals(other.kind)
                && Objects.equals(this.edit, other.edit)
                && Objects.equals(this.data, other.data)
                && this.preferred == other.preferred
                && this.solved.equals(other.solved));
    }

    /**
     * Hashes title, kind, edit and data. Preference and diagnostics never tell two actions of one answer apart.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.title, this.kind, this.edit, this.data);
    }

    /**
     * Returns the shape of the action. The title and the data are left out, because they can repeat text of the file.
     *
     * @return kind, preference, edit counts and the number of repaired diagnostics
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "CodeAction[" + this.kind + (this.preferred ? ", preferred" : "") + ", "
                + (this.edit == null ? "lazy" : this.edit.toString()) + ", solves " + this.solved.size() + "]";
    }
}
