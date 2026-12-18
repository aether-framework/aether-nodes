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

import {
    deepStrictEqual,
    doesNotThrow,
    equal,
    match,
    ok
} from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import * as path from 'node:path';
import { test } from 'node:test';

import { LANGUAGE_ID } from '../server';

const ROOT = path.resolve(__dirname, '..', '..');
const EXACT_VERSION = /^\d+\.\d+\.\d+$/;
const EXACT_LOCK_VERSION = /^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?$/;
const REGISTRY_PREFIX = 'https://registry.npmjs.org/';

interface Manifest {
    readonly name: string;
    readonly version: string;
    readonly private: boolean;
    readonly main: string;
    readonly engines: Readonly<Record<string, string>>;
    readonly activationEvents?: readonly string[];
    readonly scripts: Readonly<Record<string, string>>;
    readonly dependencies: Readonly<Record<string, string>>;
    readonly devDependencies: Readonly<Record<string, string>>;
    readonly optionalDependencies?: Readonly<Record<string, string>>;
    readonly peerDependencies?: Readonly<Record<string, string>>;
    readonly overrides?: Readonly<Record<string, unknown>>;
    readonly contributes: {
        readonly languages: readonly {
            readonly id: string;
            readonly configuration: string;
        }[];
        readonly grammars: readonly {
            readonly language: string;
            readonly scopeName: string;
            readonly path: string;
        }[];
        readonly configuration: {
            readonly properties: Readonly<Record<string, { readonly scope?: string }>>;
        };
    };
}

interface LockPackage {
    readonly version?: string;
    readonly resolved?: string;
    readonly integrity?: string;
    readonly hasInstallScript?: boolean;
    readonly dependencies?: Readonly<Record<string, string>>;
    readonly devDependencies?: Readonly<Record<string, string>>;
}

interface PackageLock {
    readonly lockfileVersion: number;
    readonly packages: Readonly<Record<string, LockPackage>>;
}

interface LanguageConfiguration {
    readonly comments: { readonly lineComment: string };
    readonly brackets: readonly unknown[];
    readonly autoClosingPairs: readonly unknown[];
    readonly surroundingPairs: readonly unknown[];
    readonly [key: string]: unknown;
}

interface GrammarPattern {
    readonly match: string;
    readonly name?: string;
    readonly captures?: Readonly<Record<string, { readonly name: string }>>;
}

interface Grammar {
    readonly scopeName: string;
    readonly patterns: readonly GrammarPattern[];
}

interface LaunchConfiguration {
    readonly configurations: readonly {
        readonly type: string;
        readonly args: readonly string[];
        readonly preLaunchTask: string;
    }[];
}

/** Reads one committed JSON file relative to the extension root. */
function readJson<T>(relativePath: string): T {
    return JSON.parse(readFileSync(path.join(ROOT, relativePath), 'utf8')) as T;
}

/** Returns the first grammar classification at the earliest matched offset. */
function classify(
    grammar: Grammar,
    line: string
): { readonly name: string; readonly text: string } | undefined {
    let selected:
        | { readonly index: number; readonly order: number; readonly name: string; readonly text: string }
        | undefined;
    grammar.patterns.forEach((pattern, order) => {
        const result = new RegExp(pattern.match).exec(line);
        if (result === null) {
            return;
        }
        const capture = pattern.captures?.['1'];
        const text = capture === undefined ? result[0] : (result[1] ?? '');
        const name = capture?.name ?? pattern.name;
        if (name === undefined) {
            return;
        }
        if (selected === undefined || result.index < selected.index
                || (result.index === selected.index && order < selected.order)) {
            selected = { index: result.index, order, name, text };
        }
    });
    if (selected === undefined) {
        return undefined;
    }
    return { name: selected.name, text: selected.text };
}

test('all committed JSON files parse strictly', () => {
    const files = [
        'package.json',
        'package-lock.json',
        'tsconfig.json',
        'language-configuration.json',
        'syntaxes/conf.tmLanguage.json',
        '.vscode/launch.json',
        '.vscode/tasks.json'
    ];

    files.forEach((file) => {
        doesNotThrow(() => JSON.parse(readFileSync(path.join(ROOT, file), 'utf8')), file);
    });
});

