final DeferredValue url = DeferredValue.of(context -> {
    final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
    final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
    if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
        return StringValue.of("http://" + h + ":" + p);
    }
    return UnknownValue.of("server.host or server.port is not available");
});
