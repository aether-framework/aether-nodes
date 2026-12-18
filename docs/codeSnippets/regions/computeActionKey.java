final KeyWriter key = KeyWriter.start("example/compile/v1")
        .put("unit", UnitId.parse("src:main.calc").toWire())
        .put("source", Digest.of(bytes));
options.writeTracked(key);
return key.finish().digest().toHex();
