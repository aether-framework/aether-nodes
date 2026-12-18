final BlockCall call = new BlockCall(
        new BlockId(3),
        List.of(new ValueId(4), new ValueId(5)));
return call.target() + ":" + call.arguments().size();
