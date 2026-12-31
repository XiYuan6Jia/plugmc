plugins {
	java
}

dependencies {
	compileOnly(project(":plugins:bulletin"))
	testImplementation("io.papermc.paper:paper-api:" + providers.gradleProperty("paper_api_version").get())
	testImplementation(platform("org.junit:junit-bom:5.11.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")

	compileOnly(project(":plugins:sethome"))
	compileOnly(project(":plugins:economy"))
	// 列车分类只是把请求转给 train 的只读/本人操作接口，没有它菜单照样能开（显示「暂时不可用」）
	compileOnly(project(":plugins:train"))
	// 服务器新闻入口：只在有 news 服务时委托它开界面，没有时显示「暂时不可用」
	compileOnly(project(":plugins:news"))
	compileOnly(project(":plugins:shopkeeper"))
	// 虚拟公司交易所入口：只在有 stocks 服务时委托它打开界面，没有时显示「暂时不可用」
	compileOnly(project(":plugins:stocks"))
	// 云端机器入口：只在有 cloudmachine 服务时委托它打开主界面，没有时显示「暂时不可用」
	compileOnly(project(":plugins:cloudmachine"))
}

tasks.test {
	useJUnitPlatform()
}

version = "0.7.5"
