public static final class WordCount implements IsolatedTask<String, Integer> {

    public WordCount() {
    }

    @NotNull
    @Override
    public JsonCodec<String> inputCodec() {
        return JsonCodecs.STRING;
    }

    @NotNull
    @Override
    public JsonCodec<Integer> outputCodec() {
        return JsonCodecs.INT;
    }

    @NotNull
    @Override
    public Integer run(@NotNull final String input, @NotNull final TaskContext context) {
        for (int index = 0; index < input.length(); index++) {
            context.budget().step();
        }
        return input.length();
    }
}
