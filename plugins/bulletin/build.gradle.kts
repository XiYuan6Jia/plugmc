plugins {
	java
}

version = "0.1.12"

dependencies {
	compileOnly(project(":plugins:arcade"))
	compileOnly(project(":plugins:newyear"))
	testImplementation("io.papermc.paper:paper-api:" + providers.gradleProperty("paper_api_version").get())
	testImplementation(platform("org.junit:junit-bom:5.11.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test { useJUnitPlatform() }
