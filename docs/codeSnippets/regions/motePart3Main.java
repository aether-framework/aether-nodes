public static void main(@NotNull final String[] args) throws IOException {
    Objects.requireNonNull(args, "args");
    final String name = args.length == 0 ? "part3.mote" : args[0];
    final String text = args.length == 0
            ? "var count = 2; while count > 0 { count = count - 1; }"
            : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
    final LanguageResult<SyntaxTree> result = parse(name, text);
    if (result.hasErrors()) {
        System.err.print(result.render());
        System.exit(1);
        return;
    }
    final SyntaxTree tree = result.valueOrThrow();
    System.out.println(SyntaxDump.sexpr(tree.root()));
    System.out.println("lossless: " + tree.text().equals(text));
}
