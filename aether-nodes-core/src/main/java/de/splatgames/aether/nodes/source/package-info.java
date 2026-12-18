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
 * Provides source units, their identities and the lineage of everything a compiler reads.
 *
 * <p>A unit is one body of text with an origin: a file that was read, content that was included, or text an expansion
 * produced. A span locates text inside one unit. Origins and compact segment tables map generated text back to the
 * spellings it was copied from, to synthesized anchors and to hygiene-resolution sites, so a position in expanded text
 * can always be traced to the characters a user actually wrote.
 *
 * <p>The parts live one package down: {@link de.splatgames.aether.nodes.source.text} for text, lines and ranges,
 * {@link de.splatgames.aether.nodes.source.load} for turning bytes into text, and
 * {@link de.splatgames.aether.nodes.source.hygiene} for the hygiene hook.
 *
 * <p>{@link de.splatgames.aether.nodes.source.ExpansionBuilder} records copied, synthesized and scratch-backed
 * spellings for text or virtual expansion units. Location queries walk the resulting provenance in either direction,
 * while ordered line-remap tables compute presentation-only presumed positions without changing source spans.
 *
 * <p>Value types in the package are immutable and thread-safe. {@link de.splatgames.aether.nodes.source.SourceMap}
 * serializes additions and sweeping while serving ordinary reads from lock-free published storage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.source.SourceMap
 * @see de.splatgames.aether.nodes.source.Span
 * @see de.splatgames.aether.nodes.source.ExpansionBuilder
 */
package de.splatgames.aether.nodes.source;
