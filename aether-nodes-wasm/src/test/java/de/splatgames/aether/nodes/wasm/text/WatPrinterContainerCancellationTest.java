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

package de.splatgames.aether.nodes.wasm.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

/**
 * Verifies cancellation polling for empty recursion groups and custom sections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatPrinterContainerCancellationTest {

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("polls for empty recursion groups")
    void pollsForEmptyRecursionGroups() throws IOException {
        WatPrinterFieldCancellationFixtures.assertPollsBeyondEntry(
                WatPrinterFieldCancellationFixtures.emptyRecursionGroups());
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS)
    @DisplayName("polls for empty custom sections")
    void pollsForEmptyCustomSections() throws IOException {
        WatPrinterFieldCancellationFixtures.assertPollsBeyondEntry(
                WatPrinterFieldCancellationFixtures.emptyCustomSections());
    }
}
