final OptionKey<Integer> level = OptionKey.value("--opt-level", ValueParser.integer(0, 3))
        .adjacentShort('O')
        .metavar("level")
        .defaultValue(0)
        .help("optimisation level")
        .build();
final OptionSet options = OptionSet.builder()
        .addAll(OptionSet.standard())
        .add(level)
        .build();
