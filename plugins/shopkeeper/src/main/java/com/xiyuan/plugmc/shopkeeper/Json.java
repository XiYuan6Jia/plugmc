package com.xiyuan.plugmc.shopkeeper;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

/** 统一 Gson 配置。 */
final class Json {
	static final Gson MAPPER = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
	private Json() {
	}
}
