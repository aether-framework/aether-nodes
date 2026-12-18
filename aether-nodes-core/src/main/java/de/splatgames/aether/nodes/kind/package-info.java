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
 * Provides open syntax-kind registries, enum bindings, registry-bound sets and vocabulary snapshots.
 *
 * <p>Each language creates an isolated, append-only
 * {@link de.splatgames.aether.nodes.kind.KindRegistry}; no global kind namespace exists. Enums implementing
 * {@link de.splatgames.aether.nodes.kind.KindDeclaration} provide a convenient
 * closed declaration surface and retain exhaustive switches while plugins can append kinds directly. Dense ids remain
 * stable for a registry's lifetime. {@link de.splatgames.aether.nodes.kind.KindSet} and
 * {@link de.splatgames.aether.nodes.kind.Vocabulary} are immutable snapshots, so later registration never changes
 * existing membership or lookup results. Registries and immutable values are thread-safe; vocabulary builders are
 * confined to one thread.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=declareEnum :
 * @SuppressWarnings("ImmutableEnumChecker")
 * enum CalcKind implements KindDeclaration {
 *
 *     NUMBER(KindSpec.token().withDisplay("number")),
 *
 *     PLUS(KindSpec.fixed("+")),
 *
 *     MINUS(KindSpec.fixed("-")),
 *
 *     STAR(KindSpec.fixed("*")),
 *
 *     L_PAREN(KindSpec.fixed("(")),
 *
 *     R_PAREN(KindSpec.fixed(")")),
 *
 *     LET(KindSpec.keyword("let")),
 *
 *     WHITESPACE(KindSpec.trivia()),
 *
 *     UNKNOWN(KindSpec.errorToken()),
 *
 *     EOF(KindSpec.eof()),
 *
 *     BINARY(KindSpec.node()),
 *
 *     ERROR(KindSpec.errorNode());
 *
 *     static final EnumKinds<CalcKind> KINDS = EnumKinds.of(CalcKind.class);
 *
 *     @NotNull
 *     private final KindSpec spec;
 *
 *     CalcKind(@NotNull final KindSpec spec) {
 *         this.spec = spec;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public KindSpec spec() {
 *         return this.spec;
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kind.KindRegistry
 * @see de.splatgames.aether.nodes.kind.EnumKinds
 */
package de.splatgames.aether.nodes.kind;
