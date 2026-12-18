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

package de.splatgames.aether.nodes.driver.report;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation and value semantics of reporting-tool descriptors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ToolDescriptorTest {

    @Test
    @DisplayName("stores complete absolute tool metadata")
    void storesCompleteMetadata() {
        final URI uri = URI.create("https://example.test/compiler");
        final ToolDescriptor descriptor = new ToolDescriptor("Mini Compiler", "1.2.3", uri);

        assertAll(
                () -> assertThat(descriptor.name()).isEqualTo("Mini Compiler"),
                () -> assertThat(descriptor.version()).isEqualTo("1.2.3"),
                () -> assertThat(descriptor.informationUri()).isEqualTo(uri),
                () -> assertThat(descriptor).isEqualTo(new ToolDescriptor("Mini Compiler", "1.2.3", uri)),
                () -> assertThat(descriptor).isNotEqualTo(new ToolDescriptor("Other", "1.2.3", uri)));
    }

    @Test
    @DisplayName("permits absent optional metadata and hashes it deterministically")
    void permitsAbsentOptionalMetadata() {
        final ToolDescriptor descriptor = new ToolDescriptor("a", null, null);

        assertAll(
                () -> assertThat(descriptor.version()).isNull(),
                () -> assertThat(descriptor.informationUri()).isNull(),
                () -> assertThat(descriptor.hashCode()).isEqualTo(93_217));
    }

    @Test
    @DisplayName("rejects a null or empty tool name")
    void rejectsInvalidName() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ToolDescriptor(null, null, null))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ToolDescriptor("", null, null))
                        .withMessageContaining("name"));
    }

    @Test
    @DisplayName("rejects empty versions and relative information URIs")
    void rejectsInvalidOptionalMetadata() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ToolDescriptor("tool", "", null))
                        .withMessageContaining("version"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new ToolDescriptor("tool", null, URI.create("docs/tool")))
                        .withMessageContaining("absolute"));
    }
}
