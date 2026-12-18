final int[] calls = new int[1];
final Thunk<Long> value = Thunk.of("answer", null, context -> {
    calls[0]++;
    context.step();
    return 42L;
});
final ExecutionContext context = ExecutionContext.builder().build();
return value.force(context) + " " + value.force(context) + " " + calls[0];
