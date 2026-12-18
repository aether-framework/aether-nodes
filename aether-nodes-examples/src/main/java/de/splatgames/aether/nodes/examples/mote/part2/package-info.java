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
 * Contains the complete runnable Mote checkpoint at the end of tutorial part two.
 *
 * <p>This copy grows the lexer from {@code mote.part1} into a Pratt expression parser with literals, names, prefix
 * operators, binary precedence and parentheses. The succeeding {@code mote.part3} package deliberately repeats this
 * code while adding statements and control flow; keeping the copies separate lets each checkpoint compile and run
 * alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.examples.mote.part2;
