// Server-side structural filtering for untrusted conversation history.
const MAX_HISTORY_ITEMS = 12;
const MAX_HISTORY_CONTENT_CHARS = 4000;

export function buildChatHistory(history, { allowAssistant = false, currentMessage = "" } = {}) {
  const accepted = (Array.isArray(history) ? history : [])
    .filter(item =>
      item && typeof item === "object" &&
      (item.role === "user" || (allowAssistant && item.role === "assistant")) &&
      typeof item.content === "string"
    )
    .slice(-MAX_HISTORY_ITEMS)
    .map(item => ({ role: item.role, content: item.content.slice(0, MAX_HISTORY_CONTENT_CHARS) }));

  const historyMessages = [];
  for (const item of accepted) {
    const previous = historyMessages.at(-1);
    if (previous?.role === item.role) {
      previous.content += "\n\n" + item.content;
    } else {
      historyMessages.push(item);
    }
  }

  const conversationMessages = historyMessages.map(item => ({ ...item }));
  const latest = conversationMessages.at(-1);
  if (latest?.role === "user") {
    latest.content += "\n\n" + currentMessage;
  } else {
    conversationMessages.push({ role: "user", content: currentMessage });
  }

  return { historyMessages, conversationMessages };
}
