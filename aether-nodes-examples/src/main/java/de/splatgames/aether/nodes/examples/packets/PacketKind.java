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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import org.jetbrains.annotations.NotNull;

/**
 * Declares the token and recovery-node vocabulary of the packet-layout language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum PacketKind implements KindDeclaration {

    // @formatter:off
    // @start region="packetKinds"
    /**
     * Structure declaration keyword.
     */
    STRUCT(KindSpec.keyword("struct")),

    /**
     * Packet declaration keyword.
     */
    PACKET(KindSpec.keyword("packet")),

    /**
     * ASCII identifier token.
     */
    IDENT(KindSpec.token().withDisplay("identifier")),

    /**
     * Unsigned integer token.
     */
    NUMBER(KindSpec.token().withDisplay("number")),

    /**
     * Opening layout brace.
     */
    L_BRACE(KindSpec.fixed("{")),

    /**
     * Closing layout brace.
     */
    R_BRACE(KindSpec.fixed("}")),

    /**
     * Field terminator.
     */
    SEMI(KindSpec.fixed(";")),

    /**
     * Packet-id assignment token.
     */
    EQ(KindSpec.fixed("=")),

    /**
     * Preserved whitespace trivia.
     */
    WHITESPACE(KindSpec.trivia()),

    /**
     * Preserved line comment.
     */
    COMMENT(KindSpec.comment()),

    /**
     * Token retaining an unrecognized source character.
     */
    UNKNOWN(KindSpec.errorToken()),

    /**
     * Required end-of-input token.
     */
    EOF(KindSpec.eof()),

    /**
     * Required parser recovery node.
     */
    ERROR(KindSpec.errorNode());
    // @end
    // @formatter:on

    /**
     * Enum-to-kind binding and complete vocabulary.
     */
    @NotNull
    static final EnumKinds<PacketKind> KINDS = EnumKinds.of(PacketKind.class);

    /**
     * Immutable declaration properties copied into the registry.
     */
    @NotNull
    private final KindSpec spec;

    /**
     * Creates one packet-language kind declaration.
     *
     * @param spec the immutable kind properties
     */
    PacketKind(@NotNull final KindSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns properties copied into the packet-language registry.
     *
     * @return the immutable kind specification
     */
    @NotNull
    @Override
    public KindSpec spec() {
        return this.spec;
    }
}
