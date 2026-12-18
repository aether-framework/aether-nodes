@NotNull
static final OptionKey<Target> TARGET = OptionKey.value("--target", ValueParser.choice(Target.class))
        .defaultValue(Target.WASM)
        .help("wasm, c or native")
        .build();
