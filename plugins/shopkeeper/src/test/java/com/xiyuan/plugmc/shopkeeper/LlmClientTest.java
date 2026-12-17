package com.xiyuan.plugmc.shopkeeper;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LlmClientTest {
	@Test
	void parsesStreamingDeltasIncludingSplitUnicode() {
		String sse = String.join("\n",
			"data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}",
			"data: {\"choices\":[{\"delta\":{\"content\":\"{\\\"reply\\\":\\\"\u4f60\"}}]}",
			"data: {\"choices\":[{\"delta\":{\"content\":\"\u597d\\\"}\"}}]}",
			"", "data: [DONE]");
		assertEquals("{\"reply\":\"你好\"}", LlmClient.extractContent(sse));
	}

	@Test
	void parsesPlainJsonAndRejectsGarbage() {
		assertEquals("hi", LlmClient.extractContent("{\"choices\":[{\"message\":{\"content\":\"hi\"}}]}"));
		assertThrows(LlmClient.LlmException.class, () -> LlmClient.extractContent("not json"));
		assertThrows(LlmClient.LlmException.class, () -> LlmClient.extractContent(""));
	}
}
