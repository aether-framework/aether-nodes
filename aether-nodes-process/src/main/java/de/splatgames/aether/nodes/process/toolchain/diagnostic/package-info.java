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
 * Parses bounded external-tool diagnostics and maps their positions back to guest source.
 *
 * <h2>Parsing tool output</h2>
 * GNU-style text, GCC JSON embedded in standard error, and SARIF 2.1.0 are available through
 * {@link de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers}. A parser returns typed diagnostics
 * in tool order plus a count of non-blank lines or structured entries that it could not interpret:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseToolOutput :
 * final ParsedToolOutput output = DiagnosticParsers.gnuText().parse(stderr, null);
 * final List<String> lines = new ArrayList<>();
 * for (final ToolDiagnostic diagnostic : output.diagnostics()) {
 *     lines.add(diagnostic.severity() + " " + diagnostic.location() + " " + diagnostic.message());
 * }
 * return lines;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Malformed output is data, not API misuse. Parsers reject malformed structured values, preserve surrounding text
 * where possible, and keep fixed bounds on nesting and related messages. Column units remain explicit because byte,
 * display, UTF-16, and Unicode-code-point columns are not interchangeable.
 *
 * <h2>Mapping locations</h2>
 * {@link de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames} assigns opaque names suitable for
 * generated {@code #line} directives. A mapper can attribute such a name to its complete guest line without trusting
 * the spelling as a path:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=mapLocation :
 * final PresumedNames.Builder names = PresumedNames.builder();
 * final String key = names.register(unit);
 * final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);
 * return mapper.map(ToolLocation.of(key, line, 0, ToolLocation.ColumnKind.UNKNOWN));
 * }
 * <!-- @formatter:on -->
 *
 * <p>When generated text and a generated source map are supplied, the standard mapper first resolves line directives,
 * then converts known column units before asking the generated map for a precise guest span. Ambiguous display columns
 * fall back to a complete presumed guest line. A physical generated-file position has no whole-line fallback.
 *
 * <h2>Thread safety</h2>
 * Parser, diagnostic, presumed-name, line-directive, and standard mapper values are immutable and thread-safe. Builder
 * instances are reusable but confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.process.toolchain.diagnostic;
