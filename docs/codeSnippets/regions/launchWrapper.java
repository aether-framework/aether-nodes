return LaunchWrapper.command(
        "bwrap",
        "--ro-bind", "/", "/",
        "--unshare-net",
        "--die-with-parent",
        "--");
