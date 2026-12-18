final ConfigSchema pluginSchema = ConfigSchema.builder()
        .key("plugin", ValueTypes.table(TableSchema.builder()
                .additionalKeys(ValueTypes.any())
                .build()))
        .build();
final ValidationResult pluginResult = pluginSchema.validate(config, ValidationOptions.partial());
final ValidationResult coreResult = coreSchema.validate(pluginResult.remainder());
// pluginResult.remainder().find(ConfigPath.of("server", "port")) -> present
// coreResult.hasErrors()                                         -> false
