public static void main(@NotNull final String[] args) {
    Objects.requireNonNull(args, "args");
    try (MoteSandbox sandbox = new MoteSandbox(UNTRUSTED)) {
        print(sandbox.run("width * height", Map.of("width", 6L, "height", 7L)));
        print(sandbox.run("while true { }", Map.of()));
        print(sandbox.run("fn down(n: Int): Int { down(n + 1) } down(0)", Map.of()));
        print(sandbox.run("while true { print(1); }", Map.of()));
        print(sandbox.run("width = 1;", Map.of("width", 6L)));
    }
    final ExecutionLimits deadline = UNTRUSTED
            .withMaxSteps(Long.MAX_VALUE)
            .withDeadline(Duration.ofMillis(200L));
    try (MoteSandbox sandbox = new MoteSandbox(deadline)) {
        print(sandbox.run("while true { }", Map.of()));
    }
}

private static void print(@NotNull final MoteRunner.Outcome outcome) {
    if (outcome.succeeded()) {
        System.out.println(MoteInterpreter.show(Objects.requireNonNull(outcome.value())));
    } else {
        System.out.print(outcome.rendered());
    }
}
