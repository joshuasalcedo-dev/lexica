// Add to your build.gradle.kts dependencies block:

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-data-elasticsearch")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-web")

    // Zstd compression
    implementation("com.github.luben:zstd-jni:1.5.6-4")

    // Language detection
    implementation("com.github.pemistahl:lingua:1.2.2")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.testcontainers:elasticsearch:1.20.4")
    testImplementation("org.testcontainers:junit-jupiter:1.20.4")
}
