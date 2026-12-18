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
 * Compiles Java-like declaration text to JVM descriptors, generic signatures, and resolved type models.
 *
 * <p>{@link de.splatgames.aether.nodes.kit.jvmsig.JavaSignatures} is the fail-fast convenience facade.
 * {@link de.splatgames.aether.nodes.kit.jvmsig.SignatureCompiler} exposes imports, class metadata, source-feature
 * policies, embedded source ranges, contexts, limits, cancellation, and diagnostics. Callers that already resolved
 * types can use {@link de.splatgames.aether.nodes.kit.jvmsig.model.JvmType} and the model builders directly.
 * {@link de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape} accounts for constructor synthetic parameters.
 * Class-header compilation produces {@link de.splatgames.aether.nodes.kit.jvmsig.CompiledClass} views. The reverse
 * direction uses {@link de.splatgames.aether.nodes.kit.jvmsig.print.SignaturePrinter} to render descriptors, models,
 * and raw JVM method signatures as deterministic Java-like text.
 *
 * <p>Public values and compilers are immutable and thread-safe. Builders are mutable, reusable, and confined to one
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.jvmsig.model
 * @see de.splatgames.aether.nodes.kit.jvmsig.print
 */
package de.splatgames.aether.nodes.kit.jvmsig;
