final DeferredValue url = DeferredValue.of(context -> {
    final ConfigValue host = context.lookup(ConfigPath.of("server", "host"));
    final ConfigValue port = context.lookup(ConfigPath.of("server", "port"));
    if (host instanceof StringValue(final String h) && port instanceof IntegerValue(final long p)) {
        return StringValue.of("http://" + h + ":" + p);
    }
    return UnknownValue.of("server.host or server.port is not available");
});
final ResolveOptions options = ResolveOptions.builder().forceDeferred(false).build();
final ResolvedConfig resolved = LayeredConfig.builder()
        .set(Layer.DEFAULT, ConfigPath.of("server", "url"), url, null)
        .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
        .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
        .build()
        .resolve(options)
        .configOrThrow();
// resolved.value(ConfigPath.of("server", "url")) -> DeferredValue[site=null]
