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
 * Provides executable language properties and bounded reproduction failures for generated and fuzzed tests.
 *
 * <p>{@link de.splatgames.aether.nodes.testkit.invariant.Invariant} is the composable property abstraction,
 * {@link de.splatgames.aether.nodes.testkit.invariant.Invariants} supplies checks for syntax, diagnostics, formatting,
 * round trips and incremental equivalence, and
 * {@link de.splatgames.aether.nodes.testkit.invariant.InvariantViolation} carries stable bounded failure context.
 *
 * <p>Values and supplied invariant implementations are immutable. Factory-built invariants are thread-safe when their
 * caller-supplied functions are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.invariant;
