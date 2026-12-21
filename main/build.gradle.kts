plugins {
    kotlin("jvm")
    alias(libs.plugins.lavalink)
}

base {
    archivesName = "lavaqueue-plugin"
}

lavalinkPlugin {
    name = "lavaqueue-plugin"
    apiVersion = libs.versions.lavalink
    serverVersion = libs.versions.lavalink
    configurePublishing = false
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(projects.protocol)
    compileOnly(libs.lavalink.server)

    // slf4j is provided by Lavalink
    implementation(libs.hikaricp) {
        exclude(group = "org.slf4j")
    }
    implementation(libs.postgresql)
    implementation(libs.jedis) {
        exclude(group = "org.slf4j")
        // only used by the RedisJSON module; a bundled gson makes Spring's GsonAutoConfiguration fail on startup
        exclude(group = "com.google.code.gson")
    }
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = base.archivesName.get()
        }
    }
}

