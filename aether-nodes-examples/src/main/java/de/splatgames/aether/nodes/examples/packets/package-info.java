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
 * Demonstrates an end-to-end packet-layout compiler with a resilient record parser, scoped name resolution, memoized
 * fixed-size queries, mapped Java and class-file emission, compiler-driver integration and three runtime codec delivery
 * patterns.
 *
 * <p>The language accepts {@code struct Name { type field; }} declarations and
 * {@code packet Name = number { type field; }} declarations. Builtin field types are {@code u8}, {@code u16},
 * {@code i32} and {@code i64}; structures may be nested, while packets remain top-level messages.
 *
 * <p>The command-line entry point runs as
 * {@code java -cp ... de.splatgames.aether.nodes.examples.packets.PacketCompiler -o build/generated src}.
 */
package de.splatgames.aether.nodes.examples.packets;
