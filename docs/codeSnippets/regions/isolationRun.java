final IsolationResult<Integer> result = Isolation.run(WordCount.class, "some input");
if (result instanceof IsolationResult.Completed<Integer> completed) {
    return completed.value();
}
return -1;
