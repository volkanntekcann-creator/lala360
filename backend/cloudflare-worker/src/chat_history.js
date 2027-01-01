// Server-side structural filtering for untrusted conversation history.
const MAX_HISTORY_ITEMS = 12;
const MAX_HISTORY_CONTENT_CHARS = 4000;
const MAX_MODEL_USER_TURN_CHARS = 8000;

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
      const separator = "\n\n";
      const remaining = Math.max(0, MAX_HISTORY_CONTENT_CHARS - previous.content.length - separator.length);
      previous.content += separator + (remaining > 0 ? item.content.slice(-remaining) : "");
    } else {
      historyMessages.push(item);
    }
  }

  const conversationMessages = historyMessages.map(item => ({ ...item }));
  const latest = conversationMessages.at(-1);
  const current = String(currentMessage).slice(0, MAX_MODEL_USER_TURN_CHARS);
  if (latest?.role === "user") {
    const separator = "\n\n";
    const historicalBudget = Math.max(0, MAX_MODEL_USER_TURN_CHARS - current.length - separator.length);
    const historicalTail = historicalBudget > 0 ? latest.content.slice(-historicalBudget) : "";
    latest.content = historicalTail ? historicalTail + separator + current : current;
  } else {
    conversationMessages.push({ role: "user", content: current });
  }

  return { historyMessages, conversationMessages };
}
