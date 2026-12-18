/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import { deepStrictEqual, equal, match } from 'node:assert/strict';
import { chmodSync, mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import * as path from 'node:path';
import { test } from 'node:test';

import {
    Environment,
    SERVER_JAR_NAME,
    configurationString,
    javaExecutableName,
    locateJar,
    locateJava,
    parseJavaFeatureVersion,
    probeJava,
    realEnvironment
} from '../server';

const EXTENSION_PATH = '/repo/editors/vscode';

/** Creates an executable launcher that writes one supplied version line to standard error. */
function versionLauncher(version: string): { readonly executable: string; readonly remove: () => void } {
    const directory = mkdtempSync(path.join(__dirname, 'java-launcher-'));
    const executable = path.join(directory, 'java');
    writeFileSync(executable, `#!/bin/sh\nprintf '%s\\n' '${version}' >&2\n`, 'utf8');
    chmodSync(executable, 0o755);
    return {
        executable,
        remove: (): void => rmSync(directory, { recursive: true, force: true })
    };
}

/** Creates an injected lookup environment with only the named files. */
function environment(
    files: readonly string[],
    env: Readonly<Record<string, string | undefined>> = {},
    platform: NodeJS.Platform = 'linux',
    extensionPath: string = EXTENSION_PATH
): Environment {
    const present = new Set(files);
    return {
        platform,
        env,
        extensionPath,
        isFile: (file: string): boolean => present.has(file)
    };
}

test('uses the platform Java executable name', () => {
    equal(javaExecutableName('linux'), 'java');
    equal(javaExecutableName('win32'), 'java.exe');
});

test('rejects non-string configuration values without throwing', () => {
    equal(configurationString('configured jar'), 'configured jar');
    equal(configurationString(''), '');
    equal(configurationString(undefined), undefined);
    equal(configurationString(null), undefined);
    equal(configurationString(5), undefined);
});

test('uses Java from PATH when no home is configured', () => {
    deepStrictEqual(
        locateJava({ javaHome: '', jar: '' }, environment([])),
        { ok: true, path: 'java', source: 'PATH' }
    );
});

test('uses the configured Java home before JAVA_HOME', () => {
    const actual = locateJava(
        { javaHome: ' /jdk ', jar: '' },
        environment(['/jdk/bin/java', '/env/bin/java'], { JAVA_HOME: '/env' })
    );

    deepStrictEqual(actual, {
        ok: true,
        path: '/jdk/bin/java',
        source: 'setting conf.server.javaHome'
    });
});

test('does not fall through when the configured Java home is missing', () => {
    const actual = locateJava(
        { javaHome: '/jdk', jar: '' },
        environment(['/env/bin/java'], { JAVA_HOME: '/env' })
    );

    deepStrictEqual(actual, {
        ok: false,
        message: 'conf.server.javaHome is /jdk, but /jdk/bin/java does not exist.'
    });
});

test('uses JAVA_HOME after an empty setting', () => {
    const actual = locateJava(
        { javaHome: '  ', jar: '' },
        environment(['/env/bin/java'], { JAVA_HOME: ' /env ' })
    );

    deepStrictEqual(actual, {
        ok: true,
        path: '/env/bin/java',
        source: 'environment variable JAVA_HOME'
    });
});

test('reports a missing JAVA_HOME executable', () => {
    deepStrictEqual(
        locateJava({ javaHome: '', jar: '' }, environment([], { JAVA_HOME: '/env' })),
        { ok: false, message: 'JAVA_HOME is /env, but /env/bin/java does not exist.' }
    );
});

test('uses Windows path syntax for a Windows Java home', () => {
    deepStrictEqual(
        locateJava(
            { javaHome: 'C:\\jdk', jar: '' },
            environment(['C:\\jdk\\bin\\java.exe'], {}, 'win32', 'C:\\repo\\editors\\vscode')
        ),
        {
            ok: true,
            path: 'C:\\jdk\\bin\\java.exe',
            source: 'setting conf.server.javaHome'
        }
    );
});

test('requires an absolute configured server jar', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: 'server.jar' }, environment([])),
        { ok: false, message: 'conf.server.jar is server.jar; an absolute path is required.' }
    );
});

test('uses Windows paths for configured, bundled, and checkout server jars', () => {
    const extensionPath = 'C:\\repo\\editors\\vscode';
    const bundled = `${extensionPath}\\out\\server\\${SERVER_JAR_NAME}`;
    const checkout = `C:\\repo\\aether-nodes-examples\\target\\${SERVER_JAR_NAME}`;

    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: 'C:\\servers\\conf.jar' },
            environment(['C:\\servers\\conf.jar'], {}, 'win32', extensionPath)
        ),
        { ok: true, path: 'C:\\servers\\conf.jar', source: 'setting conf.server.jar' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([bundled, checkout], {}, 'win32', extensionPath)),
        { ok: true, path: bundled, source: 'the extension' }
    );
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([checkout], {}, 'win32', extensionPath)),
        { ok: true, path: checkout, source: 'the development checkout' }
    );
});

test('uses an existing configured server jar', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: ' /servers/conf.jar ' }, environment(['/servers/conf.jar'])),
        { ok: true, path: '/servers/conf.jar', source: 'setting conf.server.jar' }
    );
});

