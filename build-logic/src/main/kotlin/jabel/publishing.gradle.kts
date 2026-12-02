package jabel

import org.gradle.api.publish.maven.MavenPublication
import org.gradle.kotlin.dsl.withType

plugins {
    `maven-publish`
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            val defaultDesc = "Jabel - use modern Java 9-25 syntax when targeting Java 8."
            name.set(project.description ?: defaultDesc)
            description.set(defaultDesc)
            url.set("https://github.com/morphismx/jabel")
            licenses {
                license {
                    name.set("Apache License, Version 2.0")
                    url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    distribution.set("repo")
                }
            }
            scm {
                url.set("https://github.com/morphismx/jabel/")
                connection.set("scm:git:git://github.com/morphismx/jabel.git")
                developerConnection.set("scm:git:ssh://git@github.com/morphismx/jabel.git")
            }
            developers {
                developer {
                    id.set("morphismx")
                    name.set("MorphismX")
                }
            }
        }
    }

    repositories {
        maven {
            name = "morphismmc"
            url = uri(
                providers.environmentVariable("GRADLE_PUBLISH_REPO_URL")
                    .orElse(providers.gradleProperty("jabel.publish.url"))
                    .orElse("https://repo.morphismmc.net/releases")
                    .get()
            )
            credentials {
                username = providers.environmentVariable("GRADLE_PUBLISH_MAVEN_USER")
                    .orElse(providers.gradleProperty("jabel.publish.user"))
                    .orElse("ci-deploy")
                    .get()
                password = providers.environmentVariable("CI_DEPLOY_TOKEN")
                    .orElse(providers.environmentVariable("GRADLE_PUBLISH_MAVEN_PASSWORD"))
                    .orElse(providers.gradleProperty("jabel.publish.password"))
                    .orNull
            }
        }
    }
}
