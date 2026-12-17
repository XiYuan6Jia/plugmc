package com.xiyuan.plugmc.shopkeeper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** 凭据只读环境变量或插件数据目录的 secrets.env（不入库）。不打印值、不写入日志。 */
final class Secrets {
	static final String ENV_NAME = "SHOPKEEPER_API_KEY";
	static final String FILE_NAME = "secrets.env";

	private Secrets() {
	}

	static String resolveApiKey(Path dataFolder) {
		String env = System.getenv(ENV_NAME);
		if (env != null && !env.isBlank()) {
			return env.trim();
		}
		Path secrets = dataFolder.resolve(FILE_NAME);
		if (!Files.isRegularFile(secrets)) {
			return "";
		}
		try {
			Map<String, String> parsed = parse(Files.readString(secrets, StandardCharsets.UTF_8));
			for (String name : new String[]{ENV_NAME, "WORKBUDDY_API_KEY"}) {
				String value = parsed.get(name);
				if (value != null && !value.isBlank()) {
					return value.trim();
				}
			}
		} catch (IOException ignored) {
			// 调用方会提示未配置密钥；不把文件内容写进日志。
		}
		return "";
	}

	static Map<String, String> parse(String text) {
		Map<String, String> out = new HashMap<>();
		if (text == null) {
			return out;
		}
		for (String raw : text.split("\\R")) {
			String line = raw.strip();
			if (line.startsWith("\uFEFF")) {
				line = line.substring(1).strip();
			}
			if (line.isEmpty() || line.startsWith("#") || !line.contains("=")) {
				continue;
			}
			String[] parts = line.split("=", 2);
			String value = parts[1].strip();
			boolean quoted = value.length() >= 2
				&& ((value.startsWith(String.valueOf((char) 34)) && value.endsWith(String.valueOf((char) 34)))
					|| (value.startsWith("'") && value.endsWith("'")));
			if (quoted) {
				value = value.substring(1, value.length() - 1);
			}
			out.put(parts[0].strip(), value);
		}
		return out;
	}
}
