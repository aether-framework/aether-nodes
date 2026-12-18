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
 * Renders diagnostics, measures display text and resolves source provenance for presentation.
 *
 * <p>The package provides the default source-annotated human renderer and its prose layout, compact and semantic
 * renderers, and shared location, width and origin values. Rendered line endings are deterministic and all source
 * positions are derived from the supplied source-map lineage.
 *
 * <!-- @formatter:off -->
 * <p>{@snippet lang=java id=shortRender :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 9), "invalid port");
 * return ShortRenderer.standard().renderToString(DiagnosticList.of(List.of(diagnostic)), sources);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.diagnostic.render;
