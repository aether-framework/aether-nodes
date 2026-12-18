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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies integration-specific action-key contributions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyContributorTest {

    @Test
    @DisplayName("a contributor writes fields into the action key")
    void contributesFieldsToTheKey() throws Exception {
        final ParsedOptions options = OptionSet.standard().defaults();
        final KeyContributor contributor = (ignored, key) -> key.put("test/target", "x86_64");
        final KeyWriter actualWriter = KeyWriter.start("test/v1");
        contributor.contribute(options, actualWriter);
        final ActionKey actual = actualWriter.finish();
        final ActionKey expected = KeyWriter.start("test/v1").put("test/target", "x86_64").finish();
        final ActionKey empty = KeyWriter.start("test/v1").finish();
        assertAll(
                () -> assertThat(actual).isEqualTo(expected),
                () -> assertThat(actual).isNotEqualTo(empty));
    }

    @Test
    @DisplayName("a contributor propagates checked exceptions unchanged")
    void propagatesCheckedExceptions() {
        final IOException failure = new IOException("toolchain unavailable");
        final KeyContributor contributor = (options, key) -> {
            throw failure;
        };
        assertThatThrownBy(() -> contributor.contribute(
                OptionSet.standard().defaults(), KeyWriter.start("test/v1")))
                .isSameAs(failure);
    }
}
