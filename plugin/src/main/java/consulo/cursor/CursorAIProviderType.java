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

import com.google.gson.JsonObject;
import consulo.ai.AIMessage;
import consulo.ai.AIProvider;
import consulo.ai.AISessionOption;
import consulo.ai.AISessionOptionValue;
import consulo.ai.acp.AcpAIProviderTypeBase;
import consulo.ai.acp.AcpAgent;
import consulo.annotation.component.ExtensionImpl;
import consulo.application.concurrent.ApplicationConcurrency;
import consulo.cursor.icon.CursorIconGroup;
import consulo.cursor.localize.CursorLocalize;
import consulo.disposer.Disposable;
import consulo.localize.LocalizeValue;
import consulo.process.ProcessHandlerBuilderFactory;
import consulo.process.cmd.GeneralCommandLine;
import consulo.ui.Component;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.image.Image;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cursor through {@code agent acp}, the Cursor command line speaking the Agent Client Protocol. It signs in with the
 * login of the command line, keeps the chats on its side and offers its models with their efforts as options of the
 * sessions - the model picker of the agent is asked for one option a parameter rather than a value a variant.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
@ExtensionImpl
@Singleton
public class CursorAIProviderType extends AcpAIProviderTypeBase {
    public static final String ID = "cursor";

    private static final String AUTH_METHOD = "cursor_login";
    private static final String MAX_MODE = "cursor.maxMode";

    private final ProcessHandlerBuilderFactory myProcessHandlerBuilderFactory;
    private final ApplicationConcurrency myApplicationConcurrency;
    private final Set<String> myConfiguredSessions = ConcurrentHashMap.newKeySet();

    @Inject
    public CursorAIProviderType(ProcessHandlerBuilderFactory processHandlerBuilderFactory, ApplicationConcurrency applicationConcurrency) {
        super(processHandlerBuilderFactory);
        myProcessHandlerBuilderFactory = processHandlerBuilderFactory;
        myApplicationConcurrency = applicationConcurrency;
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public LocalizeValue getDisplayName() {
        return CursorLocalize.providerName();
    }

    @Override
    public Image getIcon() {
        return CursorIconGroup.cursor();
    }

    @Override
    protected @Nullable GeneralCommandLine createCommandLine(AIProvider provider) {
        Path executable = CursorCli.findExecutable(provider.getOptions());
        return executable == null ? null : CursorCli.commandLine(executable, "acp");
    }

    @Override
    protected JsonObject getClientCapabilitiesMeta() {
        JsonObject meta = new JsonObject();
        meta.addProperty("parameterizedModelPicker", true);
        return meta;
    }

    @Override
    protected CompletableFuture<AcpAgent> prepareAgent(AIProvider provider, AcpAgent agent) {
        CursorExtensions.register(agent);
        return agent.authenticate(AUTH_METHOD).handle((result, error) -> {
            if (error != null) {
                throw new IllegalStateException(new IOException(CursorLocalize.errorNotSignedIn().get(), error));
            }
            return agent;
        });
    }

    /**
     * A session starts in the mode of the account - the chat changes it afterwards.
     */
    @Override
    protected List<AIMessage> replayed(List<AIMessage> history) {
        return CursorReplay.clean(history);
    }

    @Override
    protected CompletableFuture<?> configureSession(AIProvider provider, AcpAgent agent, String sessionId) {
        // a session opened again keeps the mode the chat chose - only a new one starts in the mode of the account
        if (!agent.isFresh(sessionId) || !myConfiguredSessions.add(sessionId)) {
            return CompletableFuture.completedFuture(null);
        }
        String mode = CursorMode.of(provider.getOptions()).getId();
        for (AISessionOption option : agent.getConfigOptions(sessionId)) {
            if (option.isMode() && !mode.equals(option.currentValue()) && option.findValue(mode) != null) {
                return setOption(agent, sessionId, option.id(), mode);
            }
        }
        return CompletableFuture.completedFuture(null);
    }

    /**
     * MAX mode shows next to the settings of the agent - it lives in the config of the command line, not in the session.
     */
    @Override
    protected List<AISessionOption> sessionOptions(AIProvider provider, List<AISessionOption> agentOptions) {
        List<AISessionOption> options = new ArrayList<>(agentOptions.size() + 1);
        for (AISessionOption option : agentOptions) {
            if (!MAX_MODE.equals(option.id())) {
                options.add(option);
            }
        }
        options.add(maxModeOption(CursorMaxMode.isEnabled()));
        return options;
    }

    /**
     * MAX mode goes to the config of the command line, which the agent reads as it starts - so the agent restarts, and
     * the chats open their sessions again with their next turn.
     */
    @Override
    public CompletableFuture<List<AISessionOption>> setSessionOption(AIProvider provider, String sessionId, String optionId, String value) {
        if (!MAX_MODE.equals(optionId)) {
            return super.setSessionOption(provider, sessionId, optionId, value);
        }
        boolean enabled = Boolean.parseBoolean(value);
        List<AISessionOption> before = getSessionOptions(provider, sessionId);
        return CompletableFuture.supplyAsync(() -> {
            try {
                CursorMaxMode.setEnabled(enabled);
            }
            catch (IOException e) {
                throw new CompletionException(e);
            }
            stopAgent(provider);
            List<AISessionOption> options = new ArrayList<>(before.size());
            for (AISessionOption option : before) {
                options.add(MAX_MODE.equals(option.id()) ? maxModeOption(enabled) : option);
            }
            return options;
        }, myApplicationConcurrency.executor());
    }

    private static AISessionOption maxModeOption(boolean enabled) {
        return new AISessionOption(
            MAX_MODE,
            CursorLocalize.optionMaxMode().get(),
            CursorLocalize.optionMaxModeDescription().get(),
            AISessionOption.CATEGORY_MODEL_CONFIG,
            "boolean",
            String.valueOf(enabled),
            List.of(
                new AISessionOptionValue("false", CursorLocalize.optionMaxModeOff().get(), null),
                new AISessionOptionValue("true", CursorLocalize.optionMaxModeOn().get(), null)
            )
        );
    }

    @RequiredUIAccess
    @Override
    public @Nullable Component createAccountComponent(Map<String, String> options, Disposable uiDisposable) {
        return new CursorAccountComponent(this, myProcessHandlerBuilderFactory, myApplicationConcurrency.executor(), options, uiDisposable).getComponent();
    }
}
