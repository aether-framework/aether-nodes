return switch (result) {
    case IsolationResult.Completed<Integer> completed -> "completed " + completed.value();
    case IsolationResult.GuestFailure<Integer> _ -> "guest failure";
    case IsolationResult.BudgetExceeded<Integer> exceeded -> "budget " + exceeded.kind();
    case IsolationResult.LimitExceeded<Integer> exceeded -> "limit " + exceeded.limit();
    case IsolationResult.Cancelled<Integer> _ -> "cancelled";
    case IsolationResult.WorkerFailed<Integer> failed -> "worker " + failed.failure();
};
