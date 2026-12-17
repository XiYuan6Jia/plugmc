package com.xiyuan.plugmc.shopkeeper;

/** 公开接话（原 llm-chat 吐槽）纯文本清理：不要 Markdown 代码块、不要空行、限长。 */
final class BanterText {
	private BanterText() {
	}

	static String clean(String raw) {
		if (raw == null) {
			return "";
		}
		String text = raw.strip();
		if (text.startsWith("```")) {
			int first = text.indexOf('\n');
			text = first >= 0 ? text.substring(first + 1) : "";
			int end = text.lastIndexOf("```");
			if (end >= 0) text = text.substring(0, end);
			text = text.strip();
		}
		// 模型偶尔就算这样要求还是用了 JSON；能解出 reply 就用 reply，否则当作纯文本。
		if (text.startsWith("{") && text.endsWith("}")) {
			try {
				var obj = com.google.gson.JsonParser.parseString(text).getAsJsonObject();
				if (obj.has("reply")) {
					String reply = obj.get("reply").getAsString().strip();
					if (!reply.isEmpty()) text = reply;
				}
			} catch (RuntimeException ignored) {
				// plain text fallback
			}
		}
		text = text.replace("\r", " ").replace("\n", " ").replaceAll("[\\p{Cntrl}&&[^\\t]]", "").replaceAll("\\s+", " ").strip();
		// 去掉可能的店主前缀/角色标签。
		text = text.replaceFirst("^(?:阿福|小页|店主)\\s*[：:]\\s*", "");
		return LlmClient.truncate(text, 80);
	}
}
