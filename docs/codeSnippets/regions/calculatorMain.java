public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    final String input = args.length == 0 ? "1 + 2 * (3 - -4)" : String.join(" ", args);
    final LanguageResult<Long> result = evaluate(input);
    if (result.hasErrors()) {
        result.printDiagnostics();
        System.exit(1);
    }
    IO.println(result.value());
}
