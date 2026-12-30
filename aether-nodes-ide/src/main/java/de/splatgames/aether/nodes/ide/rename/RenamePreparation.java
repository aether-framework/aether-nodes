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

import org.jetbrains.annotations.ApiStatus;

/**
 * Answers the check before a rename: the name to edit, or the reason why it cannot be renamed.
 *
 * <p>The permitted set is closed forever, so an exhaustive switch needs no {@code default} branch. A place without any
 * name is neither of the two; {@link RenameProvider#prepare} returns {@code null} for it.
 *
 * <h2>Thread safety</h2>
 * Both kinds of answer are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see RenameResult
 */
@ApiStatus.Experimental
public sealed interface RenamePreparation permits RenameTarget, RenameRefusal {
}
