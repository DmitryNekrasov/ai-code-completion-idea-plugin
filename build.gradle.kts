import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.1.10"
    id("org.jetbrains.intellij.platform")
}

group = "com.aicc"
version = "2.0.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    testImplementation(kotlin("test-junit"))

    intellijPlatform {
        intellijIdeaCommunity("2025.1.1")
        testFramework(TestFrameworkType.Platform)
        pluginVerifier()
    }
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "251"
            untilBuild = "253.*"
        }
    }

    pluginVerification {
        ides {
            recommended()
        }
    }

    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }
}

tasks {
    test {
        // OllamaLiveTest needs a local Ollama server, so it runs only on request, and then never from a cache.
        // The test also skips itself without the variable, the exclusion keeps it out of the reports.
        if (providers.environmentVariable("AICC_OLLAMA_E2E").orNull == "1") {
            outputs.upToDateWhen { false }
            outputs.cacheIf { false }
        } else {
            exclude("**/OllamaLiveTest*")
        }
    }
    withType<JavaCompile> {
        options.release = 21
    }
    withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile> {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_21
            freeCompilerArgs.add("-Xjdk-release=21")
        }
    }
}
