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
 * Provides typed, immutable views over positioned lossless syntax nodes.
 *
 * <p>A language defines a view as a single-component record over a
 * {@link de.splatgames.aether.nodes.syntax.SyntaxNode}. Default accessors keep child navigation concise and represent
 * missing or malformed structure with {@code null} or an empty list. A
 * {@link de.splatgames.aether.nodes.syntax.view.ViewType} describes kind-safe wrapping, while a
 * {@link de.splatgames.aether.nodes.syntax.view.ViewPtr} retains the descriptor beside a syntax-node pointer.
 *
 * <p>View descriptors and pointers are immutable and thread-safe. A view record is likewise immutable and thread-safe
 * when its only state is its syntax node.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.syntax.view.AstView
 * @see de.splatgames.aether.nodes.syntax.view.ViewType
 * @see de.splatgames.aether.nodes.syntax.view.ViewPtr
 */
package de.splatgames.aether.nodes.syntax.view;
