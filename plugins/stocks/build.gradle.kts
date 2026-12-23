plugins {
	java
}

version = "0.1.1"

dependencies {
	compileOnly(project(":plugins:economy"))
	compileOnly(project(":plugins:news"))
	testImplementation(project(":plugins:economy"))
	testImplementation(project(":plugins:news"))
	testImplementation(platform("org.junit:junit-bom:5.11.4"))
	testImplementation("org.junit.jupiter:junit-jupiter")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
	useJUnitPlatform()
}
