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

package de.splatgames.aether.nodes.runtime.capability;

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resource-resolver capability wrapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestResourcesTest {

    @Test
    @DisplayName("a resource capability returns the identical resolver and describes only its type")
    void wrapsResolverByIdentity() {
        final ResourceResolver resolver = ResourceResolvers.inMemory(Map.of("/a.txt", "x"));
        final GuestResources resources = GuestResources.of(resolver);

        assertAll(
                () -> assertThat(resources.resolver()).isSameAs(resolver),
                () -> assertThat(resources.toString())
                        .isEqualTo("GuestResources.of(" + resolver.getClass().getName() + ")"));
    }

    @Test
    @DisplayName("the resource factory rejects a null resolver by parameter name")
    void rejectsNullResolver() {
        assertThatNullPointerException().isThrownBy(() -> GuestResources.of(null)).withMessage("resolver");
    }
}
