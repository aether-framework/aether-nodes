@NotNull
public static final ConfigSchema SCHEMA = ConfigSchema.builder()
        .table("server", table -> table
                .key("host", ValueTypes.string(), KeyOption.required())
                .key(
                        "port",
                        ValueTypes.integer(1, 65_535),
                        KeyOption.defaultValue(IntegerValue.of(8080))))
        .build();
