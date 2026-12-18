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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.jvm.line.LineMapper;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;

/**
 * Locates internal line sessions while keeping recorder operations out of the public sealed strategy hierarchy.
 *
 * <p>The public permitted classes install their nestmate accessor during class initialization. The no-line strategy is
 * recognized directly and never requires installation. Installation is synchronized and first-wins because both
 * stateful permitted classes install the same exhaustive accessor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineSession
 */
@ApiStatus.Internal
public final class LineSessions {

    /**
     * Accessor installed by the stateful permitted strategy classes.
     */
    @Nullable
    private static volatile Function<LineMapper, LineSession> accessor;

    /**
     * Prevents construction of the bridge.
     */
    private LineSessions() {
        throw new AssertionError("no instances");
    }

    /**
     * Installs the first permitted-class accessor and ignores later equivalent installations.
     *
     * @param candidate the exhaustive strategy-to-session accessor
     * @throws NullPointerException if {@code candidate} is {@code null}
     */
    public static synchronized void install(@NotNull final Function<LineMapper, LineSession> candidate) {
        Objects.requireNonNull(candidate, "accessor");
        if (LineSessions.accessor == null) {
            LineSessions.accessor = candidate;
        }
    }

    /**
     * Returns the mutable session behind a stateful line mapper.
     *
     * @param mapper the public strategy value
     * @return the mapper's stable session, or {@code null} for {@link LineMapper.None}
     * @throws NullPointerException if {@code mapper} is {@code null}
     * @throws IllegalStateException if a stateful permitted class did not install its accessor
     */
    @Nullable
    public static LineSession of(@NotNull final LineMapper mapper) {
        Objects.requireNonNull(mapper, "mapper");
        if (mapper instanceof LineMapper.None) {
            return null;
        }
        final Function<LineMapper, LineSession> installed = LineSessions.accessor;
        if (installed == null) {
            throw new IllegalStateException("stateful LineMapper did not install its internal session accessor");
        }
        final LineSession session = installed.apply(mapper);
        if (session == null) {
            throw new IllegalStateException("stateful LineMapper has no internal line session");
        }
        return session;
    }
}
