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
