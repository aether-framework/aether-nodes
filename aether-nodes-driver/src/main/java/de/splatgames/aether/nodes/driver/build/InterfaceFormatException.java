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

package de.splatgames.aether.nodes.driver.build;

import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Indicates malformed or incompatible serialized interface data.
 *
 * <p>Interface readers and codecs use the exception to reject cache data. The build engine converts it into a corrupt
 * cache miss and recompiles the unit rather than reporting an internal compiler error. Instances suppress stack traces
 * because they describe data validation, not a programming call path. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InterfaceFormatException extends RuntimeException {

    /**
     * Serialization version for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a stackless format rejection.
     *
     * @param message deterministic malformed-data detail
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public InterfaceFormatException(@NotNull final String message) {
        super(Objects.requireNonNull(message, "message"), null, false, false);
    }
}
