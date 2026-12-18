return RecyclePolicy.afterTasks(500)
        .orAge(Duration.ofMinutes(10))
        .orHeapAbove(0.7);
