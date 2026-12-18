final SyntaxSink<Integer> sink = new CountingSink();
return events.replay(sink);
