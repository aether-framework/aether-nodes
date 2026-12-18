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

import { execFile } from 'node:child_process';
import { statSync } from 'node:fs';
import * as path from 'node:path';

/** Language identifier shared by the extension manifest and the server. */
export const LANGUAGE_ID = 'conf';

/** File name of the packaged configuration language server. */
export const SERVER_JAR_NAME = 'aether-nodes-examples-conf-server.jar';

/** Environment variable that can select the language server jar. */
export const SERVER_JAR_VARIABLE = 'AETHER_NODES_CONF_SERVER_JAR';

/** Oldest Java feature release that can run the language server. */
export const REQUIRED_JAVA_FEATURE = 25;

/** Maximum default duration of the Java version probe. */
export const JAVA_PROBE_TIMEOUT_MILLIS = 10_000;

/** User-configurable paths used to start the server. */
export interface ServerSettings {
    /** Java installation directory; an empty value selects automatic lookup. */
    readonly javaHome: string;
    /** Absolute server jar path; an empty value selects automatic lookup. */
    readonly jar: string;
}

/** Host operations injected into path lookup so every platform can be tested. */
export interface Environment {
    /** Platform whose executable names and path syntax are used. */
    readonly platform: NodeJS.Platform;
    /** Environment variables visible to the extension process. */
    readonly env: Readonly<Record<string, string | undefined>>;
    /** Absolute root directory of the installed or development extension. */
    readonly extensionPath: string;
    /** Returns whether a path names a regular file. */
    readonly isFile: (file: string) => boolean;
}

/** Successful path lookup or an actionable failure message. */
export type Located =
    | { readonly ok: true; readonly path: string; readonly source: string }
    | { readonly ok: false; readonly message: string };

/**
 * Returns a configuration value when it is a string.
 * Unexpected configuration values are represented by `undefined` so activation can report an actionable error.
 *
 * @param value value returned by the VS Code configuration service
 * @returns the configured string, or `undefined` when the value is not a string
 */
export function configurationString(value: unknown): string | undefined {
    return typeof value === 'string' ? value : undefined;
}

/**
 * Returns the Java executable name for a platform.
 *
 * @param platform platform whose executable naming convention is used
 * @returns `java.exe` on Windows and `java` elsewhere
 */
export function javaExecutableName(platform: NodeJS.Platform): string {
    return platform === 'win32' ? 'java.exe' : 'java';
}

/**
 * Locates Java from the explicit setting, `JAVA_HOME`, or the process path, in that order.
 * A configured path that does not exist is an error and does not fall through.
 *
 * @param settings server settings supplied by VS Code
 * @param environment host paths and file lookup
 * @returns the executable and its source, or a failure message
 */
export function locateJava(settings: ServerSettings, environment: Environment): Located {
    const executable = javaExecutableName(environment.platform);
    const pathApi = platformPath(environment.platform);
    const configuredHome = settings.javaHome.trim();
    if (configuredHome.length > 0) {
        const candidate = pathApi.join(configuredHome, 'bin', executable);
        if (environment.isFile(candidate)) {
            return { ok: true, path: candidate, source: 'setting conf.server.javaHome' };
        }
        return {
            ok: false,
            message: `conf.server.javaHome is ${configuredHome}, but ${candidate} does not exist.`
        };
    }

    const environmentHome = environment.env.JAVA_HOME?.trim() ?? '';
    if (environmentHome.length > 0) {
        const candidate = pathApi.join(environmentHome, 'bin', executable);
        if (environment.isFile(candidate)) {
            return { ok: true, path: candidate, source: 'environment variable JAVA_HOME' };
        }
        return {
            ok: false,
            message: `JAVA_HOME is ${environmentHome}, but ${candidate} does not exist.`
        };
    }

    return { ok: true, path: executable, source: 'PATH' };
}

/**
 * Locates the server jar from the setting, environment, packaged extension, or development checkout.
 * A configured location that does not exist is an error and does not fall through.
 *
 * @param settings server settings supplied by VS Code
 * @param environment host paths and file lookup
 * @returns the jar and its source, or a failure message
 */
