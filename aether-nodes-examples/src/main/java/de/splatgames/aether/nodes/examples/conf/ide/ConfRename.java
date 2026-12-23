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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.nodes.ide.rename.RenameTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Renames the macro under the caret in every file that shares it.
 *
 * <p>Sections and keys have no rename, because the schema fixes their names.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see ConfMacros
 */
final class ConfRename implements RenameProvider {

    /**
     * Creates the stateless provider.
     */
    ConfRename() {
    }

    // @formatter:off
    // @start region="confRename"
    /**
     * Offers the macro name at the caret.
     *
     * @param context the active request context
     * @param offset the UTF-16 caret offset
     * @return the name, or {@code null} when no macro name stands there
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    @Override
    public RenamePreparation prepare(@NotNull final FeatureContext context, final int offset) {
        final ConfMacros.Mention macro = ConfMacros.at(context, offset);
        return macro == null ? null : RenameTarget.of(macro.place().range());
    }

    /**
     * Replaces the name wherever it is written, or refuses a name that is invalid or in use.
     *
     * @param context the active request context
     * @param target the name that {@link #prepare} found
     * @param newName the name that the user typed
     * @return an edit with every place, or a refusal
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public RenameResult rename(@NotNull final FeatureContext context,
                               @NotNull final RenameTarget target,
                               @NotNull final String newName) {
        if (!ConfMacros.isName(newName)) {
            return RenameRefusal.of("`" + newName + "` is not a macro name");
        }
        final String oldName = target.placeholder();
        final WorkspaceEdit.Builder edit = WorkspaceEdit.builder();
        for (final ConfMacros.Mention macro : ConfMacros.inConnectedFiles(context)) {
            if (macro.name().equals(newName)) {
                return RenameRefusal.of("the macro `" + newName + "` is already used")
                        .withPlace(macro.place());
            }
            if (macro.name().equals(oldName)) {
                edit.replace(macro.place().file(), macro.place().range(), newName);
            }
        }
        return RenameResult.of(edit.build());
    }
    // @end
    // @formatter:on
}
