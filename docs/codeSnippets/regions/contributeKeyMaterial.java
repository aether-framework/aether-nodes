final KeyContributor contributor = (options, key) ->
        key.put("example/target-triple", "x86_64-unknown-linux-gnu");
final KeyWriter key = KeyWriter.start("example/compile/v1");
contributor.contribute(OptionSet.standard().defaults(), key);
return key.finish().digest().toHex();
