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

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Says how the fix of a diagnostic appears in an editor. The edit itself always comes from the diagnostic.
 *
 * <p>{@link #of} gives the presentation that every fix has without a {@link QuickFixPolicy}: the message of the
 * suggestion as title, with the new text where it is short, the kind {@link CodeActionKind#QUICK_FIX}, not preferred
 * and not a part of fix-all.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The {@code with} methods return changed copies.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see QuickFixPolicy
 */
@ApiStatus.Experimental
public final class QuickFix {

    /**
     * One-line text shown to the user.
     */
    @NotNull
    private final String title;

    /**
     * Kind inside {@link CodeActionKind#QUICK_FIX}.
     */
    @NotNull
    private final CodeActionKind kind;

    /**
     * Whether the editor may put the fix first.
     */
    private final boolean preferred;

    /**
     * Whether the fix may be applied without anybody looking at it.
     */
    private final boolean fixAll;

    /**
     * Keeps validated parts.
     *
     * @param title the one-line text
     * @param kind the kind
     * @param preferred whether the editor may put the fix first
     * @param fixAll whether the fix is a part of fix-all
     */
    private QuickFix(@NotNull final String title, @NotNull final CodeActionKind kind, final boolean preferred,
                     final boolean fixAll) {
        this.title = title;
        this.kind = kind;
        this.preferred = preferred;
        this.fixAll = fixAll;
    }

    /**
     * Creates the default presentation of a suggestion.
     *
     * <p>The title is the plain message of the suggestion on one line. When the suggestion only replaces one text with
     * another short one, the title also names the new text: it follows a message that does not have it in backquotes,
     * for example {@code a key with a similar name exists: `port`}, and stands alone without a message, for example
     * {@code Change to `port`}. Every other suggestion without a message has a general title.
     *
     * @param suggestion the suggestion of a diagnostic
     * @return a new presentation
     * @throws NullPointerException if {@code suggestion} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static QuickFix of(@NotNull final Suggestion suggestion) {
        Objects.requireNonNull(suggestion, "suggestion");
        return new QuickFix(ActionTitle.of(suggestion), CodeActionKind.QUICK_FIX, false, false);
    }

    /**
     * Returns a copy with another title.
     *
     * @param value the text shown to the user, one line
     * @return a new presentation
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is blank or contains a line break or another control character
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public QuickFix withTitle(@NotNull final String value) {
        return new QuickFix(ActionTitle.require(Objects.requireNonNull(value, "value")), this.kind, this.preferred,
                this.fixAll);
    }

    /**
     * Returns a copy with a more specific kind.
     *
     * @param value {@link CodeActionKind#QUICK_FIX} or a kind inside it, such as {@code quickfix.imports.add}
     * @return a new presentation
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is not inside {@link CodeActionKind#QUICK_FIX}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public QuickFix withKind(@NotNull final CodeActionKind value) {
        Objects.requireNonNull(value, "value");
        if (!CodeActionKind.QUICK_FIX.contains(value)) {
            throw new IllegalArgumentException(
                    "the kind of a quick fix is `quickfix` or starts with `quickfix.`, but it is `" + value + "`");
        }
        return new QuickFix(this.title, value, this.preferred, this.fixAll);
    }

    /**
     * Returns a copy that is, or is not, the obvious choice.
     *
     * <p>Editors put a preferred fix first and may bind it to a key. A correct fix is not always one: granting a
     * permission can be the only way to repair a problem and is still a decision of the user.
     *
     * @param value whether the fix is preferred
     * @return a new presentation
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public QuickFix withPreferred(final boolean value) {
        return new QuickFix(this.title, this.kind, value, this.fixAll);
    }

    /**
     * Returns a copy that is, or is not, a part of fix-all.
     *
     * <p>Editors run fix-all on request or on every save, so nobody looks at the single change. Fix-all leaves a fix
     * out when it changes another file.
     *
     * @param value whether the fix may be applied together with all others
     * @return a new presentation
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public QuickFix withFixAll(final boolean value) {
        return new QuickFix(this.title, this.kind, this.preferred, value);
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
     * Returns the kind.
     *
     * @return {@link CodeActionKind#QUICK_FIX} or a kind inside it
     */
    @NotNull
    @Contract(pure = true)
    public CodeActionKind kind() {
        return this.kind;
    }

    /**
     * Reports whether the fix is the obvious choice.
     *
     * @return {@code false} unless {@link #withPreferred} said otherwise
     */
    @Contract(pure = true)
    public boolean isPreferred() {
        return this.preferred;
    }

    /**
     * Reports whether the fix is a part of fix-all.
     *
     * @return {@code false} unless {@link #withFixAll} said otherwise
     */
    @Contract(pure = true)
    public boolean isFixAll() {
        return this.fixAll;
    }

    /**
     * Compares title, kind and both marks.
     *
     * @param object the value to compare
     * @return {@code true} when every part is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof QuickFix other
                && this.preferred == other.preferred
                && this.fixAll == other.fixAll
                && this.title.equals(other.title)
                && this.kind.equals(other.kind));
    }

    /**
     * Hashes title, kind and both marks.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.title, this.kind, this.preferred, this.fixAll);
    }

    /**
     * Returns the presentation without its title, which can repeat text of the file.
     *
     * @return kind, preference and whether the fix is a part of fix-all
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "QuickFix[" + this.kind + (this.preferred ? ", preferred" : "") + (this.fixAll ? ", fix-all" : "") + "]";
    }
}
