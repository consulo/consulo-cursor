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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import consulo.cursor.localize.CursorLocalize;
import consulo.platform.Platform;
import consulo.process.ExecutionException;
import consulo.process.cmd.GeneralCommandLine;
import consulo.process.util.CapturingProcessUtil;
import consulo.process.util.ProcessOutput;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * The Cursor command line - {@code agent}, or {@code cursor-agent} as it was called before - found on the PATH or where
 * its installer puts it, unless the account names one.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
final class CursorCli {
    static final String EXECUTABLE_OPTION = "cursor.executable";

    private static final List<String> NAMES = List.of("agent", "cursor-agent");
    private static final int TIMEOUT_MILLIS = 20_000;

    /**
     * The sign-in of the command line, as {@code agent status} tells it.
     */
    record Status(boolean signedIn, @Nullable String email, @Nullable String error) {
        static Status failed(String error) {
            return new Status(false, null, error);
        }
    }

    private CursorCli() {
    }

    static @Nullable Path findExecutable(Map<String, String> options) {
        String configured = options.getOrDefault(EXECUTABLE_OPTION, "").strip();
        if (!configured.isEmpty()) {
            Path path = Path.of(configured);
            if (path.isAbsolute()) {
                return Files.isExecutable(path) ? path : null;
            }
            return Platform.current().findExecutableInPath(configured);
        }

        Platform platform = Platform.current();
        for (String name : NAMES) {
            Path found = platform.findExecutableInPath(name);
            if (found != null) {
                return found;
            }
        }
        Path home = platform.user().homePath();
        List<Path> known = platform.os().isWindows()
            ? List.of(home.resolve("AppData/Local/cursor-agent/agent.cmd"), home.resolve("AppData/Local/cursor-agent/agent.exe"))
            : List.of(home.resolve(".local/bin/agent"), home.resolve(".cursor/bin/agent"), Path.of("/usr/local/bin/agent"), Path.of("/opt/homebrew/bin/agent"));
        for (Path path : known) {
            if (Files.isExecutable(path)) {
                return path;
            }
        }
        return null;
    }

    static GeneralCommandLine commandLine(Path executable, String... parameters) {
        return new GeneralCommandLine()
            .withExecutablePath(executable)
            .withParameters(parameters)
            .withWorkingDirectory(Platform.current().user().homePath())
            .withCharset(StandardCharsets.UTF_8);
    }

    /**
     * Blocks while the command line answers - call it off the ui thread.
     */
    static Status status(Map<String, String> options) {
        Path executable = findExecutable(options);
        if (executable == null) {
            return Status.failed(CursorLocalize.errorNoCommandLine().get());
        }
        try {
            ProcessOutput output = CapturingProcessUtil.execAndGetOutput(commandLine(executable, "status", "--format", "json"), TIMEOUT_MILLIS);
            if (output.isTimeout()) {
                return Status.failed("agent status did not answer");
            }
            JsonObject json = JsonParser.parseString(output.getStdout()).getAsJsonObject();
            JsonElement signedIn = json.get("isAuthenticated");
            JsonElement user = json.get("userInfo");
            JsonElement email = user != null && user.isJsonObject() ? user.getAsJsonObject().get("email") : null;
            return new Status(
                signedIn != null && signedIn.isJsonPrimitive() && signedIn.getAsBoolean(),
                email != null && email.isJsonPrimitive() ? email.getAsString() : null,
                null
            );
        }
        catch (ExecutionException | RuntimeException e) {
            return Status.failed(String.valueOf(e.getMessage()));
        }
    }

    /**
     * Blocks while the command line signs out - call it off the ui thread.
     */
    static void logout(Map<String, String> options) throws ExecutionException {
        Path executable = findExecutable(options);
        if (executable == null) {
            throw new ExecutionException(CursorLocalize.errorNoCommandLine().get());
        }
        CapturingProcessUtil.execAndGetOutput(commandLine(executable, "logout"), TIMEOUT_MILLIS);
    }
}
