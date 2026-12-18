public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    System.exit(LspLauncher.launch(args, server().build()));
}
