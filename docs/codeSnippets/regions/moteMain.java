public static void main(@NotNull final String[] args) throws IOException {
    Objects.requireNonNull(args, "args");
    if (args.length == 2 && "--explain".equals(args[0])) {
        final String explanation = explain(args[1]);
        if (explanation == null) {
            System.err.println("no explanation for " + args[1]);
            System.exit(1);
            return;
        }
        System.out.print(explanation);
        return;
    }
    final String name = args.length == 0 ? "<input>" : args[0];
    final String text = args.length == 0
            ? "1 + * 3"
            : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
    final LanguageResult<SyntaxTree> result = parse(name, text);
    if (result.hasErrors()) {
        System.err.print(result.render());
        System.exit(1);
        return;
    }
    System.out.println(SyntaxDump.sexpr(result.valueOrThrow().root()));
}
