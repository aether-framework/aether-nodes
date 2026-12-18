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
final ParseOutcome outcome = options.parse(args, environment, workingDirectory, null);
return switch (outcome) {
    case ParseOutcome.Parsed parsed ->
            "level " + parsed.options().get(level) + " inputs " + parsed.options().operands();
    case ParseOutcome.Help help -> "help " + help.level();
    case ParseOutcome.Version _ -> "version";
    case ParseOutcome.Explain explain -> "explain " + explain.code();
    case ParseOutcome.Invalid invalid -> invalid.diagnostics().get(0).message().toPlainString();
};
