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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestClock;
import de.splatgames.aether.nodes.runtime.capability.GuestEnvironment;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import de.splatgames.aether.nodes.runtime.capability.GuestRandom;
import de.splatgames.aether.nodes.runtime.capability.GuestResources;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Map;

/**
 * Supplies standard-capability examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CapabilitySnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CapabilitySnippets() {
    }

    /**
     * Grants all standard capability interfaces and uses accounted output.
     *
     * @return the literal output and granted-type count
     */
    @NotNull
    public static String grantStandardCapabilities() {
        // @formatter:off
        // @start region="grantStandardCapabilities"
        final StringBuilder sink = new StringBuilder();
        final CapabilitySet capabilities = CapabilitySet.builder()
                .grant(GuestClock.class, GuestClock.fixed(Instant.EPOCH))
                .grant(GuestRandom.class, GuestRandom.seeded(42L))
                .grant(GuestOutput.class, GuestOutput.to(sink))
                .grant(GuestEnvironment.class, GuestEnvironment.of(Map.of("MODE", "test")))
                .grant(GuestResources.class, GuestResources.of(ResourceResolvers.denyAll()))
                .build();
        final ExecutionContext context = ExecutionContext.builder().capabilities(capabilities).build();
        context.capabilities().require(GuestOutput.class).write("ok", context);
        return sink + " " + capabilities.types().size();
        // @end
        // @formatter:on
    }

    /**
     * Draws literal values from two generators with the same deterministic seed.
     *
     * @return the first long, bounded integer and following double
     */
    @NotNull
    public static String seededGuestRandom() {
        // @formatter:off
        // @start region="seededGuestRandom"
        final GuestRandom longs = GuestRandom.seeded(42L);
        final GuestRandom derived = GuestRandom.seeded(42L);
        return longs.nextLong() + " " + derived.nextInt(10) + " " + derived.nextDouble();
        // @end
        // @formatter:on
    }
}
