final Command command = Command.of(program, "-version");
final ExecLimits limits = ExecLimits.defaults()
        .withTimeout(Duration.ofSeconds(10))
        .withMaxOutputBytes(1_048_576);
try (CancellationSource source = CancellationSource.create()) {
    final ExecResult result = Exec.run(command, limits, source.token());
    return switch (result.outcome()) {
        case ExecOutcome.Exited(final int code) -> "exited " + code;
        case ExecOutcome.TimedOut _ -> "timed out";
        case ExecOutcome.Cancelled _ -> "cancelled";
        case ExecOutcome.OutputLimitExceeded _ -> "too much output";
        case ExecOutcome.FailedToStart(final StartFailure reason, _) -> "not started: " + reason;
    };
}
