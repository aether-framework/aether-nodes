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
 * Records resilient parser actions as compact events and replays them into application-selected syntax sinks.
 *
 * <p>A {@link de.splatgames.aether.nodes.parse.Parser} is a single-use cursor over significant tokens. Grammars delimit
 * nodes with markers; completion yields immutable {@link de.splatgames.aether.nodes.parse.ParseEvents} that may be
 * replayed repeatedly or concurrently. Trivia remains in the token input and is delivered in source order during
 * replay, preserving a lossless token stream without exposing trivia to grammar decisions. Recovery scopes bound
 * synchronization points, checkpoints make speculative branches reversible, and {@link
 * de.splatgames.aether.nodes.parse.Parsing} drives value or event parsing into immutable results.
 *
 * <p>Parser cursors, markers and sinks are confined to one thread. Options, recorded events, syntax errors and
 * diagnostic code declarations are immutable and thread-safe.
 */
package de.splatgames.aether.nodes.parse;