test('manifest identities, contributions, and settings agree', () => {
    const manifest = readJson<Manifest>('package.json');
    const language = manifest.contributes.languages[0];
    const grammarContribution = manifest.contributes.grammars[0];
    const grammar = readJson<Grammar>(grammarContribution.path);
    const settingEntries = Object.entries(manifest.contributes.configuration.properties);

    equal(manifest.private, true);
    equal(manifest.main, './out/extension.js');
    equal(language.id, LANGUAGE_ID);
    ok(existsSync(path.join(ROOT, language.configuration)));
    equal(grammarContribution.language, LANGUAGE_ID);
    ok(existsSync(path.join(ROOT, grammarContribution.path)));
    equal(grammar.scopeName, grammarContribution.scopeName);
    deepStrictEqual(settingEntries.map(([key]) => key).sort(), [
        'conf.server.jar',
        'conf.server.javaHome',
        'conf.trace.server'
    ]);
    settingEntries.forEach(([key]) => {
        ok(key.startsWith(`${LANGUAGE_ID}.`), key);
    });
    equal(manifest.contributes.configuration.properties['conf.server.jar'].scope, 'machine');
    equal(manifest.contributes.configuration.properties['conf.server.javaHome'].scope, 'machine');
    equal(manifest.activationEvents?.includes('*') ?? false, false);
});

test('manifest declares only approved direct packages at exact versions and no dependency overrides', () => {
    const manifest = readJson<Manifest>('package.json');

    deepStrictEqual(manifest.dependencies, {
        'vscode-languageclient': '12.0.0'
    });
    deepStrictEqual(manifest.devDependencies, {
        '@types/node': '20.19.43',
        '@types/vscode': '1.91.0',
        '@vscode/vsce': '4.1.1',
        typescript: '7.0.2'
    });
    deepStrictEqual(manifest.optionalDependencies ?? {}, {});
    deepStrictEqual(manifest.peerDependencies ?? {}, {});
    deepStrictEqual(manifest.overrides ?? {}, {});
    const directDependencies = {
        ...manifest.dependencies,
        ...manifest.devDependencies,
        ...(manifest.optionalDependencies ?? {}),
        ...(manifest.peerDependencies ?? {})
    };
    Object.entries(directDependencies).forEach(([name, version]) => {
        match(version, EXACT_VERSION, `${name} must have an exact x.y.z version`);
    });

    match(manifest.version, EXACT_VERSION);
    const engine = manifest.engines.vscode;
    match(engine, /^\^\d+\.\d+\.\d+$/);
    equal(manifest.devDependencies['@types/vscode'], engine.slice(1));
    equal(
        manifest.scripts.package,
        `vsce package --allow-missing-repository --skip-license --out out/${manifest.name}-${manifest.version}.vsix`
    );
});

test('lock pins every package to the npm registry with a SHA-512 integrity', () => {
    const manifest = readJson<Manifest>('package.json');
    const lock = readJson<PackageLock>('package-lock.json');
    const root = lock.packages[''];

    equal(lock.lockfileVersion, 3);
    deepStrictEqual(root.dependencies, manifest.dependencies);
    deepStrictEqual(root.devDependencies, manifest.devDependencies);

    const entries = Object.entries(lock.packages).filter(([packagePath]) => packagePath !== '');
    ok(entries.length > 0);
    entries.forEach(([packagePath, locked]) => {
        ok(packagePath.startsWith('node_modules/'), packagePath);
        ok(locked.version !== undefined, `${packagePath} has no version`);
        match(locked.version, EXACT_LOCK_VERSION, `${packagePath} has a non-exact version`);
        ok(locked.integrity !== undefined, `${packagePath} has no integrity`);
        match(
            locked.integrity,
            /^sha512-[A-Za-z0-9+/]+={0,2}$/,
            `${packagePath} does not use a SHA-512 integrity hash`
        );
        ok(locked.resolved !== undefined, `${packagePath} has no resolved source`);
        ok(locked.resolved.startsWith(REGISTRY_PREFIX), `${packagePath} has a non-registry source`);
    });

    deepStrictEqual(
        entries
            .filter(([, locked]) => locked.hasInstallScript)
            .map(([packagePath, locked]) => ({ packagePath, version: locked.version })),
        [{ packagePath: 'node_modules/@vscode/vsce-sign', version: '2.1.1' }]
    );
});