export function locateJar(settings: ServerSettings, environment: Environment): Located {
    const pathApi = platformPath(environment.platform);
    const configuredJar = settings.jar.trim();
    if (configuredJar.length > 0) {
        if (!pathApi.isAbsolute(configuredJar)) {
            return {
                ok: false,
                message: `conf.server.jar is ${configuredJar}; an absolute path is required.`
            };
        }
        if (environment.isFile(configuredJar)) {
            return { ok: true, path: configuredJar, source: 'setting conf.server.jar' };
        }
        return {
            ok: false,
            message: `conf.server.jar is ${configuredJar}, but that file does not exist.`
        };
    }

    const environmentJar = environment.env[SERVER_JAR_VARIABLE]?.trim() ?? '';
    if (environmentJar.length > 0) {
        if (environment.isFile(environmentJar)) {
            return {
                ok: true,
                path: environmentJar,
                source: `environment variable ${SERVER_JAR_VARIABLE}`
            };
        }
        return {
            ok: false,
            message: `${SERVER_JAR_VARIABLE} is ${environmentJar}, but that file does not exist.`
        };
    }

    const bundledJar = pathApi.join(environment.extensionPath, 'out', 'server', SERVER_JAR_NAME);
    if (environment.isFile(bundledJar)) {
        return { ok: true, path: bundledJar, source: 'the extension' };
    }

    const checkoutJar = pathApi.join(
        environment.extensionPath,
        '..',
        '..',
        'aether-nodes-examples',
        'target',
        SERVER_JAR_NAME
    );
    if (environment.isFile(checkoutJar)) {
        return { ok: true, path: checkoutJar, source: 'the development checkout' };
    }

    return {
        ok: false,
        message: `The server jar was not found. Tried: ${bundledJar}, ${checkoutJar}. `
            + 'Build it with "mvn -B -pl aether-nodes-examples -am package -DskipTests" in the repository root, '
            + 'or set conf.server.jar.'
    };
}

/**
 * Parses the feature release from the output of `java -version`.
 * Legacy `1.x` releases use the second numeric component; current releases use the first.
 *
 * @param versionOutput output written by a Java launcher
 * @returns the feature release, or `undefined` when the output has no Java version
 */
export function parseJavaFeatureVersion(versionOutput: string): number | undefined {
    const match = /version "(\d+)(?:\.(\d+))?[^"]*"/.exec(versionOutput);
    if (match === null) {
        return undefined;
    }
    if (match[1] === '1' && match[2] !== undefined) {
        return Number.parseInt(match[2], 10);
    }
    return Number.parseInt(match[1], 10);
}

/**
 * Runs a bounded Java version probe without a shell and converts every failure to a value.
 *
 * @param java executable path or name
 * @param timeoutMillis maximum probe duration in milliseconds
 * @returns the executable with its Java feature release, or an actionable failure
 */
export function probeJava(
    java: string,
    timeoutMillis: number = JAVA_PROBE_TIMEOUT_MILLIS
): Promise<Located> {
    return new Promise((resolve) => {
        execFile(
            java,
            ['-version'],
            { encoding: 'utf8', timeout: timeoutMillis, windowsHide: true },
            (error, _stdout, stderr) => {
                if (error !== null) {
                    resolve({ ok: false, message: `Cannot run ${java} -version: ${error.message}` });
                    return;
                }
                const feature = parseJavaFeatureVersion(stderr);
                if (feature === undefined) {
                    resolve({
                        ok: false,
                        message: `Cannot read the Java version from the output of ${java} -version.`
                    });
                    return;
                }
                if (feature < REQUIRED_JAVA_FEATURE) {
                    resolve({
                        ok: false,
                        message: `${java} is Java ${feature}; the server needs Java ${REQUIRED_JAVA_FEATURE} or newer.`
                    });
                    return;
                }
                resolve({ ok: true, path: java, source: `Java ${feature}` });
            }
        );
    });
}

/**
 * Creates the environment used by the running extension.
 * File lookup returns `false` for missing, inaccessible, or non-regular paths.
 *
 * @param extensionPath absolute extension root supplied by VS Code
 * @returns the current process environment with safe file lookup
 */
export function realEnvironment(extensionPath: string): Environment {
    return {
        platform: process.platform,
        env: process.env,
        extensionPath,
        isFile: (file: string): boolean => {
            try {
                return statSync(file).isFile();
            } catch {
                return false;
            }
        }
    };
}

/** Selects a path implementation independently of the host running the tests. */
function platformPath(platform: NodeJS.Platform): path.PlatformPath {
    return platform === 'win32' ? path.win32 : path.posix;
}
