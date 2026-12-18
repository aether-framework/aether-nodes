final AtomicReference<Thunk<Long>> self = new AtomicReference<>();
final Thunk<Long> loop = Thunk.of("loop", null, context -> self.get().force(context));
self.set(loop);
try {
    loop.force(ExecutionContext.builder().build());
    return "unexpected";
} catch (final ThunkCycleDetected cycle) {
    return cycle.getMessage() + " " + cycle.chain().size();
}
