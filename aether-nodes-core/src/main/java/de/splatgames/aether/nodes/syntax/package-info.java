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
 * Provides positioned cursors over immutable lossless syntax trees.
 *
 * <p>A {@link de.splatgames.aether.nodes.syntax.SyntaxTree} binds a position-independent green root to an optional
 * source unit. Nodes, tokens and trivia expose half-open UTF-16 ranges, source spans, navigation, offset lookup and
 * deterministic dumps without adding positions to the shared green values. Trivia attachment between adjacent tokens is
 * selected by a {@link de.splatgames.aether.nodes.syntax.TriviaPolicy};
 * {@link de.splatgames.aether.nodes.syntax.SyntaxVerifier} reports lossless and structural problems as values.
 *
 * <p>Tree values are immutable and thread-safe. Red nodes and tokens are transient value cursors created during
 * navigation; callers retain a {@link de.splatgames.aether.nodes.syntax.SyntaxNodePtr} rather than caching cursors
 * across tree revisions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.syntax.SyntaxTree
 * @see de.splatgames.aether.nodes.syntax.SyntaxNode
 * @see de.splatgames.aether.nodes.syntax.SyntaxDump
 * @see de.splatgames.aether.nodes.syntax.TriviaPolicy
 */
package de.splatgames.aether.nodes.syntax;
