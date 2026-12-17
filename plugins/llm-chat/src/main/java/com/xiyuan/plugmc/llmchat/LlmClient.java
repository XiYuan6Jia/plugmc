package com.xiyuan.plugmc.llmchat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** OpenAI 兼容的 /chat/completions 最小客户端：一次请求换取一条回复文本；兼容普通 JSON 与 WorkBuddy 的 SSE 流。 */
final class LlmClient implements AutoCloseable {
	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	CompletableFuture<String> complete(LlmConfig config, JsonArray messages, int maxTokens) {
		HttpRequest request = buildRequest(config, messages, maxTokens);
		return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
			.thenApply(response -> {
				int status = response.statusCode();
				String body = response.body() == null ? "" : response.body();
				if (status < 200 || status >= 300) {
					throw new LlmException("API 返回 HTTP " + status + "：" + truncate(body, 200));
				}
				return extractContent(body);
			});
	}

	static JsonObject turn(String role, String content) {
		JsonObject message = new JsonObject();
		message.addProperty("role", role);
		message.addProperty("content", content);
		return message;
	}

	private HttpRequest buildRequest(LlmConfig config, JsonArray messages, int maxTokens) {
		LlmConfig.Api api = config.api();
		JsonObject body = new JsonObject();
		body.addProperty("model", api.model());
		body.addProperty("temperature", api.temperature());
		body.addProperty("max_tokens", maxTokens);
		boolean stream = streamRequested(api);
		body.addProperty("stream", stream);
		if (api.model().toLowerCase(Locale.ROOT).contains("qwen")) {
			body.addProperty("enable_thinking", api.enableThinking());
		}
		body.add("messages", messages);

		return HttpRequest.newBuilder(URI.create(api.endpoint()))
			.timeout(Duration.ofSeconds(api.timeoutSeconds()))
			.header("Authorization", "Bearer " + api.apiKey())
			.header("Content-Type", "application/json")
			.header("Accept", stream ? "text/event-stream, application/json" : "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8))
			.build();
	}

	/** WorkBuddy 官方网关只支持 stream=true；即使旧配置显式写了 false，也按 SSE 请求。 */
	static boolean streamRequested(LlmConfig.Api api) {
		if (api == null) {
			return false;
		}
		String base = api.baseUrl() == null ? "" : api.baseUrl().toLowerCase(Locale.ROOT);
		return api.stream() || base.contains("copilot.tencent.com");
	}

	/** 解析普通 JSON 的 choices[0].message.content，或 SSE 流里的 delta.content 拼接结果。 */
	static String extractContent(String body) {
		String text = body == null ? "" : body.strip();
		if (text.isEmpty()) {
			throw new LlmException("模型返回了空响应");
		}
		if (text.startsWith("{")) {
			return extractPlainMessage(text);
		}
		StringBuilder content = new StringBuilder();
		boolean sawEvent = false;
		for (String rawLine : text.split("\\R")) {
			String line = rawLine.strip();
			if (!line.startsWith("data:")) {
				continue;
			}
			String payload = line.substring(5).strip();
			if (payload.isEmpty()) {
				continue;
			}
			if ("[DONE]".equals(payload)) {
				break;
			}
			sawEvent = true;
			JsonObject json = JsonParser.parseString(payload).getAsJsonObject();
			if (json.has("error") && !json.get("error").isJsonNull()) {
				throw new LlmException("模型响应报错");
			}
			JsonArray choices = json.has("choices") && json.get("choices").isJsonArray()
				? json.getAsJsonArray("choices") : new JsonArray();
			if (choices.isEmpty()) {
				continue;
			}
			JsonObject choice = choices.get(0).getAsJsonObject();
			JsonObject delta = choice.has("delta") && choice.get("delta").isJsonObject()
				? choice.getAsJsonObject("delta") : new JsonObject();
			if (delta.has("content") && delta.get("content").isJsonPrimitive()) {
				content.append(delta.get("content").getAsString());
			}
		}
		String result = content.toString().trim();
		if (result.isEmpty()) {
			throw new LlmException(sawEvent ? "模型没有返回内容" : "模型响应不是可识别的数据格式");
		}
		return result;
	}

	private static String extractPlainMessage(String text) {
		JsonObject json = JsonParser.parseString(text).getAsJsonObject();
		JsonArray choices = json.getAsJsonArray("choices");
		if (choices == null || choices.isEmpty()) {
			throw new LlmException("响应缺少 choices");
		}
		JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
		if (message == null || !message.has("content") || !message.get("content").isJsonPrimitive()) {
			throw new LlmException("模型没有返回内容");
		}
		String content = message.get("content").getAsString().trim();
		if (content.isEmpty()) {
			throw new LlmException("模型没有返回内容");
		}
		return content;
	}

	static String truncate(String text, int max) {
		if (text == null) {
			return "";
		}
		return text.length() <= max ? text : text.substring(0, max) + "...";
	}

	@Override
	public void close() {
		http.shutdownNow();
	}

	static final class LlmException extends RuntimeException {
		LlmException(String message) {
			super(message);
		}
	}
}
