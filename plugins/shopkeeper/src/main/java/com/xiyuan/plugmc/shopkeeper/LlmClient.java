package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/** OpenAI 兼容 /chat/completions 客户端。WorkBuddy 测试服网关只接受 stream=true，因此读完整条 SSE 后拼接 delta.content。 */
final class LlmClient implements AutoCloseable {
	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	CompletableFuture<String> complete(ShopkeeperConfig.Api api, JsonArray messages, int maxTokens) {
		if (api.apiKey().isBlank()) {
			return CompletableFuture.failedFuture(new LlmException("店主暂时没有配置 API 密钥，请稍后再来"));
		}
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(URI.create(api.endpoint()))
				.timeout(Duration.ofSeconds(api.timeoutSeconds()))
				.header("Authorization", "Bearer " + api.apiKey())
				.header("Content-Type", "application/json")
				.header("Accept", "text/event-stream, application/json")
				.header("User-Agent", "plugmc-shopkeeper/0.1")
				.POST(HttpRequest.BodyPublishers.ofString(requestBody(api, messages, maxTokens), StandardCharsets.UTF_8))
				.build();
		} catch (RuntimeException exception) {
			return CompletableFuture.failedFuture(new LlmException("API 地址配置无效"));
		}
		return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
			.thenApply(response -> {
				int status = response.statusCode();
				String body = response.body() == null ? "" : response.body();
				if (status < 200 || status >= 300) {
					throw new LlmException("API 返回 HTTP " + status + describeError(body));
				}
				return extractContent(body);
			});
	}

	static String requestBody(ShopkeeperConfig.Api api, JsonArray messages, int maxTokens) {
		JsonObject body = new JsonObject();
		body.addProperty("model", api.model());
		body.addProperty("temperature", api.temperature());
		body.addProperty("max_tokens", maxTokens);
		body.addProperty("stream", true);
		body.add("messages", messages);
		return body.toString();
	}

	static JsonObject turn(String role, String content) {
		JsonObject message = new JsonObject();
		message.addProperty("role", role);
		message.addProperty("content", content);
		return message;
	}

	/** 旧的聊天工作只需要一句纯文本：直接读 choices[0].message.content 或 SSE delta.content。 */
	CompletableFuture<String> completePlain(ShopkeeperConfig.Api api, JsonArray messages, int maxTokens) {
		return complete(api, messages, maxTokens);
	}

	/** 解析普通 JSON 的 choices[0].message.content，或 SSE 流里的 delta.content 拼接结果。 */
	static String extractContent(String body) {
		String text = body == null ? "" : body.strip();
		if (text.isEmpty()) {
			throw new LlmException("模型返回了空响应");
		}
		if (text.startsWith("{")) {
			JsonObject json = parseObject(text);
			String plain = jsonMessageContent(json);
			if (plain != null && !plain.isBlank()) {
				return plain;
			}
			// 少数网关 content-type 标错；若不是 JSON 响应（解释在下方），统一报错。
			throw new LlmException("模型没有返回内容");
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
			JsonObject json = parseObject(payload);
			if (json.has("error") && !json.get("error").isJsonNull()) {
				throw new LlmException("模型响应报错：" + truncate(normalize(json.get("error").toString()), 160));
			}
			JsonArray choices = json.has("choices") && json.get("choices").isJsonArray()
				? json.getAsJsonArray("choices") : new JsonArray();
			if (choices.isEmpty()) {
				continue;
			}
			JsonObject choice = choices.get(0).isJsonObject() ? choices.get(0).getAsJsonObject() : new JsonObject();
			JsonObject delta = choice.has("delta") && choice.get("delta").isJsonObject()
				? choice.getAsJsonObject("delta") : choice.has("message") && choice.get("message").isJsonObject()
				? choice.getAsJsonObject("message") : null;
			if (delta != null && delta.has("content") && delta.get("content").isJsonPrimitive()) {
				content.append(delta.get("content").getAsString());
			}
		}
		String result = content.toString().strip();
		if (result.isEmpty() && !sawEvent) {
			throw new LlmException("模型响应不是可识别的数据格式");
		}
		if (result.isEmpty()) {
			throw new LlmException("模型没有返回内容");
		}
		return result;
	}

	private static JsonObject parseObject(String text) {
		try {
			JsonElement element = JsonParser.parseString(text);
			if (element.isJsonObject()) {
				return element.getAsJsonObject();
			}
		} catch (RuntimeException ignored) {
		}
		throw new LlmException("模型响应 JSON 解析失败");
	}

	private static String jsonMessageContent(JsonObject json) {
		if (json.has("choices") && json.get("choices").isJsonArray()) {
			JsonArray choices = json.getAsJsonArray("choices");
			if (!choices.isEmpty() && choices.get(0).isJsonObject()) {
				JsonObject first = choices.get(0).getAsJsonObject();
				if (first.has("message") && first.get("message").isJsonObject()) {
					JsonObject message = first.getAsJsonObject("message");
					if (message.has("content") && message.get("content").isJsonPrimitive()) {
						return message.get("content").getAsString();
					}
				}
			}
		}
		return null;
	}

	private static String describeError(String body) {
		String summary = truncate(normalize(body), 180);
		return summary.isBlank() ? "" : "（" + summary + "）";
	}

	static String normalize(String text) {
		if (text == null) {
			return "";
		}
		return text.replaceAll("\\s+", " ").strip();
	}

	static String truncate(String text, int maxCodePoints) {
		if (text == null) {
			return "";
		}
		int codePoints = text.codePointCount(0, text.length());
		if (codePoints <= maxCodePoints) {
			return text;
		}
		int end = text.offsetByCodePoints(0, maxCodePoints);
		return text.substring(0, end) + "…";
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
