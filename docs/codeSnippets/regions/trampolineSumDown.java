final ExecutionContext context = ExecutionContext.builder()
        .limits(ExecutionLimits.UNLIMITED)
        .build();
final long[] state = {1_000L, 0L};
final AtomicReference<BounceStep<Long>> step = new AtomicReference<>();
step.set(ignored -> {
    state[1] += state[0]--;
    return state[0] == 0L ? Bounce.done(state[1]) : Bounce.more(step.get());
});
final Long result = Trampoline.run(Bounce.more(step.get()), context);
return result + " after " + context.stepsUsed() + " steps";
