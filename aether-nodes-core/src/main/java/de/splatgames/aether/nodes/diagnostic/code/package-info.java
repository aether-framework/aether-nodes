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
 * Provides diagnostic codes and the spaces that allocate them.
 *
 * <p>A code is the stable name of one diagnostic: it outlives every rewording of the message and is what a suppression,
 * a documentation page and a test refer to. A code space owns a range of codes, states their form, and validates that
 * a code belongs to it before it is ever emitted. Lint metadata says which codes a user may raise, lower or silence,
 * and an explanation source says where a long-form explanation of a code is found. A registry joins several spaces for
 * deterministic id, lint-name and lint-group lookup.
 *
 * <p>Every built value in the package is immutable and thread-safe; builders are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode
 * @see de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration
 * @see de.splatgames.aether.nodes.diagnostic.code.CodeSpec
 * @see de.splatgames.aether.nodes.diagnostic.code.CodeSpace
 * @see de.splatgames.aether.nodes.diagnostic.code.LintInfo
 * @see de.splatgames.aether.nodes.diagnostic.code.CodeRegistry
 */
package de.splatgames.aether.nodes.diagnostic.code;
