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
 * Spells literals, identifiers and Java imports for Java, C, JavaScript, LLVM IR and WebAssembly text backends.
 *
 * <p>Text helpers use a fixed escape set for controls, line separators, invisible formatting characters and
 * bidirectional controls, making generated output deterministic across JDK Unicode revisions. Java and JavaScript guest
 * identifiers use an injective dollar-delimited encoding: distinct guest names cannot silently merge in generated code.
 * Byte-oriented targets reject lone UTF-16 surrogates; backends convert those contract failures through
 * {@link de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics} at the guest span.
 *
 * <p>Literal helpers are stateless and thread-safe. A
 * {@link de.splatgames.aether.nodes.emit.literal.JavaImports} table is mutable and confined to one thread.
 */
package de.splatgames.aether.nodes.emit.literal;
