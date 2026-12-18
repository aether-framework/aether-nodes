final String threadName = Parsing.onLargeStack(8L << 20,
        () -> Thread.currentThread().getName());
return threadName.startsWith("aether-nodes-large-stack-");
