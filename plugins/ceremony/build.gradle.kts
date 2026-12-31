plugins { java }

version = "1.1.1"

dependencies {
	for (id in listOf("newyear", "arcade", "economy", "news")) compileOnly(project(":plugins:$id"))
	val api = providers.gradleProperty("paper_api_version").get()
	testImplementation("io.papermc.paper:paper-api:$api")
	testImplementation(platform("org.junit:junit-bom:5.11.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
tasks.test { useJUnitPlatform() }
