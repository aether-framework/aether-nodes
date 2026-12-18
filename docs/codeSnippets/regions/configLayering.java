final Layer system = Layer.of("system", 0);
final Layer user = Layer.of("user", 10);
final ResolvedConfig resolved = LayeredConfig.builder()
        .set(system, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
        .set(system, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
        .set(user, ConfigPath.of("server", "port"), IntegerValue.of(9090), null)
        .build()
        .resolve()
        .configOrThrow();
// resolved.string("server", "host")  -> localhost
// resolved.integer("server", "port") -> 9090
