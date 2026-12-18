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
 * Transforms control-flow graphs into target-neutral structured control flow.
 *
 * <p>The package represents sequencing, labelled blocks and loops, conditional and multi-way branches, block actions,
 * local moves and terminal transfers as a closed {@link de.splatgames.aether.nodes.ir.structure.StructuredNode} tree.
 * Irreducible regions are made structured through a dispatch local by default; bounded node splitting is available
 * when duplicated block emission is preferable. The result remains paired with the unchanged CFG whose blocks it
 * names. {@link de.splatgames.aether.nodes.ir.structure.Structurer} is the entry point.
 */
package de.splatgames.aether.nodes.ir.structure;
