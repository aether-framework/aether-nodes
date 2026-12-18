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
 * Provides the position-free half of the syntax tree.
 *
 * <p>A green element knows its kind, its width and its children, and nothing about where it sits in a file. That is
 * what lets values be shared across occurrences: a cache interns tokens and small shareable nodes. Absolute positions
 * belong to the red tree, which computes them while walking down.
 *
 * <p>A builder assembles a tree bottom up and can be rewound to a checkpoint, which is how a parser that has read too
 * far reinterprets what it already built. A
 * {@link de.splatgames.aether.nodes.syntax.green.GreenTreeSink} turns parser events and their raw-token buffer into a
 * lossless green tree.
 *
 * <p>Lossless means every UTF-16 code unit of decoded source text is recoverable from the tree, including whitespace,
 * comments and text that failed to parse. The half a caller works with - elements that know where they sit,
 * what contains them and which tree they belong to - is built on these values and computes positions while
 * walking down from a root.
 *
 * <p>Green values and caches are immutable or caller-confined as their type contracts state. Builders and tree sinks
 * are mutable, belong to one thread and are single-use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.syntax.green.GreenNode
 * @see de.splatgames.aether.nodes.syntax.green.GreenCache
 * @see de.splatgames.aether.nodes.syntax.green.GreenBuilder
 * @see de.splatgames.aether.nodes.syntax.green.GreenTreeSink
 */
package de.splatgames.aether.nodes.syntax.green;
