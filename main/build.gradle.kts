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
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = base.archivesName.get()
        }
    }
}

