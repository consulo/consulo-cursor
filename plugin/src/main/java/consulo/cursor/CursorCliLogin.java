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
import consulo.platform.Platform;
import consulo.process.ExecutionException;
import consulo.process.ProcessHandler;
import consulo.process.ProcessHandlerBuilderFactory;
import consulo.process.ProcessOutputTypes;
import consulo.process.cmd.GeneralCommandLine;
import consulo.process.event.ProcessEvent;
import consulo.process.event.ProcessListener;
import consulo.ui.UIAccess;
import consulo.util.dataholder.Key;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code agent login} - told not to open the browser itself, it prints the url, which is opened here; it ends once the
 * browser finished the sign-in.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
final class CursorCliLogin {
    private static final Pattern URL = Pattern.compile("https://\\S+");

    private final UIAccess myUIAccess;
    private final StringBuilder myOutput = new StringBuilder();
    private final CompletableFuture<Integer> myResult = new CompletableFuture<>();

    private boolean myUrlOpened;

    private CursorCliLogin(UIAccess uiAccess) {
        myUIAccess = uiAccess;
    }

    /**
     * @return completes with the exit code of the command line once the login ended
     */
    static CompletableFuture<Integer> start(ProcessHandlerBuilderFactory factory, UIAccess uiAccess, Map<String, String> options) {
        Path executable = CursorCli.findExecutable(options);
        if (executable == null) {
            return CompletableFuture.failedFuture(new IOException(CursorLocalize.errorNoCommandLine().get()));
        }

        GeneralCommandLine commandLine = CursorCli.commandLine(executable, "login").withEnvironment("NO_OPEN_BROWSER", "1");
        try {
            ProcessHandler handler = factory.newBuilder(commandLine).killable().build();
            CursorCliLogin login = new CursorCliLogin(uiAccess);
            handler.addProcessListener(new ProcessListener() {
                @Override
                public void onTextAvailable(ProcessEvent event, Key outputType) {
                    if (outputType != ProcessOutputTypes.SYSTEM) {
                        login.onOutput(event.getText());
                    }
                }

                @Override
                public void processTerminated(ProcessEvent event) {
                    login.myResult.complete(event.getExitCode());
                }
            });
            handler.startNotify();
            return login.myResult;
        }
        catch (ExecutionException e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    private synchronized void onOutput(String text) {
        myOutput.append(text);
        if (myUrlOpened) {
            return;
        }
        Matcher matcher = URL.matcher(myOutput);
        if (matcher.find()) {
            myUrlOpened = true;
            String url = matcher.group();
            myUIAccess.give(() -> Platform.current().openInBrowser(url));
        }
    }
}
