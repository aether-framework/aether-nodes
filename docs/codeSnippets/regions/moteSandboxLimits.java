@NotNull
public static final ExecutionLimits UNTRUSTED = ExecutionLimits.RESTRICTIVE
        .withMaxSteps(100_000L)
        .withMaxCallDepth(200)
        .withMaxOutputChars(4_096L)
        .withDeadline(Duration.ofSeconds(2L));
