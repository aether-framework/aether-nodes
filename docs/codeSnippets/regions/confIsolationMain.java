public static void main(@NotNull final String[] args) throws IOException {
    Objects.requireNonNull(args, "args");
    if (args.length != 2) {
        System.err.print("usage: confscript CONF SCRIPT\n");
        System.exit(2);
        return;
    }
    final int status;
    try (ConfIsolation isolation = open(spec().build())) {
        status = isolation.check(Path.of(args[0]), Path.of(args[1]), System.out, System.err);
    }
    System.exit(status);
}
