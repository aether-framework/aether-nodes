try (RunningProcess process =
             Exec.start(Command.of(program, "-version"), ExecLimits.defaults(), Streams.capture())) {
    final ExecResult result = process.await(Duration.ofSeconds(10));
    if (result == null) {
        return "still running";
    }
    return "exit " + result.outcome();
}
