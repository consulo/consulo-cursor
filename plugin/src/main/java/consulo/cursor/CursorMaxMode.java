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

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import consulo.logging.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * MAX mode of the Cursor command line - not a setting of the protocol, but {@code maxMode} and {@code model.maxMode} of
 * {@code ~/.cursor/cli-config.json}, which the agent reads as it starts. It is on when either is.
 *
 * @author VISTALL
 * @since 2026-11-14
 */
final class CursorMaxMode {
    private static final Logger LOG = Logger.getInstance(CursorMaxMode.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private CursorMaxMode() {
    }

    static Path configFile() {
        return Path.of(System.getProperty("user.home"), ".cursor", "cli-config.json");
    }

    static boolean isEnabled() {
        Path file = configFile();
        if (!Files.isRegularFile(file)) {
            return false;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            return isTrue(root.get("maxMode")) || root.get("model") instanceof JsonObject model && isTrue(model.get("maxMode"));
        }
        catch (IOException | RuntimeException e) {
            LOG.warn("Cannot read " + file, e);
            return false;
        }
    }

    /**
     * Sets both flags and keeps the rest of the file.
     */
    static void setEnabled(boolean enabled) throws IOException {
        Path file = configFile();
        JsonObject root = Files.isRegularFile(file)
            ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
            : new JsonObject();
        root.addProperty("maxMode", enabled);
        if (root.get("model") instanceof JsonObject model) {
            model.addProperty("maxMode", enabled);
        }
        Files.createDirectories(file.getParent());
        Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
    }

    private static boolean isTrue(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean() && element.getAsBoolean();
    }
}
