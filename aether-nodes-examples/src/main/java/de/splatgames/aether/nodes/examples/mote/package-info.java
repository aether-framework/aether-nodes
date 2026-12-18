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
 * Implements the complete Mote tutorial language.
 *
 * <p>The grammar accepts top-level function declarations and statements. Expressions include literals, names, calls,
 * prefix and binary operators, assignment, blocks, conditionals and loops. Blocks and complete files evaluate to their
 * last bare expression, or unit when there is none. A block, conditional or loop ends a statement without a semicolon,
 * so a following expression starts the next statement. {@code let} creates an immutable binding and {@code var} creates
 * a mutable binding. Function parameters are immutable; a repeated parameter name replaces the earlier parameter, and
 * functions may refer to top-level bindings.
 *
 * <p>The checkpoint packages {@code mote.part1} through {@code mote.part4} deliberately repeat the growing lexer and
 * parser so each tutorial part remains a complete runnable program. The final implementation succeeds those checkpoints
 * from part five onward: diagnostics and recovery, typed views and checks, evaluation, tests and bounded embedding are
 * added without changing the final syntax.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.examples.mote;
