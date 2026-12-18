plugins {
	java
}

version = "0.4.1"

dependencies {
	compileOnly(project(":plugins:economy"))
	compileOnly(project(":plugins:news"))
	testImplementation(project(":plugins:news"))
	val paperApiVersion = providers.gradleProperty("paper_api_version").get()
	testImplementation(project(":plugins:economy"))
	testImplementation("io.papermc.paper:paper-api:$paperApiVersion")
	testImplementation(platform("org.junit:junit-bom:5.11.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
	useJUnitPlatform()
}
