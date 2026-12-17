package com.xiyuan.plugmc.llmchat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class LlmClientTest {
	@Test
	void parsesWorkBuddySseDeltasInChunks() {
		String sse = String.join("\n",
			"event: message",
			"data: {\"choices\":[{\"delta\":{\"role\":\"assistant\",\"content\":\"\"}}]}",
			"data: {\"choices\":[{\"delta\":{\"content\":\"你好\"}}]}",
			"data: {\"choices\":[{\"delta\":{\"content\":\"，阿福\"}}]}",
			"",
			"data: [DONE]");
		assertEquals("你好，阿福", LlmClient.extractContent(sse));
	}

	@Test
	void stillParsesNonStreamingJson() {
		assertEquals("hi", LlmClient.extractContent("{\"choices\":[{\"message\":{\"content\":\" hi \"}}]}"));
		assertThrows(LlmClient.LlmException.class, () -> LlmClient.extractContent("data: {\"choices\":[{\"delta\":{\"content\":\"\"}}]}\ndata: [DONE]"));
		assertThrows(LlmClient.LlmException.class, () -> LlmClient.extractContent(""));
	}

	@Test
	void forcesStreamForWorkBuddyEvenIfLegacyConfigSaysFalse() {
		LlmConfig.Api legacy = new LlmConfig.Api("https://api.siliconflow.cn/v1", "Qwen/Qwen3.5-9B", "", 0.7, 256, 60, false, "", false);
		LlmConfig.Api workbuddy = new LlmConfig.Api("https://copilot.tencent.com/v2", "deepseek-v4.1-flash", "", 0.7, 256, 60, false, "", false);
		assertFalse(LlmClient.streamRequested(legacy));
		assertTrue(LlmClient.streamRequested(workbuddy));
	}

	@Test
	void sseParserIgnoresNonDataLinesAndHandlesDone() {
		String sse = ": keepalive\n\nevent: message\ndata:{\"choices\":[{\"delta\":{\"content\":\"收\"}}]}\n\ndata: {\"choices\":[{\"delta\":{\"content\":\"到\"}}]}\ndata: [DONE]\n";
		assertEquals("收到", LlmClient.extractContent(sse));
	}

	@Test
	void defaultsToSingleShopkeeperPersonaAndWorkBuddy(@TempDir Path temp) throws Exception {
		LlmConfig config = LlmConfig.load(temp.resolve("missing.json"), null);
		assertEquals("https://copilot.tencent.com/v2", config.api().baseUrl());
		assertEquals("deepseek-v4.1-flash", config.api().model());
		assertTrue(config.api().stream());
		assertEquals("阿福", config.npc().name());
		assertEquals("@npc", config.npc().triggerPrefix());
		assertTrue(Files.exists(temp.resolve("missing.json")));
	}

	@Test
	void legacyConfigWithoutStreamGetsStreamAndSharedKey(@TempDir Path temp) throws Exception {
		Path configPath = temp.resolve("config.json");
		Files.writeString(configPath, "{\"api\":{\"baseUrl\":\"https://api.siliconflow.cn/v1\",\"model\":\"Qwen/Qwen3.5-9B\",\"apiKey\":\"\"},\"npc\":{\"name\":\"小页\"}}");
		Path secrets = temp.resolve("secrets.env");
		Files.writeString(secrets, "# shared\nSHOPKEEPER_API_KEY=test-workbuddy-token\n");
		LlmConfig config = LlmConfig.load(configPath, secrets);
		assertEquals("test-workbuddy-token", config.api().apiKey());
		assertTrue(config.api().stream());
		assertEquals("小页", config.npc().name());
	}
}
