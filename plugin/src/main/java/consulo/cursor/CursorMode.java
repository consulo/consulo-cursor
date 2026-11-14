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
import consulo.localize.LocalizeValue;

import java.util.Map;

/**
 * How Cursor works in the chats of an account - as an agent, only planning, or only answering. Kept as the
 * {@value #OPTION} option of the account and set as the mode of the session before every turn.
 *
 * @author VISTALL
 * @since 2026-11-13
 */
enum CursorMode {
    AGENT("agent", CursorLocalize.modeAgent()),
    PLAN("plan", CursorLocalize.modePlan()),
    ASK("ask", CursorLocalize.modeAsk());

    static final String OPTION = "cursor.mode";

    private final String myId;
    private final LocalizeValue myDisplayName;

    CursorMode(String id, LocalizeValue displayName) {
        myId = id;
        myDisplayName = displayName;
    }

    String getId() {
        return myId;
    }

    LocalizeValue getDisplayName() {
        return myDisplayName;
    }

    void store(Map<String, String> options) {
        options.put(OPTION, myId);
    }

    static CursorMode of(Map<String, String> options) {
        String id = options.get(OPTION);
        for (CursorMode mode : values()) {
            if (mode.myId.equals(id)) {
                return mode;
            }
        }
        return AGENT;
    }
}
