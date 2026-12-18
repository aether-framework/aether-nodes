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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies compact mutable-contract fixtures for individual verifier rules.
 *
 * @param space owning space reported by the fixture
 * @param id wire id
 * @param defaultSeverity default severity
 * @param summary summary, including an intentional {@code null} for V4 tests
 * @param template optional template
 * @param lint optional lint metadata
 * @param retired whether the code is retired
 * @author Erik Pförtner
 * @since 0.1.0
 */
record TestCode(@NotNull CodeSpace space,
        @NotNull String id,
        @NotNull Severity defaultSeverity,
        @Nullable String summary,
        @Nullable MessageTemplate template,
        @Nullable LintInfo lint,
        boolean retired) implements DiagnosticCode {

    /**
     * Returns the test summary, including an intentional null used to verify a broken implementation.
     *
     * @return configured summary
     */
    @NotNull
    @Override
    @SuppressWarnings("DataFlowIssue")
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the wire id required by V6.
     *
     * @return configured id
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
