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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

/**
 * Verifies configuration-language code declarations, explanations and permanent reservations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfCodesTest {

    @Test
    @DisplayName("the configuration code space matches its lock file and explanation resources")
    void verifiesCodeSpace() {
        CodeSpaceVerifier.assertValid(
                ConfCodes.class,
                Path.of("src/test/resources/aether-codes/CF/ConfCodes.codes"));
    }
}
