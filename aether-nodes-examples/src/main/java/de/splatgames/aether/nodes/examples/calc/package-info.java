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
 * Demonstrates value parsing, record trees and caller-owned diagnostics with an arithmetic calculator.
 *
 * <p>The shortest example runs as
 * {@code java -cp ... de.splatgames.aether.nodes.examples.calc.Calculator "1 + 2"}.
 * {@link de.splatgames.aether.nodes.examples.calc.CalcInterpreter} evaluates the calculator's record tree under
 * cooperative runtime limits. {@link de.splatgames.aether.nodes.examples.calc.CalcCli} turns the same route into a
 * compiler driver that writes one decimal text resource per valid source file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.examples.calc;
