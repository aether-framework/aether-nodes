public static void main(@NotNull final String[] args) throws IOException {
    Objects.requireNonNull(args, "args");
    final String name = args.length == 0 ? "fib.mote" : args[0];
    final String text = args.length == 0
            ? FIBONACCI
            : Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
    final Outcome outcome = run(name, text, LIMITS);
    System.out.print(outcome.output());
    if (outcome.succeeded() && !outcome.isUnit()) {
        System.out.println(MoteInterpreter.show(Objects.requireNonNull(outcome.value())));
    }
    if (!outcome.succeeded()) {
        System.err.print(outcome.rendered());
        System.exit(1);
    }
}
