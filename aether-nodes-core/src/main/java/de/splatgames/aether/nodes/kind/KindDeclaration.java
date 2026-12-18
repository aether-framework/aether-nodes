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

package de.splatgames.aether.nodes.kind;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the name and properties of one enum-backed syntax kind.
 *
 * <h2>Usage</h2>
 * An enum implements the interface and stores one immutable {@link KindSpec} per constant. {@link Enum#name()} supplies
 * {@link #name()} without an additional implementation. A static {@link EnumKinds} binding declared after the constants
 * registers the complete enum and preserves exhaustive enum switches.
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
 * <h2>Registration contract</h2>
 * The declaration name must match {@code [A-Za-z_][A-Za-z0-9_]{0,127}}. Registration calls {@link #spec()} exactly
 * once per constant before acquiring the registry's writer lock. The method must return a non-null value and must not
 * read the enum's own binding field because that field is still being initialized when {@link EnumKinds#of(Class)} is
 * used from a static initializer. An exception thrown by {@code spec()} propagates without partially registering the
 * enum.
 *
 * <h2>Thread safety</h2>
 * Implementations are enum constants and are expected to return immutable specifications. Clients implement the
 * interface as a declaration SPI but call the resulting {@link EnumKinds} binding rather than invoking declarations
 * through the declaration interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EnumKinds
 * @see KindSpec
 */
@ApiStatus.OverrideOnly
public interface KindDeclaration {

    /**
     * Returns the stable registry name of the declaration.
     *
     * <p>{@link Enum#name()} satisfies the name contract for enum implementations.
     *
     * @return the ASCII declaration name
     */
    @NotNull
    @Contract(pure = true)
    String name();

    /**
     * Returns the immutable properties copied into the registered syntax kind.
     *
     * @return the non-null specification for the enum constant
     */
    @NotNull
    @Contract(pure = true)
    KindSpec spec();
}
