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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import consulo.ai.AIContent;
import consulo.ai.AIPlanEntry;
import consulo.ai.AIPlanEntryPriority;
import consulo.ai.AIQuestion;
import consulo.ai.AIQuestionOption;
import consulo.ai.AIStreamListener;
import consulo.ai.AIToolCallStatus;
import consulo.ai.acp.AcpAgent;
import consulo.ai.acp.AcpConnection;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The requests the Cursor agent sends beside the protocol: questions with options to pick, the plan of the plan mode,
 * its todos and its subagents. The agent sends some with a leading underscore, some without.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
final class CursorExtensions {
    private static final String PLAN_SAVED = "Plan saved to file:";

    private CursorExtensions() {
    }

    static void register(AcpAgent agent) {
        agent.onSessionRequest("cursor/ask_question", CursorExtensions::askQuestion);
        for (String method : List.of("cursor/create_plan", "_cursor/create_plan")) {
            agent.onSessionRequest(method, (params, listener) -> {
                String plan = planText(params);
                if (!plan.isEmpty()) {
                    agent.appendText(string(params, "sessionId"), "\n\n" + plan + "\n");
                }
                return CompletableFuture.completedFuture(new JsonObject());
            });
        }
        // the plan of the plan mode goes to a file - told only in the text of the tool call which made it
        agent.onSessionUpdate((update, listener) -> {
            Path file = planFile(update);
            if (file != null) {
                listener.onPlanFile(file);
            }
        });
        for (String method : List.of("cursor/update_todos", "_cursor/update_todos")) {
            agent.onSessionRequest(method, (params, listener) -> {
                if (listener != null) {
                    listener.onPlan(todos(params.get("todos")));
                }
                return CompletableFuture.completedFuture(new JsonObject());
            });
        }
        // a subagent comes as a request the agent waits on, and as a notification too
        for (String method : List.of("cursor/task", "_cursor/task")) {
            agent.onSessionRequest(method, (params, listener) -> {
                reportTask(agent, params);
                JsonObject outcome = new JsonObject();
                outcome.addProperty("outcome", "completed");
                JsonObject result = new JsonObject();
                result.add("outcome", outcome);
                return CompletableFuture.completedFuture(result);
            });
            agent.onSessionNotification(method, (params, listener) -> reportTask(agent, params));
        }
    }

    /**
     * The file of a {@code Plan saved to file:///...} line in the content of a tool call.
     */
    static @Nullable Path planFile(JsonObject update) {
        String kind = string(update, "sessionUpdate");
        JsonElement content = update.get("content");
        if (!kind.startsWith("tool_call") || content == null || !content.isJsonArray()) {
            return null;
        }
        for (JsonElement item : content.getAsJsonArray()) {
            JsonElement inner = item.isJsonObject() ? item.getAsJsonObject().get("content") : null;
            String text = inner != null && inner.isJsonObject() ? string(inner.getAsJsonObject(), "text") : "";
            int start = text.indexOf(PLAN_SAVED);
            if (start < 0) {
                continue;
            }
            String uri = text.substring(start + PLAN_SAVED.length()).strip().split("\\s+")[0];
            // a file url, or a bare path - percent-encoded either way
            try {
                return Path.of(URI.create(uri.startsWith("file:") ? uri : "file://" + uri));
            }
            catch (IllegalArgumentException e) {
                try {
                    return Path.of(uri);
                }
                catch (IllegalArgumentException invalid) {
                    return null;
                }
            }
        }
        return null;
    }

    private static List<AIPlanEntry> todos(@Nullable JsonElement element) {
        List<AIPlanEntry> entries = new ArrayList<>();
        if (element == null || !element.isJsonArray()) {
            return entries;
        }
        for (JsonElement item : element.getAsJsonArray()) {
            if (item.isJsonObject()) {
                JsonObject todo = item.getAsJsonObject();
                entries.add(new AIPlanEntry(string(todo, "content"), AIPlanEntryPriority.MEDIUM, AcpAgent.planStatus(string(todo, "status"))));
            }
        }
        return entries;
    }

    /**
     * A subagent as a tool call of kind {@code task} - done once it tells how long it took.
     */
    private static void reportTask(AcpAgent agent, JsonObject params) {
        String sessionId = string(params, "sessionId");
        String id = string(params, "toolCallId");
        if (sessionId.isEmpty() || id.isEmpty()) {
            return;
        }
        AIContent.ToolCall previous = agent.findToolCall(sessionId, id);
        String description = string(params, "description");
        String type = subagentType(params.get("subagentType"));
        String title = type.isEmpty() ? description : "[" + type + "] " + description;
        boolean done = params.has("durationMs");
        JsonObject input = new JsonObject();
        for (String name : List.of("prompt", "model", "agentId", "durationMs")) {
            if (params.has(name)) {
                input.add(name, params.get(name));
            }
        }
        agent.reportToolCall(sessionId, new AIContent.ToolCall(
            id,
            previous == null ? null : previous.parentId(),
            title.isBlank() && previous != null ? previous.title() : title,
            AIContent.ToolCall.KIND_TASK,
            done ? AIToolCallStatus.COMPLETED : AIToolCallStatus.IN_PROGRESS,
            previous == null ? List.of() : previous.locations(),
            previous == null ? List.of() : previous.content(),
            input.toString(),
            previous == null ? "" : previous.outputJson()
        ));
    }

