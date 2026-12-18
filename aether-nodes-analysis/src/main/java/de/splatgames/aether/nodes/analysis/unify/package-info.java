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
 * Provides bounded structural unification, inference-variable storage and bidirectional expectations.
 *
 * <p>{@link de.splatgames.aether.nodes.analysis.unify.UnificationTable} stores inference variables and supports
 * stack-disciplined speculative changes. {@link de.splatgames.aether.nodes.analysis.unify.Unifier} applies a language's
 * {@link de.splatgames.aether.nodes.analysis.unify.TypeStructure} without prescribing a type system. Tables, snapshots
 * and unifiers are confined to one thread at a time; result and expectation values are immutable when their type values
 * are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.analysis.unify;
