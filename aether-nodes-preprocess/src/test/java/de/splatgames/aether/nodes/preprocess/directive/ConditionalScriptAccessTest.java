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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalScript;
import de.splatgames.aether.nodes.source.SourceMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that engine tests outside the harness package can materialize compact scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalScriptAccessTest {

    @Test
    @DisplayName("materialized scripts are available outside the internal harness package")
    void materializedScriptsAreAvailableOutsideInternalHarnessPackage() {
        final ConditionalScript.BuiltFrame root = ConditionalScript.parse("T{F}").build(SourceMap.create());

        assertAll(
                () -> assertThat(root.items()).hasSize(2),
                () -> assertThat(root.items().getFirst()).isInstanceOf(ConditionalScript.BuiltDirective.class),
                () -> assertThat(root.items().get(1)).isInstanceOf(ConditionalScript.BuiltInclude.class));
    }
}