    private static String subagentType(@Nullable JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return "";
        }
        if (element.isJsonPrimitive()) {
            return switch (element.getAsString()) {
                case "computer_use" -> "computer use";
                case "browser_use" -> "browser";
                case "vm_setup_helper" -> "VM setup";
                default -> element.getAsString().replace('_', ' ');
            };
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                return entry.getValue().isJsonPrimitive() ? entry.getValue().getAsString() : entry.getKey();
            }
        }
        return "";
    }

    /**
     * Asks the questions in the chat. Without anyone to ask the agent is told the client can not, and asks for a
     * permission instead.
     */
    private static CompletableFuture<JsonElement> askQuestion(JsonObject params, @Nullable AIStreamListener listener) {
        JsonElement questionsElement = params.get("questions");
        if (listener == null || questionsElement == null || !questionsElement.isJsonArray() || questionsElement.getAsJsonArray().isEmpty()) {
            return CompletableFuture.failedFuture(new AcpConnection.AcpException(AcpConnection.METHOD_NOT_FOUND, "Nobody can answer here"));
        }

        String title = string(params, "title");
        List<AIQuestion> questions = new ArrayList<>();
        // the text of a question to its id, and the label of each option to the option's id
        Map<String, String> questionIds = new LinkedHashMap<>();
        Map<String, Map<String, String>> optionIds = new LinkedHashMap<>();
        for (JsonElement element : questionsElement.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject question = element.getAsJsonObject();
            String text = string(question, "prompt");
            Map<String, String> labels = new LinkedHashMap<>();
            List<AIQuestionOption> options = new ArrayList<>();
            JsonElement optionsElement = question.get("options");
            if (optionsElement != null && optionsElement.isJsonArray()) {
                for (JsonElement option : optionsElement.getAsJsonArray()) {
                    if (option.isJsonObject()) {
                        String label = string(option.getAsJsonObject(), "label");
                        labels.put(label, string(option.getAsJsonObject(), "id"));
                        options.add(new AIQuestionOption(label, ""));
                    }
                }
            }
            questionIds.put(text, string(question, "id"));
            optionIds.put(text, labels);
            questions.add(new AIQuestion(text, title, options, bool(question, "allowMultiple")));
        }

        return listener.onQuestion(questions).handle((replies, error) -> {
            JsonObject outcome = new JsonObject();
            if (replies == null) {
                outcome.addProperty("outcome", "skipped");
            }
            else {
                outcome.addProperty("outcome", "answered");
                JsonArray answers = new JsonArray();
                replies.forEach((question, reply) -> {
                    String id = questionIds.get(question);
                    if (id == null) {
                        return;
                    }
                    Map<String, String> labels = optionIds.getOrDefault(question, Map.of());
                    JsonArray selected = new JsonArray();
                    String whole = labels.get(reply);
                    if (whole != null) {
                        selected.add(whole);
                    }
                    else {
                        // several choices come joined by ", "
                        for (String part : reply.split(", ")) {
                            String option = labels.get(part.strip());
                            if (option != null) {
                                selected.add(option);
                            }
                        }
                    }
                    JsonObject answer = new JsonObject();
                    answer.addProperty("questionId", id);
                    answer.add("selectedOptionIds", selected);
                    answers.add(answer);
                });
                outcome.add("answers", answers);
            }
            JsonObject result = new JsonObject();
            result.add("outcome", outcome);
            return result;
        });
    }

    /**
     * The plan as markdown - the agent names its field differently from version to version.
     */
    private static String planText(JsonObject params) {
        for (String name : List.of("plan", "markdown", "content", "text", "overview", "description")) {
            JsonElement element = params.get(name);
            if (element == null) {
                continue;
            }
            if (element.isJsonPrimitive()) {
                String text = element.getAsString().strip();
                if (!text.isEmpty()) {
                    return text;
                }
            }
            else if (element.isJsonObject() && element.getAsJsonObject().has("text")) {
                String text = string(element.getAsJsonObject(), "text").strip();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return "";
    }

    private static String string(JsonObject object, String name) {
        JsonElement element = object.get(name);
        return element == null || !element.isJsonPrimitive() ? "" : element.getAsString();
    }

    private static boolean bool(JsonObject object, String name) {
        JsonElement element = object.get(name);
        return element != null && element.isJsonPrimitive() && element.getAsBoolean();
    }
}
