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
 * Provides shape-generic, iterative tree traversal and identity-keyed side data.
 *
 * <p>A tree is any object graph described by a {@link de.splatgames.aether.nodes.tree.TreeShape}. Traversals use
 * explicit stacks rather than the Java call stack, preserve child order and support cooperative cancellation. Immutable
 * {@link de.splatgames.aether.nodes.tree.ParentMap} instances and frozen
 * {@link de.splatgames.aether.nodes.tree.NodeMap} instances are thread-safe. Cursors, iterators, visitor paths and
 * mutable node maps are confined to one thread. Memoized {@link de.splatgames.aether.nodes.tree.Attribute}
 * instances follow the same confinement rule and retain computed nodes until reset.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.tree;
