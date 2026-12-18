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
 * Defines the immutable diagnostic and the values it is built from.
 *
 * <p>A diagnostic is a value, not a printed line: a severity, an optional code, a structured message, labelled source
 * spans, notes and machine-applicable suggestions. Nothing here emits, renders or reads a resource; collection and
 * presentation consume the model separately, which is what lets the same diagnostic reach a terminal, an editor and a
 * test unchanged.
 *
 * <p>The parts live one package down: {@link de.splatgames.aether.nodes.diagnostic.message} for the message and its
 * typed arguments, {@link de.splatgames.aether.nodes.diagnostic.code} for codes and the spaces that allocate them, and
 * {@link de.splatgames.aether.nodes.diagnostic.suggest} for fixes.
 *
 * <p>A diagnostic may omit a code and every source label. When labels are present, the first primary label is its
 * anchor; later primary and secondary labels remain ordered supporting information. Notes and help are flat children,
 * while suggestions each represent one non-overlapping edit alternative.
 *
 * <p>Built values are immutable and thread-safe. Builders are single-threaded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=reportError :
 * final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected a number"))
 *         .primary(span, "not a number")
 *         .help("write an integer literal")
 *         .build();
 * return diagnostic.toString();
 * }
 * <!-- @formatter:on -->
 */
package de.splatgames.aether.nodes.diagnostic;
