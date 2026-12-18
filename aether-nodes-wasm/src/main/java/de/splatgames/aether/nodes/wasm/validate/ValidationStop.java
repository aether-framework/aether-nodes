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

package de.splatgames.aether.nodes.wasm.validate;

/**
 * Stops a validation call after its error cap or a hard validator resource limit is reached.
 *
 * <p>The singleton exception is stackless and carries no module data. Only the top-level module driver catches it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValidationStop extends RuntimeException {

    /**
     * Serialization compatibility identifier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Shared immutable control-flow signal.
     */
    static final ValidationStop INSTANCE = new ValidationStop();

    /**
     * Creates the stackless singleton.
     */
    private ValidationStop() {
        super(null, null, false, false);
    }
}