test('language configuration contains only supported editor pairs', () => {
    const configuration = readJson<LanguageConfiguration>('language-configuration.json');
    const allowed = new Set(['comments', 'brackets', 'autoClosingPairs', 'surroundingPairs']);

    Object.keys(configuration).forEach((key) => ok(allowed.has(key), key));
    equal(configuration.comments.lineComment, '#');
    configuration.brackets.forEach((pair) => {
        ok(Array.isArray(pair));
        equal(pair.length, 2);
        pair.forEach((member) => ok(typeof member === 'string' && member.length > 0));
    });
    configuration.autoClosingPairs.forEach((pair) => {
        ok(typeof pair === 'object' && pair !== null);
        const fields = pair as Readonly<Record<string, unknown>>;
        ok(typeof fields.open === 'string');
        ok(typeof fields.close === 'string');
    });
});

test('fallback grammar recognizes only comments and string values', () => {
    const grammar = readJson<Grammar>('syntaxes/conf.tmLanguage.json');

    grammar.patterns.forEach((pattern) => doesNotThrow(() => new RegExp(pattern.match)));
    deepStrictEqual(classify(grammar, '# Server block.'), {
        name: 'comment.line.number-sign.conf',
        text: '# Server block.'
    });
    deepStrictEqual(classify(grammar, '[ server ]   # main'), {
        name: 'comment.line.number-sign.conf',
        text: '# main'
    });
    deepStrictEqual(classify(grammar, 'port = 80 # x'), {
        name: 'string.unquoted.conf',
        text: '80 # x'
    });
    deepStrictEqual(classify(grammar, 'host=example.org   '), {
        name: 'string.unquoted.conf',
        text: 'example.org'
    });
    deepStrictEqual(classify(grammar, '@include "defaults.conf"'), {
        name: 'string.quoted.double.conf',
        text: '"defaults.conf"'
    });
    deepStrictEqual(classify(grammar, '@define X "a # b"'), {
        name: 'string.quoted.double.conf',
        text: '"a # b"'
    });
    equal(classify(grammar, '[server]'), undefined);
    equal(classify(grammar, '@if defined A # c'), undefined);
    deepStrictEqual(classify(grammar, 'a # b = c'), {
        name: 'comment.line.number-sign.conf',
        text: '# b = c'
    });
    deepStrictEqual(classify(grammar, 'name ='), {
        name: 'string.unquoted.conf',
        text: ''
    });
});

test('launch configuration starts an extension host through the compile task', () => {
    const manifest = readJson<Manifest>('package.json');
    const launch = readJson<LaunchConfiguration>('.vscode/launch.json');

    equal(launch.configurations.length, 1);
    const configuration = launch.configurations[0];
    equal(configuration.type, 'extensionHost');
    ok(configuration.args.includes('--extensionDevelopmentPath=${workspaceFolder}'));
    equal(configuration.preLaunchTask, 'npm: compile');
    ok(Object.hasOwn(manifest.scripts, 'compile'));
});

test('npm and packaging configuration preserves the offline-safe build contract', () => {
    const npmrc = readFileSync(path.join(ROOT, '.npmrc'), 'utf8').trim().split('\n');
    const vscodeignore = readFileSync(path.join(ROOT, '.vscodeignore'), 'utf8').trim().split('\n');

    deepStrictEqual(npmrc, [
        'audit=false',
        'fund=false',
        'update-notifier=false',
        'ignore-scripts=true',
        'save-exact=true'
    ]);
    ok(vscodeignore.includes('src/**'));
    ok(vscodeignore.includes('out/test/**'));
    ok(vscodeignore.includes('out/*.vsix'));
});
