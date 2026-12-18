final CapabilitySet capabilities = CapabilitySet.builder()
        .grant(Greeter.class, (@NotNull final String name) -> "hello " + name)
        .build();
return capabilities.require(Greeter.class).greet("guest") + ", granted " + capabilities.types().size();
