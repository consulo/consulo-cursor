/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package consulo.cursor;

import consulo.cursor.localize.CursorLocalize;
import consulo.disposer.Disposable;
import consulo.disposer.Disposer;
import consulo.localize.LocalizeValue;
import consulo.process.ExecutionException;
import consulo.process.ProcessHandlerBuilderFactory;
import consulo.ui.Button;
import consulo.ui.ComboBox;
import consulo.ui.Component;
import consulo.ui.Label;
import consulo.ui.TextBox;
import consulo.ui.UIAccess;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.layout.DockLayout;
import consulo.ui.layout.HorizontalLayout;
import consulo.ui.layout.VerticalLayout;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * The command line of Cursor - where it is, what it is signed in as, the buttons to sign in or out - and the mode of
 * the chats. The login is the one of the command line, shared by every account of Cursor.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
final class CursorAccountComponent {
    private final CursorAIProviderType myType;
    private final ProcessHandlerBuilderFactory myProcessHandlerBuilderFactory;
    private final Executor myExecutor;
    private final Map<String, String> myOptions;
    private final UIAccess myUIAccess;

    private final VerticalLayout myRoot = VerticalLayout.create();
    private final Label myStatus = Label.create(CursorLocalize.statusChecking());
    private final Button myLogin;
    private final Button myLogout;

    private boolean myDisposed;

    @RequiredUIAccess
    CursorAccountComponent(CursorAIProviderType type,
                           ProcessHandlerBuilderFactory processHandlerBuilderFactory,
                           Executor executor,
                           Map<String, String> options,
                           Disposable uiDisposable) {
        myType = type;
        myProcessHandlerBuilderFactory = processHandlerBuilderFactory;
        myExecutor = executor;
        myOptions = options;
        myUIAccess = UIAccess.current();

        TextBox executable = TextBox.create(options.getOrDefault(CursorCli.EXECUTABLE_OPTION, ""));
        executable.setPlaceholder(CursorLocalize.placeholderExecutable());
        executable.addValueListener(event -> {
            String value = event.getValue();
            if (value == null || value.isBlank()) {
                options.remove(CursorCli.EXECUTABLE_OPTION);
            }
            else {
                options.put(CursorCli.EXECUTABLE_OPTION, value.strip());
            }
        });
        myRoot.add(DockLayout.create().left(Label.create(CursorLocalize.labelExecutable())).center(executable));

        ComboBox<CursorMode> modeBox = ComboBox.create(CursorMode.values());
        modeBox.setTextRenderer(mode -> mode == null ? LocalizeValue.empty() : mode.getDisplayName());
        modeBox.setValue(CursorMode.of(options));
        modeBox.addValueListener(event -> {
            CursorMode mode = event.getValue();
            if (mode != null) {
                mode.store(options);
            }
        });
        myRoot.add(DockLayout.create().left(Label.create(CursorLocalize.labelMode())).right(modeBox));

        myLogin = Button.create(CursorLocalize.buttonLogIn(), event -> login());
        myLogout = Button.create(CursorLocalize.buttonLogOut(), event -> logout());
        myRoot.add(DockLayout.create().left(Label.create(CursorLocalize.labelCommandLine())).right(myStatus));
        myRoot.add(DockLayout.create().right(HorizontalLayout.create().add(myLogin).add(myLogout)));

        Disposer.register(uiDisposable, () -> myDisposed = true);

        refresh();
    }

    Component getComponent() {
        return myRoot;
    }

    @RequiredUIAccess
    private void refresh() {
        setBusy(true);
        Map<String, String> options = Map.copyOf(myOptions);
        CompletableFuture.supplyAsync(() -> CursorCli.status(options), myExecutor).whenCompleteAsync((status, error) -> {
            if (myDisposed) {
                return;
            }
            setBusy(false);
            if (status == null || status.error() != null) {
                myStatus.setText(CursorLocalize.statusCannotRead(status == null ? message(error) : String.valueOf(status.error())));
                myLogout.setEnabled(false);
                return;
            }
            if (!status.signedIn()) {
                myStatus.setText(CursorLocalize.statusNotSignedIn());
            }
            else if (status.email() != null) {
                myStatus.setText(CursorLocalize.statusSignedInAs(status.email()));
            }
            else {
                myStatus.setText(CursorLocalize.statusSignedIn());
            }
            myLogout.setEnabled(status.signedIn());
        }, myUIAccess);
    }

    @RequiredUIAccess
    private void login() {
        setBusy(true);
        myStatus.setText(CursorLocalize.statusWaitingBrowser());
        CursorCliLogin.start(myProcessHandlerBuilderFactory, myUIAccess, Map.copyOf(myOptions))
            .whenCompleteAsync((exitCode, error) -> loginFinished(error), myUIAccess);
    }

    @RequiredUIAccess
    private void logout() {
        setBusy(true);
        Map<String, String> options = Map.copyOf(myOptions);
        CompletableFuture.runAsync(() -> {
            try {
                CursorCli.logout(options);
            }
            catch (ExecutionException e) {
                throw new CompletionException(e);
            }
        }, myExecutor).whenCompleteAsync((result, error) -> loginFinished(error), myUIAccess);
    }

    @RequiredUIAccess
    private void loginFinished(@Nullable Throwable error) {
        if (myDisposed) {
            return;
        }
        // the agents of the accounts read the login when they start
        myType.stopAgents();
        if (error != null) {
            setBusy(false);
            myStatus.setText(CursorLocalize.statusSignInFailed(message(error)));
            return;
        }
        refresh();
    }

    @RequiredUIAccess
    private void setBusy(boolean busy) {
        myLogin.setEnabled(!busy);
        myLogout.setEnabled(!busy);
    }

    private static String message(@Nullable Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        return cause == null ? "" : String.valueOf(cause.getMessage());
    }
}
