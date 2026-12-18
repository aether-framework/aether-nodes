final ConfigSchema schema = ConfigSchema.builder()
        .table("server", table -> table
                .key("host", ValueTypes.string(), KeyOption.required())
                .key("port", ValueTypes.integer(1, 65_535), KeyOption.defaultValue(IntegerValue.of(8080))))
        .build();
final ResolvedConfig config = LayeredConfig.builder()
        .defineAll(schema.defaults())
        .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
        .build()
        .resolve()
        .configOrThrow();
final ValidationResult result = schema.validate(config);
// result.hasErrors()                 -> false
// config.integer("server", "port")   -> 8080
