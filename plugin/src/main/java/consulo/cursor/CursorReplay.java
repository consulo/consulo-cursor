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

import consulo.ai.AIContent;
import consulo.ai.AIMessage;
import consulo.ai.AIRole;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cursor replays the files and selections a prompt carried as a paragraph of the text -
 * {@code Additional ACP context: [ACP resource_link] Name.java (file:///...)}. They become links again.
 *
 * @author VISTALL
 * @since 2026-11-14
 */
final class CursorReplay {
    private static final String CONTEXT = "Additional ACP context:";
    private static final Pattern RESOURCE_LINK = Pattern.compile("\\[ACP resource_link] (.+?) \\((\\S+)\\)");

    private CursorReplay() {
    }

    static List<AIMessage> clean(List<AIMessage> history) {
        List<AIMessage> result = new ArrayList<>(history.size());
        for (AIMessage message : history) {
            if (message.role() != AIRole.USER) {
                result.add(message);
                continue;
            }
            List<AIContent> content = new ArrayList<>();
            for (AIContent part : message.content()) {
                if (part instanceof AIContent.Text text) {
                    split(text.text(), content);
                }
                else {
                    content.add(part);
                }
            }
            result.add(new AIMessage(message.role(), content));
        }
        return result;
    }

    private static void split(String text, List<AIContent> content) {
        int context = text.indexOf(CONTEXT);
        if (context < 0) {
            content.add(AIContent.text(text));
            return;
        }
        content.add(AIContent.text(text.substring(0, context).stripTrailing()));
        Matcher matcher = RESOURCE_LINK.matcher(text.substring(context + CONTEXT.length()));
        while (matcher.find()) {
            content.add(AIContent.resourceLink(matcher.group(2), matcher.group(1), null));
        }
    }
}
