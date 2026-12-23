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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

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
public sealed interface RenameResult permits RenameResult.Edits, RenameRefusal {

    /**
     * Answers with the changes of the rename.
     *
     * @param edit all changes in all files
     * @return the answer
     * @throws NullPointerException if {@code edit} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static RenameResult of(@NotNull final WorkspaceEdit edit) {
        return new Edits(edit);
    }

    /**
     * Holds all changes of a rename.
     *
     * <p>An answer of {@link de.splatgames.aether.nodes.ide.Analysis#rename} has an empty edit only when the new name
     * equals the old one. A provider never returns an empty edit.
     *
     * @param edit all changes in all files
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Edits(@NotNull WorkspaceEdit edit) implements RenameResult {

        /**
         * Rejects a missing edit.
         *
         * @throws NullPointerException if {@code edit} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Edits {
            Objects.requireNonNull(edit, "edit");
        }
    }
}
