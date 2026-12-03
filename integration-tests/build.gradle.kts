plugins {
    java
}

group = "net.morphismmc.jabel"
version = "0.0.0"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    annotationProcessor(projects.jabel) {
        capabilities {
            requireCapability("net.morphismmc:jabel-shaded-plugin")
        }
    }
    testAnnotationProcessor(projects.jabel) {
        capabilities {
            requireCapability("net.morphismmc:jabel-shaded-plugin")
        }
    }

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 8
    options.encoding = "UTF-8"
    sourceCompatibility = "25"
}

tasks.test {
    useJUnitPlatform()
    javaLauncher = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(8)
    }
}
