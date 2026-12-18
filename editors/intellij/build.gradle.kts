import org.jetbrains.intellij.platform.gradle.tasks.PrepareSandboxTask

plugins {
    java
    id("org.jetbrains.intellij.platform") version "2.19.0"
}

group = "de.splatgames.aether.nodes"
version = "0.1.0"

repositories {
    mavenCentral()
    intellijPlatform {
        // The build needs only the IDE installer and locally described installer artifacts. Add
        // defaultRepositories() only for tasks that need a separate runtime, verifier, or platform test framework.
        jetbrainsIdeInstallers()
        localPlatformArtifacts()
    }
}

dependencies {
    intellijPlatform {
        intellijIdea("2026.2")
    }
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
    options.encoding = "UTF-8"
}

intellijPlatform {
    // The template has no forms to instrument and no searchable options, so neither build-time transformation runs.
    instrumentCode = false
    buildSearchableOptions = false
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "262"
            untilBuild = provider { null }
        }
    }
}

// Every packaging and runIde sandbox receives the separate server process below server/.
// The server is never a library on the plugin class path.
// Pass -PserverJar=<path> to replace the examples jar built at the repository-relative default.
val serverJar = providers.gradleProperty("serverJar")
    .orElse("../../aether-nodes-examples/target/aether-nodes-examples-conf-server.jar")
    .map { layout.projectDirectory.file(it) }

tasks.withType<PrepareSandboxTask>().configureEach {
    if (name == "prepareSandbox" || name.startsWith("prepareSandbox_runIde")) {
        inputs.property("serverJarPath", serverJar.map { it.asFile.path })
        doFirst {
            val jar = serverJar.get().asFile
            if (!jar.isFile) {
                throw GradleException(
                    "The language server jar ${jar.path} does not exist. " +
                        "Build it with \"mvn -B -pl aether-nodes-examples -am package -DskipTests\" " +
                        "in the repository root, or pass -PserverJar=<path>.",
                )
            }
        }
        from(serverJar) {
            into(pluginName.map { "$it/server" })
        }
    }
}

tasks.test {
    useJUnitPlatform()
}
