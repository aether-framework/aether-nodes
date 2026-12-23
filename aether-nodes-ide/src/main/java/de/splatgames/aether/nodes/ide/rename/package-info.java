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

/**
 * Renames what a name stands for, with a check before the user types and a refusal that says why.
 *
 * <p>A language registers a {@link de.splatgames.aether.nodes.ide.rename.RenameProvider}. It answers a check with a
 * {@link de.splatgames.aether.nodes.ide.rename.RenameTarget} and a rename with one edit for all files, and either of
 * them with a {@link de.splatgames.aether.nodes.ide.rename.RenameRefusal}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see de.splatgames.aether.nodes.ide.Analysis#prepareRename
 * @see de.splatgames.aether.nodes.ide.Analysis#rename
 */
package de.splatgames.aether.nodes.ide.rename;
