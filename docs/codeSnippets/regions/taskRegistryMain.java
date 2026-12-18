WorkerMain.serve(TaskRegistry.builder()
        .add("wordCount", WordCount::new)
        .build(), args);
