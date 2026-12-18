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
 * Provides an immutable JSON model, bounded reader, pull tokens, and deterministic streaming writer.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readJson :
 * final JsonParseResult result = Json.read("{\"host\":\"example.org\",\"port\":8080}");
 * if (result.error() != null) {
 *     return "invalid configuration: " + result.error().message().toPlainString();
 * }
 * if (result.valueOrThrow() instanceof JsonObject config && config.find("port") instanceof JsonNumber port) {
 *     return "port " + port.intValueExact();
 * }
 * return "no port";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reading and limits</h2>
 * {@link de.splatgames.aether.nodes.json.Json#read(String)} returns either a value or the first structured error.
 * {@link de.splatgames.aether.nodes.json.JsonLimits} defaults to 512 open containers, 67,108,864 UTF-16 input units,
 * 1,024 characters per number, and duplicate-name rejection. Reader overloads accept cooperative cancellation and
 * strict
 * UTF-8 input. Malformed content remains a result; {@link de.splatgames.aether.nodes.json.Json#parse(String)} is the
 * explicit fail-fast convenience.
 *
 * <h2>Numbers and values</h2>
 * {@link de.splatgames.aether.nodes.json.JsonNumber} retains its validated decimal lexeme, so reading and writing never
 * round. Explicit conversions choose exact integer, exact decimal, or binary floating-point semantics. All value kinds
 * are immutable and thread-safe; object iteration and output preserve insertion order while object equality ignores it.
 *
 * <h2>Writing</h2>
 * {@link de.splatgames.aether.nodes.json.JsonWriter} writes one compact or pretty document through a checked state
 * machine. Model serialization, equality, hashing, and reading are iterative and support deep input without consuming
 * the
 * Java call stack.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.json.codec.JsonCodec
 */
package de.splatgames.aether.nodes.json;
