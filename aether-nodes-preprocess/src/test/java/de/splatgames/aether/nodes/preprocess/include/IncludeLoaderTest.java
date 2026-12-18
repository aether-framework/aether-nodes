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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that include loaders remain usable as one-method callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludeLoaderTest {

    @Test
    @DisplayName("a method reference implements the single loader callback")
    void acceptsMethodReference() {
        final IncludeLoader<String> loader = IncludeLoaderTest::load;

        assertThat(loader).isNotNull();
    }

    /**
     * Supplies a valid callback target without invoking the override-only API from the test.
     *
     * @param unit the unit supplied by resolution
     * @param diagnostics the run collector
     * @param cancellation the effective cancellation signal
     * @return a parse value with no requests
     */
    @NotNull
    private static IncludeParse<String> load(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation) {
        return new IncludeParse<>(unit.name(), List.of());
    }
}
