@NotNull
static final OptionKey<String> PACKAGE = OptionKey.value("--package", PacketCompiler::parsePackage)
        .defaultValue("generated.packets")
        .metavar("name")
        .help("package of the generated codecs")
        .build();

@NotNull
static final OptionKey<Boolean> SIZES_CLASS = OptionKey.flag("--sizes-class")
        .help("also emit a class file with the fixed sizes")
        .build();
