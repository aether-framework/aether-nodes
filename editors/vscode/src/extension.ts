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

import { commands, ExtensionContext, window, workspace } from 'vscode';
import {
    LanguageClient,
    LanguageClientOptions,
    ServerOptions
} from 'vscode-languageclient/node';

import {
    LANGUAGE_ID,
    configurationString,
    locateJar,
    locateJava,
    probeJava,
    realEnvironment,
    ServerSettings
} from './server';

/** Active language client, retained so extension deactivation can stop it cleanly. */
let client: LanguageClient | undefined;

/**
 * Starts the configuration language server for file-backed Conf documents.
 * Location and configuration failures leave the grammar active and offer settings; connection failures retain the client's
 * single connection error.
 *
 * @param context extension installation path and disposal registrations
 */
export async function activate(context: ExtensionContext): Promise<void> {
    const configuration = workspace.getConfiguration(LANGUAGE_ID);
    const javaHome = configurationString(configuration.get<unknown>('server.javaHome', ''));
    const configuredJar = configurationString(configuration.get<unknown>('server.jar', ''));
    if (configuredJar === undefined) {
        reportStartFailure('conf.server.jar must be a string.');
        return;
    }
    const settings: ServerSettings = {
        javaHome: javaHome ?? '',
        jar: configuredJar
    };
    const environment = realEnvironment(context.extensionPath);
    const jar = locateJar(settings, environment);
    if (!jar.ok) {
        reportStartFailure(jar.message);
        return;
    }
    if (javaHome === undefined) {
        reportStartFailure('conf.server.javaHome must be a string.');
        return;
    }

    const locatedJava = locateJava(settings, environment);
    if (!locatedJava.ok) {
        reportStartFailure(locatedJava.message);
        return;
    }

    const java = await probeJava(locatedJava.path);
    if (!java.ok) {
        reportStartFailure(java.message);
        return;
    }

    const serverOptions: ServerOptions = {
        command: java.path,
        args: ['-jar', jar.path, '--stdio']
    };
    const clientOptions: LanguageClientOptions = {
        documentSelector: [{ scheme: 'file', language: LANGUAGE_ID }]
    };
    const startedClient = new LanguageClient(
        LANGUAGE_ID,
        'Conf Language Server',
        serverOptions,
        clientOptions
    );
    client = startedClient;
    try {
        await startedClient.start();
        context.subscriptions.push(startedClient);
    } catch {
        if (client === startedClient) {
            client = undefined;
        }
    }
}

/**
 * Stops a running language client during extension deactivation.
 * A client is registered for disposal only after startup succeeds because `stop` rejects outside the running state.
 *
 * @returns completion of an orderly client stop, or `undefined` when no client is running
 */
export function deactivate(): Thenable<void> | undefined {
    const activeClient = client;
    client = undefined;
    return activeClient !== undefined && activeClient.isRunning() ? activeClient.stop() : undefined;
}

/** Reports a server startup failure and offers the relevant settings search. */
function reportStartFailure(message: string): void {
    void window.showErrorMessage(
        `Conf language server not started. ${message}`,
        'Open Settings'
    ).then((selection) => {
        if (selection === 'Open Settings') {
            return commands.executeCommand('workbench.action.openSettings', `${LANGUAGE_ID}.server`);
        }
        return undefined;
    });
}
