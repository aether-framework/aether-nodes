final LayeredConfig.Builder config = LayeredConfig.builder();
config.define(Definition.builder(
                ConfigPath.of("server", "url"),
                DeferredValue.of(context -> {
                    final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
                    final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
                    if (host instanceof StringValue(final String name)
                            && port instanceof IntegerValue(final long number)) {
                        return StringValue.of("http://" + name + ":" + number);
                    }
                    return UnknownValue.of("server.host or server.port is not available");
                }))
        .layer(SYSTEM)
        .priority(Priority.LOWEST)
        .description("derived from server.host and server.port")
        .build());
