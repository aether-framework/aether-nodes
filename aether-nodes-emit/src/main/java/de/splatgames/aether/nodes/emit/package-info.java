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
 * Writes generated text while retaining links to source spans.
 *
 * <p>Generated offsets and columns count UTF-16 code units. Generated offsets and lines are zero-based throughout the
 * Java API. A generated mapping covers a half-open offset range. Source-map exporters convert those coordinates to the
 * convention of their target format: Source Map v3 keeps zero-based lines and columns, while SMAP uses one-based lines.
 * LF, CRLF and lone CR are recognized as line terminators; U+0085, U+2028 and U+2029 remain ordinary content.
 * JavaScript source-map consumers instead treat U+2028 and U+2029 as line breaks, so JavaScript text must escape
 * those characters before it is mapped. {@link de.splatgames.aether.nodes.emit.CodeWriter} also prints
 * {@link de.splatgames.aether.nodes.format.Doc} values while turning source annotations into generated mappings.
 *
 * <p>{@link de.splatgames.aether.nodes.emit.CodeWriter} is confined to one thread. Immutable option, mapping and output
 * map values are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.emit;
