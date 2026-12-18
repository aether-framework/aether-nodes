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
 * Defines explicit Java-to-JSON conversion contracts, relative pointers, and stackless shape failures.
 *
 * <p>Applications implement {@link de.splatgames.aether.nodes.json.codec.JsonCodec} for their records, compose the
 * built-in codecs of {@link de.splatgames.aether.nodes.json.codec.JsonCodecs}, and read members with
 * {@link de.splatgames.aether.nodes.json.codec.JsonFields}. Every mismatch is a
 * {@link de.splatgames.aether.nodes.json.codec.JsonDecodeException} whose
 * {@link de.splatgames.aether.nodes.json.codec.JsonPointer} remains relative to the value passed to the outermost
 * decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.json.JsonObject.Builder
 */
package de.splatgames.aether.nodes.json.codec;
