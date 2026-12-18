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
import org.jetbrains.annotations.NotNull;

/**
 * Models a diagnostic-code enum before any constants have been allocated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
enum EmptyCodes implements DiagnosticCode {
    ;

    /**
     * Placeholder space needed only to satisfy the SPI on an enum with no instances.
     */
    private static final CodeSpace SPACE = CodeSpace.numeric("ZE").build();

    /**
     * Cannot be invoked because the enum has no constants.
     *
     * @return no value
     * @throws AssertionError on every invocation
     */
    @NotNull
    @Override
    public String id() {
        throw new AssertionError("empty enum has no id");
    }

    /**
     * Cannot be invoked because the enum has no constants.
     *
     * @return no value
     * @throws AssertionError on every invocation
     */
    @NotNull
    @Override
    public CodeSpace space() {
        throw new AssertionError("empty enum has no space: " + SPACE);
    }

    /**
     * Cannot be invoked because the enum has no constants.
     *
     * @return no value
     * @throws AssertionError on every invocation
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        throw new AssertionError("empty enum has no severity");
    }

    /**
     * Cannot be invoked because the enum has no constants.
     *
     * @return no value
     * @throws AssertionError on every invocation
     */
    @NotNull
    @Override
    public String summary() {
        throw new AssertionError("empty enum has no summary");
    }
}
