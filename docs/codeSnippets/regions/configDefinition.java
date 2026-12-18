final Layer user = Layer.of("user", 10);
final Definition definition = Definition.builder(ConfigPath.of("server", "port"), IntegerValue.of(8080))
        .layer(user)
        .priority(Priority.of(5))
        .description("command line flag --port")
        .build();
// definition.operation() -> SET
// definition.sequence()  -> -1
