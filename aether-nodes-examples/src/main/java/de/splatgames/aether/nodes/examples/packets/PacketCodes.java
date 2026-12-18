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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import org.jetbrains.annotations.NotNull;

/**
 * Declares stable diagnostics owned by the packet-layout example language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
enum PacketCodes implements CodeDeclaration {

    /**
     * Reports a packet declaration used as a field type.
     */
    PACKET_AS_FIELD(CodeSpec.of(
            "PC0001", Severity.ERROR, "packet used as a field type",
            "packet {name} cannot be used as a field type")),

    /**
     * Reports a packet identifier outside the supported signed-integer range.
     */
    PACKET_ID_RANGE(CodeSpec.of(
            "PC0002", Severity.ERROR, "packet id out of range",
            "packet id must be between 0 and 2147483647")),

    /**
     * Reports a packet identifier already owned by an earlier packet declaration.
     */
    DUPLICATE_PACKET_ID(CodeSpec.of(
            "PC0003", Severity.ERROR, "duplicate packet id",
            "packet id {id} is already used by {name}")),

    /**
     * Reports a source name that cannot be emitted safely as generated Java.
     */
    RESERVED_NAME(CodeSpec.of(
            "PC0004", Severity.ERROR, "name not usable in generated Java",
            "{name} cannot name a {role} in the generated Java")),

    /**
     * Reports a fixed layout whose byte count exceeds the supported integer range.
     */
    LAYOUT_TOO_LARGE(CodeSpec.of(
            "PC0005", Severity.ERROR, "layout too large",
            "{name} is larger than 2147483647 bytes")),

    /**
     * Reports a layout whose generated record constructor exceeds the JVM parameter-slot limit.
     */
    TOO_MANY_COMPONENT_SLOTS(CodeSpec.of(
            "PC0006", Severity.ERROR, "too many record component slots",
            "{name} has more than 254 record component slots"));

    /**
     * Code-space policy initialized after all enum constants.
     */
    @NotNull
    static final CodeSpace SPACE = CodeSpace.numeric("PC")
            .displayName("Packets")
            .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
            .build();

    /**
     * Immutable declaration metadata stored without reading {@link #SPACE}.
     */
    @NotNull
    private final CodeSpec spec;

    /**
     * Stores one immutable packet diagnostic specification.
     *
     * @param spec the declaration metadata
     */
    PacketCodes(@NotNull final CodeSpec spec) {
        this.spec = spec;
    }

    /**
     * Returns immutable declaration metadata.
     *
     * @return the configured specification
     */
    @NotNull
    @Override
    public CodeSpec spec() {
        return this.spec;
    }

    /**
     * Returns the packet-language code space.
     *
     * @return the shared code-space policy
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return SPACE;
    }

    /**
     * Returns the stable wire identifier for concise logs.
     *
     * @return the configured identifier
     */
    @NotNull
    @Override
    public String toString() {
        return this.spec.id();
    }
}
