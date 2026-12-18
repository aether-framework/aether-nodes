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
 * Provides stable paths to named items in immutable syntax trees.
 *
 * <p>An item is a syntax node selected by a language-specific policy, such as a section, declaration or configuration
 * entry. Its anchor records the item kind, stable name and same-name occurrence within each enclosing item. This path
 * remains useful after offsets move, while a position-based pointer remains tied to one tree shape.
 *
 * <p>Anchor ids and completed maps are immutable and thread-safe. Policies are supplied by callers and are invoked on
 * one thread while a map is built. The complete facility is experimental.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.syntax.anchor.AnchorPolicy
 * @see de.splatgames.aether.nodes.syntax.anchor.AnchorId
 * @see de.splatgames.aether.nodes.syntax.anchor.AnchorMap
 */
package de.splatgames.aether.nodes.syntax.anchor;
