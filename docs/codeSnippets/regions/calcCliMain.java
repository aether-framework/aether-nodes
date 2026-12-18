public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    DriverMain.exit(driver(), args);
}