test('reports a missing configured server jar', () => {
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '/servers/conf.jar' }, environment([])),
        {
            ok: false,
            message: 'conf.server.jar is /servers/conf.jar, but that file does not exist.'
        }
    );
});

test('uses the configured server jar before the environment variable', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '/servers/configured.jar' },
            environment(
                ['/servers/configured.jar', '/servers/environment.jar'],
                { AETHER_NODES_CONF_SERVER_JAR: '/servers/environment.jar' }
            )
        ),
        { ok: true, path: '/servers/configured.jar', source: 'setting conf.server.jar' }
    );
});

test('uses the server jar environment variable', () => {
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '' },
            environment(['/servers/conf.jar'], { AETHER_NODES_CONF_SERVER_JAR: ' /servers/conf.jar ' })
        ),
        {
            ok: true,
            path: '/servers/conf.jar',
            source: 'environment variable AETHER_NODES_CONF_SERVER_JAR'
        }
    );
});

test('does not fall through when the server jar environment variable is missing', () => {
    const bundled = `${EXTENSION_PATH}/out/server/${SERVER_JAR_NAME}`;
    deepStrictEqual(
        locateJar(
            { javaHome: '', jar: '' },
            environment([bundled], { AETHER_NODES_CONF_SERVER_JAR: '/servers/missing.jar' })
        ),
        {
            ok: false,
            message: 'AETHER_NODES_CONF_SERVER_JAR is /servers/missing.jar, but that file does not exist.'
        }
    );
});

test('prefers a server jar bundled in the extension', () => {
    const bundled = `${EXTENSION_PATH}/out/server/${SERVER_JAR_NAME}`;
    const checkout = `/repo/aether-nodes-examples/target/${SERVER_JAR_NAME}`;
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([bundled, checkout])),
        { ok: true, path: bundled, source: 'the extension' }
    );
});

test('uses the development checkout server jar', () => {
    const checkout = `/repo/aether-nodes-examples/target/${SERVER_JAR_NAME}`;
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([checkout])),
        { ok: true, path: checkout, source: 'the development checkout' }
    );
});

test('reports every automatic server jar location', () => {
    const bundled = `${EXTENSION_PATH}/out/server/${SERVER_JAR_NAME}`;
    const checkout = `/repo/aether-nodes-examples/target/${SERVER_JAR_NAME}`;
    deepStrictEqual(
        locateJar({ javaHome: '', jar: '' }, environment([])),
        {
            ok: false,
            message: `The server jar was not found. Tried: ${bundled}, ${checkout}. `
                + 'Build it with "mvn -B -pl aether-nodes-examples -am package -DskipTests" in the repository root, '
                + 'or set conf.server.jar.'
        }
    );
});

test('parses current, early-access, legacy, and single-component Java versions', () => {
    equal(parseJavaFeatureVersion('openjdk version "25.0.3" 2026-04-21 LTS'), 25);
    equal(parseJavaFeatureVersion('java version "1.8.0_402"'), 8);
    equal(parseJavaFeatureVersion('openjdk version "26-ea" 2027-03-16'), 26);
    equal(parseJavaFeatureVersion('openjdk version "9"'), 9);
    equal(parseJavaFeatureVersion('nonsense'), undefined);
});

test('turns a missing Java executable into a failure value', { timeout: 120_000 }, async () => {
    const actual = await probeJava('/nonexistent/bin/java');

    equal(actual.ok, false);
    if (!actual.ok) {
        match(actual.message, /^Cannot run \/nonexistent\/bin\/java -version:/);
    }
});

test('rejects a process that is not a Java launcher', { timeout: 120_000 }, async () => {
    const actual = await probeJava(process.execPath);

    equal(actual.ok, false);
});

test('rejects Java launchers with an unreadable version', {
    skip: process.platform === 'win32' ? 'uses a POSIX executable test launcher' : false,
    timeout: 120_000
}, async () => {
    const launcher = versionLauncher('not a Java version');
    try {
        const actual = await probeJava(launcher.executable);
        deepStrictEqual(actual, {
            ok: false,
            message: `Cannot read the Java version from the output of ${launcher.executable} -version.`
        });
    } finally {
        launcher.remove();
    }
});

test('rejects Java launchers older than the server requirement', {
    skip: process.platform === 'win32' ? 'uses a POSIX executable test launcher' : false,
    timeout: 120_000
}, async () => {
    const launcher = versionLauncher('openjdk version "21.0.2"');
    try {
        const actual = await probeJava(launcher.executable);
        deepStrictEqual(actual, {
            ok: false,
            message: `${launcher.executable} is Java 21; the server needs Java 25 or newer.`
        });
    } finally {
        launcher.remove();
    }
});

test('accepts the Java launcher available to the extension', { timeout: 120_000 }, async (context) => {
    const located = locateJava({ javaHome: '', jar: '' }, realEnvironment(EXTENSION_PATH));
    if (!located.ok) {
        context.skip(located.message);
        return;
    }

    const actual = await probeJava(located.path);
    if (!actual.ok) {
        context.skip(actual.message);
        return;
    }

    deepStrictEqual(actual.path, located.path);
    match(actual.source, /^Java (2[5-9]|[3-9][0-9]|[1-9][0-9]{2,})$/);
});
