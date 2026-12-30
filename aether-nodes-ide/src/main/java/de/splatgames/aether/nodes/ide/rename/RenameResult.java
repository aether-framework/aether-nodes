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

package de.splatgames.aether.nodes.ide.rename;

import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.internal.OneLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Answers a rename: every change it needs, or the reason why it does not happen.
 *
 * <p>There is nothing in between. A rename that cannot change every place refuses. The permitted set is closed forever,
 * so an exhaustive switch needs no {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Both kinds of answer are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RenamePreparation
 */
@ApiStatus.Experimental
public sealed interface RenameResult permits RenameResult.Edits, RenameRefusal {

    /**
     * Answers with the changes of the rename.
     *
     * @param edit all changes in all files
     * @return the answer, without a notice
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Edits of(@NotNull final WorkspaceEdit edit) {
        return new Edits(Objects.requireNonNull(edit, "edit"), null);
    }

    /**
     * Holds all changes of a rename, and possibly something the user should know about it.
     *
     * <p>An answer of {@link de.splatgames.aether.nodes.ide.Analysis#rename} has an empty edit only when the new name
     * equals the old one. A provider never returns an empty edit.
     *
     * <h2>Thread safety</h2>
     * Instances are immutable and thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    final class Edits implements RenameResult {

        /**
         * All changes in all files.
         */
        @NotNull
        private final WorkspaceEdit edit;

        /**
         * One line for the user, or {@code null}.
         */
        @Nullable
        private final String notice;

        /**
         * Retains validated parts.
         *
         * @param edit all changes in all files
         * @param notice one line for the user, or {@code null}
         */
        private Edits(@NotNull final WorkspaceEdit edit, @Nullable final String notice) {
            this.edit = edit;
            this.notice = notice;
        }

        /**
         * Copies the answer with a notice for the user.
         *
         * <p>The rename succeeds all the same. A notice names what the edit cannot reach and the user has to look at,
         * for example that code outside these files, which reads the name as text, is not changed. A place in the
         * files that cannot be changed is no notice but a {@link RenameRefusal}. The language server shows the notice
         * after it has sent the edit.
         *
         * @param text one line for the user
         * @return a copy with the notice
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalArgumentException if {@code text} is blank, or has a line break or another control character
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "_ -> new", pure = true)
        public Edits withNotice(@NotNull final String text) {
            Objects.requireNonNull(text, "text");
            return new Edits(this.edit, OneLine.require("the notice of a rename", text));
        }

        /**
         * Returns the changes.
         *
         * @return all changes in all files
         */
        @NotNull
        @Contract(pure = true)
        public WorkspaceEdit edit() {
            return this.edit;
        }

        /**
         * Returns the notice for the user.
         *
         * @return one line that is not blank, or {@code null} when there is nothing to say
         */
        @Nullable
        @Contract(pure = true)
        public String notice() {
            return this.notice;
        }

        /**
         * Compares edit and notice.
         *
         * @param object the value to compare
         * @return {@code true} when both are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object object) {
            return this == object || (object instanceof Edits other
                    && this.edit.equals(other.edit)
                    && Objects.equals(this.notice, other.notice));
        }

        /**
         * Hashes edit and notice.
         *
         * @return a deterministic hash
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return this.edit.hashCode() * 31 + Objects.hashCode(this.notice);
        }

        /**
         * Returns the number of changed files, never the notice, because it can repeat a name of the file.
         *
         * @return a description such as {@code Edits[2 files, notice=false]}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "Edits[" + this.edit.files().size() + " files, notice=" + (this.notice != null) + "]";
        }
    }
}
