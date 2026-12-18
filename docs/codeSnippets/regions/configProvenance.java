final SourceMap sources = SourceMap.create();
final var systemFile = sources.addRoot(SourceText.of("system.conf", "port=8080\n"));
final var userFile = sources.addRoot(SourceText.of("user.conf", "port=9090\n"));
final Layer system = Layer.of("system", 0);
final Layer user = Layer.of("user", 10);
final Definition systemPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(8080))
        .layer(system)
        .site(Span.of(systemFile.id(), 0, 9))
        .build();
final Definition userPort = Definition.builder(ConfigPath.of("port"), IntegerValue.of(9090))
        .layer(user)
        .site(Span.of(userFile.id(), 0, 9))
        .build();
final ConfigProvenance provenance = LayeredConfig.builder()
        .define(systemPort)
        .define(userPort)
        .build()
        .resolve()
        .configOrThrow()
        .find(ConfigPath.of("port"))
        .provenance();
final List<String> explanation = provenance.describe(sources);
// explanation.get(0) -> set at user.conf:1:1 (layer user, priority NORMAL(0))
// explanation.get(1) -> overrides at system.conf:1:1 (layer system, priority NORMAL(0))
