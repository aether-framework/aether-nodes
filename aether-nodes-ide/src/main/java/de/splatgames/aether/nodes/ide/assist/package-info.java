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
 * Defines code actions: the changes an editor offers at a place, and what a language says about them.
 *
 * <p>Every fix that a diagnostic carries is offered without any code. A
 * {@link de.splatgames.aether.nodes.ide.assist.QuickFixPolicy} decides how these fixes are presented, and a
 * {@link de.splatgames.aether.nodes.ide.assist.CodeActionProvider} adds actions of the language itself. Nothing here
 * changes a file: the result is a {@link de.splatgames.aether.nodes.ide.WorkspaceEdit} that the editor applies when the
 * user picks the action.
 *
 * <p>Values are immutable and thread-safe. Implementations of the two interfaces must be thread-safe.
 */
package de.splatgames.aether.nodes.ide.assist;
