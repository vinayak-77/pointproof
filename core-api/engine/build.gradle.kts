// Pure rewards engine: plain Java, no Spring, JPA or database dependencies.
plugins {
    `java-library`
}

group = "com.pointproof"
version = "0.0.1-SNAPSHOT"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    // Jackson 3 at the version Spring Boot 4.2.0 manages, so engine tests and the app run on the same Jackson.
    implementation("tools.jackson.core:jackson-databind:3.1.8")
    implementation("com.networknt:json-schema-validator:3.0.9")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core:3.27.7")
    testImplementation("net.jqwik:jqwik:1.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The parser validates against the shared schema; package it from schema/ (the single source of truth), never a copy.
tasks.processResources {
    from(rootDir.resolve("../schema/reward-rules.schema.json")) {
        into("com/pointproof/engine")
    }
}

tasks.test {
    useJUnitPlatform {
        includeEngines("junit-jupiter", "jqwik")
    }
    systemProperty("schemaDir", rootDir.resolve("../schema").canonicalPath)
}
