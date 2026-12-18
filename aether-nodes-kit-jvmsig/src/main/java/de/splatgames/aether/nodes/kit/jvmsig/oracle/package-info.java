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
 * Describes classes referenced by JVM signature models without prescribing how an embedder finds them.
 *
 * <p>An oracle answer is {@link de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus#PRESENT} when the class is
 * described, {@link de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus#ABSENT} when the source authoritatively
 * excludes it, and {@link de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus#UNKNOWN} when the source cannot
 * decide. Built-in oracles cover the running platform, an explicit class loader, fixed metadata, class-file bytes,
 * bounded caching, and ordered composition.
 *
 * <p>Implementations are thread-safe and deterministic for their lifetime. The class-file oracle is the only built-in
 * implementation that never loads a class.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle
 */
package de.splatgames.aether.nodes.kit.jvmsig.oracle;
