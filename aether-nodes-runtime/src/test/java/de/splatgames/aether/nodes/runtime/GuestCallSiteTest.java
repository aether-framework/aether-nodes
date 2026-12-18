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

package de.splatgames.aether.nodes.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies guest call-site record validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestCallSiteTest {

    @Test
    @DisplayName("a call site accepts empty names and unknown locations")
    void acceptsEmptyNameAndUnknownLocation() {
        final GuestCallSite site = new GuestCallSite("", null);
        assertThat(site).isEqualTo(new GuestCallSite("", null));
    }

    @Test
    @DisplayName("a null callee name is rejected")
    void rejectsNullName() {
        assertThatNullPointerException()
                .isThrownBy(() -> new GuestCallSite(null, null))
                .withMessage("calleeName");
    }
}
