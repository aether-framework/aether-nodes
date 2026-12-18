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

package de.splatgames.aether.nodes.json.rpc.endpoint;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Observes one incoming JSON-RPC notification.
 *
 * <p>The endpoint invokes notification handlers on its single dispatcher in message arrival order and never
 * concurrently
 * with another handler or dispatch filter. A failure is traced as {@code AN0948} and otherwise ignored because a
 * notification has no response. A {@link VirtualMachineError} instead terminates the endpoint as a fatal failure.
 * Implementations may rely on dispatcher confinement unless called independently by application code.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IncomingNotification
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface NotificationHandler {

    /**
     * Handles one notification without producing a protocol response.
     *
     * @param notification the immutable notification view
     */
    void handle(@NotNull final IncomingNotification notification);
}
