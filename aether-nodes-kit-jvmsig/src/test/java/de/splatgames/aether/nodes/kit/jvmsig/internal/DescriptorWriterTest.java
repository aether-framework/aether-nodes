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

package de.splatgames.aether.nodes.kit.jvmsig.internal;

import de.splatgames.aether.nodes.kit.jvmsig.ConstructorShape;
import de.splatgames.aether.nodes.kit.jvmsig.model.ArrayType;
import de.splatgames.aether.nodes.kit.jvmsig.model.Parameter;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies flat descriptor writing, primitive slot widths, and synthetic constructor prefixes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DescriptorWriterTest {

    @Test
    @DisplayName("primitive and reference slot widths match the JVM")
    void slotWidthsMatchJvm() {
        assertAll(
                () -> assertThat(DescriptorWriter.slots(PrimitiveType.VOID)).isZero(),
                () -> assertThat(DescriptorWriter.slots(PrimitiveType.INT)).isEqualTo(1),
                () -> assertThat(DescriptorWriter.slots(PrimitiveType.LONG)).isEqualTo(2),
                () -> assertThat(DescriptorWriter.slots(PrimitiveType.DOUBLE)).isEqualTo(2),
                () -> assertThat(DescriptorWriter.slots(ArrayType.of(PrimitiveType.LONG, 1))).isEqualTo(1));
    }

    @Test
    @DisplayName("method descriptors include only the selected synthetic constructor prefix")
    void methodDescriptorsIncludeSyntheticPrefix() {
        final List<Parameter> parameters = List.of(new Parameter(PrimitiveType.INT, "a"));

        assertAll(
                () -> assertThat(DescriptorWriter.methodDescriptor(
                        null, null, parameters, PrimitiveType.VOID)).isEqualTo("(I)V"),
                () -> assertThat(DescriptorWriter.methodDescriptor(
                        ConstructorShape.PLAIN, null, parameters, PrimitiveType.VOID)).isEqualTo("(I)V"),
                () -> assertThat(DescriptorWriter.methodDescriptor(
                        ConstructorShape.INNER, ClassDesc.of("E"), parameters, PrimitiveType.VOID))
                        .isEqualTo("(LE;I)V"),
                () -> assertThat(DescriptorWriter.methodDescriptor(
                        ConstructorShape.ENUM, null, parameters, PrimitiveType.VOID))
                        .isEqualTo("(Ljava/lang/String;II)V"));
    }

    @Test
    @DisplayName("descriptor slot counts include synthetic parameters but exclude this")
    void descriptorSlotsCountSyntheticParameters() {
        final List<Parameter> parameters = List.of(
                new Parameter(PrimitiveType.LONG, null),
                new Parameter(PrimitiveType.INT, null));

        assertAll(
                () -> assertThat(DescriptorWriter.descriptorSlots(null, parameters)).isEqualTo(3),
                () -> assertThat(DescriptorWriter.descriptorSlots(ConstructorShape.PLAIN, parameters)).isEqualTo(3),
                () -> assertThat(DescriptorWriter.descriptorSlots(ConstructorShape.INNER, parameters)).isEqualTo(4),
                () -> assertThat(DescriptorWriter.descriptorSlots(ConstructorShape.ENUM, parameters)).isEqualTo(5));
    }
}
